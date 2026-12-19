/**
 * 自动换节点服务
 *
 * 职责边界（与崩溃恢复解耦）：
 * - 只负责「当前节点不可达」时换到更优节点。进程崩溃由主进程「原地重启同节点」兜底，
 *   不再触发换节点——崩溃多为瞬时/配置问题，换节点既不对症又会丢失用户选中节点。
 *
 * 工作机制：
 * 1. 心跳检测：每 30 秒做一次「应用层连通性检测」——经本地代理 HTTP 端口请求 generate_204，
 *    真实验证整条代理链是否通（优于裸 TCP Ping 节点地址：端口通不等于代理可用）。连续 3 次失败触发换节点。
 * 2. 换节点：对其他节点测延迟，选最优 → 优先经 clash_api 热切换（switchMode 内部 canHotSwitch，
 *    失败/不适用退回重启）→ 通知渲染进程。
 * 3. 熔断：连续切换达上限仍未恢复（多为整体网络问题，换节点无效）→ 暂停切换一段时间，避免在节点间空转。
 *
 * 注意：同一时刻只允许一个换节点操作在进行，防止并发切换。
 */

import type { ProxyStatus, ServerConfig } from '../../shared/types';
import * as net from 'net';
import * as http from 'http';
import { EventEmitter } from 'events';
import type { BrowserWindow } from 'electron';
import type { ConfigManager } from './ConfigManager';
import type { LogManager } from './LogManager';
import type { ProxyManager } from './ProxyManager';
import { IPC_CHANNELS } from '../../shared/ipc-channels';
import { ProxyErrorCode } from '../../shared/types';
import { localProxyPort } from '../../shared/proxy-ports';

const HEARTBEAT_INTERVAL_MS = 30_000; // 30 秒检测一次
const MAX_CONSECUTIVE_FAILURES = 3; // 连续 3 次失败触发换节点
const PING_TIMEOUT_MS = 4_000; // 单次 ping 超时 4 秒
const SWITCH_COOLDOWN_MS = 60_000; // 换节点冷却 60 秒，防止频繁切换
const CONNECTIVITY_TIMEOUT_MS = 5_000; // 应用层连通性检测超时
const MAX_AUTO_SWITCHES = 3; // 熔断阈值：连续切换 3 次仍未恢复则暂停
const BREAKER_COOLDOWN_MS = 10 * 60_000; // 熔断冷却 10 分钟后再放行一次重试
// 经代理请求的连通性探测端点（返回 204）：海外可达即证明代理链通；多个互为兜底
const CONNECTIVITY_URLS = [
  'http://cp.cloudflare.com/generate_204',
  'http://www.gstatic.com/generate_204',
];

export class AutoSwitchService extends EventEmitter {
  private heartbeatTimer: ReturnType<typeof setInterval> | null = null;
  private consecutiveFailures = 0;
  private isSwitching = false;
  private lastSwitchTime = 0;
  private enabled = false;
  private generation = 0;
  private checking = false;
  private readonly cursors = { preferred: 0, remaining: 0 };
  private coverage = { completed: 0, total: 0 };
  private readonly probes = new Set<() => void>();
  private readonly history: NonNullable<ProxyStatus['runtime']>['history'] = [];

  snapshot(): NonNullable<ProxyStatus['runtime']> {
    const cooling =
      Date.now() - this.lastSwitchTime < SWITCH_COOLDOWN_MS ||
      (this.breakerTrippedAt > 0 && Date.now() - this.breakerTrippedAt < BREAKER_COOLDOWN_MS);
    return {
      heapMB: Math.round(process.memoryUsage().heapUsed / 1048576),
      active: this.probes.size,
      coverage: { ...this.coverage },
      phase: !this.enabled ? 'off' : this.isSwitching ? 'testing' : cooling ? 'cooldown' : 'ready',
      history: this.history.slice(),
    };
  }
  cancelPending(): void {
    this.generation++;
    this.consecutiveFailures = 0;
    for (const cancel of this.probes) cancel();
  }
  private record(
    result: (typeof this.history)[number]['result'],
    serverId?: string,
    latency?: number
  ): void {
    this.history.unshift({ at: Date.now(), result, serverId, latency });
    if (this.history.length > 10) this.history.pop();
  }
  // 熔断状态：连续自动切换次数 + 熔断触发时刻
  private consecutiveSwitches = 0;
  private breakerTrippedAt = 0;

  constructor(
    private readonly configManager: ConfigManager,
    private readonly proxyManager: ProxyManager,
    private readonly logManager: LogManager,
    private readonly getMainWindow: () => BrowserWindow | null
  ) {
    super();
  }

  // ─── 启用 / 禁用 ─────────────────────────────────────────────────────────

  enable(): void {
    if (this.enabled) return;
    this.enabled = true;
    this.consecutiveFailures = 0;
    this.consecutiveSwitches = 0;
    this.breakerTrippedAt = 0;
    this.startHeartbeat();
    this.logManager.addLog('info', '自动换节点已启用（应用层连通性检测）', 'AutoSwitch');
  }

  disable(): void {
    if (!this.enabled) return;
    this.enabled = false;
    this.cancelPending();
    this.stopHeartbeat();
    this.logManager.addLog('info', '自动换节点已禁用', 'AutoSwitch');
  }

  isEnabled(): boolean {
    return this.enabled;
  }

  // ─── 心跳检测 ────────────────────────────────────────────────────────────

  private startHeartbeat(): void {
    this.stopHeartbeat();
    this.heartbeatTimer = setInterval(() => {
      if (this.checking) return;
      this.checking = true;
      this.runHeartbeat()
        .finally(() => {
          this.checking = false;
        })
        .catch((e) => {
          this.logManager.addLog('warn', `心跳检测异常: ${e}`, 'AutoSwitch');
        });
    }, HEARTBEAT_INTERVAL_MS);
  }

  private stopHeartbeat(): void {
    if (this.heartbeatTimer) {
      clearInterval(this.heartbeatTimer);
      this.heartbeatTimer = null;
    }
  }

  private async runHeartbeat(): Promise<void> {
    if (!this.enabled || this.isSwitching) return;

    // 代理没在运行时不需要检测
    const generation = this.generation;
    const status = this.proxyManager.getStatus();
    if (!status?.running || status.pendingSettings) {
      this.consecutiveFailures = 0;
      return;
    }

    const config = await this.configManager.loadConfig().catch(() => null);
    if (!config?.selectedServerId) return;

    const server = config.servers.find((s) => s.id === config.selectedServerId);
    if (!server) return;

    // 应用层连通性检测：经本地 mixed 代理端口请求 generate_204，验证整条代理链而非裸 TCP 端口
    const httpPort = localProxyPort(config);
    const alive = await this.checkProxyConnectivity(httpPort);

    if (!this.enabled || generation !== this.generation) return;
    if (alive) {
      if (this.consecutiveFailures > 0) {
        this.logManager.addLog(
          'info',
          `连通性恢复正常（此前连续失败 ${this.consecutiveFailures} 次）`,
          'AutoSwitch'
        );
      }
      this.consecutiveFailures = 0;
      // 恢复联通即视为已稳定，复位熔断计数
      this.consecutiveSwitches = 0;
    } else {
      this.consecutiveFailures++;
      this.logManager.addLog(
        'warn',
        `连通性检测失败 [${this.consecutiveFailures}/${MAX_CONSECUTIVE_FAILURES}]: 当前节点 ${server.name}`,
        'AutoSwitch'
      );

      if (this.consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
        this.consecutiveFailures = 0;
        await this.triggerSwitch('连通性检测', server.id);
      }
    }
  }

  // ─── 换节点逻辑 ──────────────────────────────────────────────────────────

  private async triggerSwitch(reason: string, expectedId: string): Promise<void> {
    if (this.isSwitching) {
      this.logManager.addLog('info', '换节点操作已在进行中，跳过', 'AutoSwitch');
      return;
    }

    // 熔断检查：连续切换达上限仍未恢复 → 多为整体网络问题，换节点无效，暂停切换避免在节点间空转
    if (this.consecutiveSwitches >= MAX_AUTO_SWITCHES) {
      const sinceTrip = Date.now() - this.breakerTrippedAt;
      if (sinceTrip < BREAKER_COOLDOWN_MS) {
        this.logManager.addLog(
          'warn',
          `自动切换已熔断（连续 ${this.consecutiveSwitches} 次切换未恢复连通），` +
            `${Math.ceil((BREAKER_COOLDOWN_MS - sinceTrip) / 1000)}s 内暂停切换，请检查网络/订阅`,
          'AutoSwitch'
        );
        return;
      }
      // 冷却结束，复位熔断，放行一次重试
      this.consecutiveSwitches = 0;
    }

    // 冷却期检查
    const now = Date.now();
    if (now - this.lastSwitchTime < SWITCH_COOLDOWN_MS) {
      const remaining = Math.ceil((SWITCH_COOLDOWN_MS - (now - this.lastSwitchTime)) / 1000);
      this.logManager.addLog('info', `自动换节点冷却中，${remaining}s 后可再次触发`, 'AutoSwitch');
      return;
    }

    this.isSwitching = true;
    this.lastSwitchTime = now;

    const generation = this.generation;
    const cancelled = () => !this.enabled || generation !== this.generation;
    try {
      const config = await this.configManager.loadConfig();
      if (cancelled() || config.selectedServerId !== expectedId || !config.autoSwitchNode)
        return this.record('cancelled');
      const pool = new Set(config.autoSwitchFallbackPool ?? []);
      const strict = config.autoSwitchPoolPolicy === 'strict';
      const other = config.servers.filter((s) => s.id !== expectedId);
      const preferred = other.filter((s) => pool.has(s.id));
      const remaining = other.filter((s) => !pool.has(s.id));
      // Legacy (unset) only falls back for an empty/stale pool. Strict never
      // expands an empty selection, even after deleting the last pool member.
      const allowOthers =
        !strict && (!preferred.length || config.autoSwitchPoolPolicy === 'preferred');
      if (!preferred.length && (!allowOthers || !remaining.length)) return this.record('empty');
      this.coverage = { completed: 0, total: 0 };
      let best = await this.rank(preferred, cancelled, 'preferred');
      if (!best && allowOthers && !cancelled())
        best = await this.rank(remaining, cancelled, 'remaining');
      if (cancelled()) return this.record('cancelled');
      if (!best)
        return this.record(
          this.coverage.completed < this.coverage.total ? 'partial' : 'unavailable'
        );
      const winner = best.server;
      const newConfig = await this.configManager.updateConfig((latest) => {
        const status = this.proxyManager.getStatus();
        const target = latest.servers.find((s) => s.id === winner.id);
        if (
          cancelled() ||
          !status.running ||
          status.pendingSettings ||
          this.proxyManager.isLifecycleBusy() ||
          !latest.autoSwitchNode ||
          latest.selectedServerId !== expectedId ||
          (status.currentServer && status.currentServer.id !== expectedId) ||
          latest.autoSwitchPoolPolicy !== config.autoSwitchPoolPolicy ||
          JSON.stringify(latest.autoSwitchFallbackPool) !==
            JSON.stringify(config.autoSwitchFallbackPool) ||
          !target ||
          target.address !== winner.address ||
          target.port !== winner.port
        )
          return null;
        return { ...latest, selectedServerId: winner.id };
      });
      if (!newConfig || cancelled()) return this.record('cancelled');
      await this.proxyManager.switchMode(newConfig);
      this.record('switched', winner.id, best.latency);

      // 计入熔断窗口：连续切换达上限则触发熔断（由后续心跳恢复来复位）
      this.consecutiveSwitches++;
      if (this.consecutiveSwitches >= MAX_AUTO_SWITCHES) {
        this.breakerTrippedAt = Date.now();
      }

      this.logManager.addLog('info', `✅ 自动换节点成功: ${best.server.name}`, 'AutoSwitch');

      // 通知渲染进程
      const mainWindow = this.getMainWindow();
      if (mainWindow && !mainWindow.isDestroyed()) {
        mainWindow.webContents.send(IPC_CHANNELS.EVENT_AUTO_NODE_SWITCHED, {
          reason,
          newServerName: best.server.name,
          latency: best.latency,
        });
      }
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      this.record('failed');
      // 内核替换窗口期 switchMode 被 core-swap 门控瞬态拒绝（CORE_UPDATE_IN_PROGRESS），非真实失败，降级避免日志噪音
      if ((err as any)?.code === ProxyErrorCode.CORE_UPDATE_IN_PROGRESS) {
        this.logManager.addLog('debug', `自动换节点因内核更新中暂缓: ${msg}`, 'AutoSwitch');
      } else {
        this.logManager.addLog('error', `自动换节点失败: ${msg}`, 'AutoSwitch');
      }
    } finally {
      this.isSwitching = false;
    }
  }

  // ─── 工具方法 ────────────────────────────────────────────────────────────

  /**
   * 应用层连通性检测：经本地代理 HTTP 端口请求 generate_204 端点，任一端点返回 2xx/3xx 即判通。
   * 比裸 TCP Ping 节点地址更可靠——端口可达不代表代理握手/转发正常（鉴权失效、节点限流、TUN 回流等）。
   */
  private async checkProxyConnectivity(httpPort: number): Promise<boolean> {
    for (const url of CONNECTIVITY_URLS) {
      if (await this.probeThroughProxy(httpPort, url)) return true;
    }
    return false;
  }

  /**
   * 经 HTTP 代理（127.0.0.1:httpPort）以绝对 URI 形式请求目标，判断是否拿到响应。
   */
  private probeThroughProxy(httpPort: number, targetUrl: string): Promise<boolean> {
    return new Promise((resolve) => {
      let settled = false;
      const done = (v: boolean) => {
        if (!settled) {
          settled = true;
          resolve(v);
        }
      };
      try {
        const u = new URL(targetUrl);
        const req = http.request(
          {
            host: '127.0.0.1',
            port: httpPort,
            method: 'GET',
            path: targetUrl, // 绝对 URI = HTTP 代理请求格式
            headers: { Host: u.host, 'Proxy-Connection': 'close' },
            timeout: CONNECTIVITY_TIMEOUT_MS,
          },
          (res) => {
            const code = res.statusCode ?? 0;
            res.resume(); // 丢弃响应体，释放 socket
            done(code >= 200 && code < 400);
          }
        );
        req.on('timeout', () => {
          req.destroy();
          done(false);
        });
        req.on('error', () => done(false));
        req.end();
      } catch {
        done(false);
      }
    });
  }

  /**
   * 测量延迟（毫秒）
   */
  private async rank(
    servers: ServerConfig[],
    cancelled: () => boolean,
    group: keyof typeof this.cursors
  ) {
    if (!servers.length) return null;
    this.coverage.total += servers.length;
    const start = this.cursors[group] % servers.length;
    let next = 0;
    const deadline = Date.now() + 12000;
    type Result = { server: ServerConfig; latency: number; index: number };
    const faster = (a: Result | null, b: Result | null) =>
      !a || (b && (b.latency < a.latency || (b.latency === a.latency && b.index < a.index)))
        ? b
        : a;
    const worker = async () => {
      let best: Result | null = null;
      while (!cancelled() && next < servers.length && Date.now() < deadline) {
        const index = (start + next++) % servers.length;
        const server = servers[index];
        const latency = await this.measureLatency(
          server.address,
          server.port,
          Math.max(1, Math.min(PING_TIMEOUT_MS, deadline - Date.now()))
        );
        if (!cancelled()) this.coverage.completed++;
        if (latency !== null) best = faster(best, { server, latency, index });
      }
      return best;
    };
    const results = await Promise.all(Array.from({ length: Math.min(16, servers.length) }, worker));
    // Resume at the next unvisited entry after a partial pass, not index zero.
    this.cursors[group] = (start + next) % servers.length;
    return results.reduce<Result | null>(faster, null);
  }

  private measureLatency(host: string, port: number, budget: number): Promise<number | null> {
    return new Promise((resolve) => {
      const start = Date.now();
      const socket = new net.Socket();
      const finish = (ms: number | null) => {
        if (!this.probes.delete(cancel)) return;
        clearTimeout(timer);
        socket.destroy();
        resolve(ms);
      };
      const cancel = () => finish(null);
      const timer = setTimeout(cancel, budget);
      this.probes.add(cancel);
      socket.once('connect', () => finish(Date.now() - start));
      socket.once('error', cancel);
      try {
        socket.connect(port, host);
      } catch {
        cancel();
      }
    });
  }

  destroy(): void {
    this.disable();
  }
}
