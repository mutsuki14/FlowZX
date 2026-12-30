/**
 * 订阅自动更新调度器
 *
 * 职责：在不打断当前连接的前提下，按需自动刷新订阅节点。
 * - 启动补更：启动后延迟一段时间，对启用自动更新的订阅补一次更新（忽略陈旧阈值，仅守 10min 地板——
 *   开了「启动时更新」就应更新，而非"距上次≥间隔阈值才更"）。
 * - 周期巡检：每 30 分钟扫一遍，更新到期（陈旧）的订阅。
 * - 退避：单个订阅失败后指数退避（5min→…→上限 6h），避免对故障源高频重试。
 * - 不打断连接（默认）：restartOnNodeChange OFF 且选中节点未被下架时，只「落盘 + 通知 UI」、不重启代理——
 *   运行中的 sing-box 保持其内存配置，新节点进「待应用」差集、下次（重）启动/被选中/一键应用时生效。
 * - §2 例外两路（会重启）：①restartOnNodeChange ON=auto-apply 立即整核入新节点；②选中节点被自动刷新下架=
 *   正确性必须重选出口 + 重启逃离运行核死节点（恒重启不受开关影响）。配合 reconcile 保留 id/选中节点，连接零中断。
 * - 经代理开关：全局三态策略 subscriptionProxyPolicy（follow=按 per-sub updateViaProxy / proxy=全强制经代理 /
 *   direct=全强制直连）作用于各订阅；经代理订阅若代理未运行则只跳过该订阅（冷启动鸡生蛋），挂起待代理就绪
 *   （onProxyStarted）补更，直连订阅照常更新。
 */

import type { ConfigManager } from './ConfigManager';
import type { LogManager } from './LogManager';
import type { SubscriptionService } from './SubscriptionService';
import { applySubscriptionRefresh, type SubscriptionFetch } from './subscription-refresh';
import type { UserConfig } from '../../shared/types';
import { sameSubscriptionRequest, subscriptionRequest } from '../../shared/subscription-request';
import { classifySubscriptionFailure } from '../../shared/subscription-preview';
import { filterServers } from '../../shared/subscription-filter';
import { DIRECT_SERVER_ID, isDirectSelection } from '../../shared/direct-selection';
import { pickViableFallbackExit } from '../../shared/fallback-exit';
import { referencedServerIds } from '../../shared/endpoint-routes';
import { BackoffTracker } from './backoff-tracker';

export class SubscriptionScheduler {
  private tickTimer: ReturnType<typeof setInterval> | null = null;
  private started = false;
  private isRunning = false; // 防重入（巡检与启动补更不并发）
  // 每订阅退避状态：累计失败次数 + 下次可尝试时刻
  private backoff = new BackoffTracker(
    SubscriptionScheduler.BACKOFF_BASE_MS,
    SubscriptionScheduler.BACKOFF_MAX_MS
  );
  private pendingProxyCatchup = false; // 经代理订阅因代理未起被跳过的挂起标记（启动补更与周期巡检轮均可置位），待代理就绪 onProxyStarted 补跑
  private startupTimer: ReturnType<typeof setTimeout> | null = null; // 启动补更句柄（stop 时清，防 8s 内 stop→start 武装双补更）

  private static readonly TICK_MS = 30 * 60_000; // 30 分钟巡检一次
  private static readonly STARTUP_DELAY_MS = 8_000; // 启动延迟，避开启动高峰
  private static readonly BACKOFF_BASE_MS = 5 * 60_000; // 退避基数 5 分钟
  private static readonly BACKOFF_MAX_MS = 6 * 60 * 60_000; // 退避上限 6 小时
  private static readonly DEFAULT_INTERVAL_HOURS = 12;
  // 启动 / 代理就绪补更免陈旧门时的最小间隔地板：防频繁重启把订阅源打爆
  private static readonly STARTUP_MIN_GAP_MS = 10 * 60_000;

  constructor(
    private readonly configManager: ConfigManager,
    private readonly subscriptionService: SubscriptionService,
    private readonly logManager: LogManager,
    private readonly getProxyRunning: () => boolean,
    private readonly notifyConfigChanged: (config: UserConfig) => void,
    // §2 待应用差集：自动刷新的 auto-apply / F14 强制重启入口（= proxyManager.applyConfigForcingRestart）。
    // 默认路径（restartOnNodeChange OFF 且选中节点未下架）仍只落盘并通知、不重启（守「不打断连接」）。
    private readonly applyConfigForcingRestart: (config: UserConfig) => void
  ) {}

  start(): void {
    if (this.started) return;
    this.started = true;

    this.startupTimer = setTimeout(() => {
      this.startupTimer = null;
      // 启动补更忽略陈旧阈值：开了「启动时更新」就应更新，而非"距上次≥12h才更"（仅守 10min 地板）
      this.runDueUpdates('启动补更', { ignoreStaleness: true }).catch((e) => {
        this.logManager.addLog('warn', `订阅启动补更异常: ${e}`, 'SubScheduler');
      });
    }, SubscriptionScheduler.STARTUP_DELAY_MS);

    this.tickTimer = setInterval(() => {
      this.runDueUpdates('周期更新').catch((e) => {
        this.logManager.addLog('warn', `订阅周期更新异常: ${e}`, 'SubScheduler');
      });
    }, SubscriptionScheduler.TICK_MS);
  }

  stop(): void {
    if (this.startupTimer) {
      clearTimeout(this.startupTimer);
      this.startupTimer = null;
    }
    if (this.tickTimer) {
      clearInterval(this.tickTimer);
      this.tickTimer = null;
    }
    this.started = false;
  }

  /** 代理就绪：补跑因 viaProxy + 代理未起而跳过的「启动补更」（忽略陈旧门，仅守 10min 地板）。 */
  onProxyStarted(): void {
    // isRunning 时不清 flag：已有更新在途，保留挂起标记待后续触发，避免补更被静默吞掉
    if (!this.pendingProxyCatchup || this.isRunning) return;
    this.pendingProxyCatchup = false;
    this.runDueUpdates('代理就绪补更', { ignoreStaleness: true }).catch((e) => {
      this.logManager.addLog('warn', `代理就绪补更异常: ${e}`, 'SubScheduler');
    });
  }

  private intervalMs(config: UserConfig): number {
    const h = config.subscriptionUpdateIntervalHours;
    const hours = typeof h === 'number' && h > 0 ? h : SubscriptionScheduler.DEFAULT_INTERVAL_HOURS;
    return hours * 3_600_000;
  }

  private async runDueUpdates(reason: string, opts?: { ignoreStaleness?: boolean }): Promise<void> {
    if (this.isRunning) return;
    this.isRunning = true;
    try {
      const config = await this.configManager.loadConfig();
      if (!config.autoUpdateSubscriptionOnStart) return; // 总开关未开
      const subs = config.subscriptions || [];
      // 清理已删除订阅的退避条目（仅内存，防无界增长）
      const subIds = new Set(subs.map((s) => s.id));
      this.backoff.prune(subIds);
      if (subs.length === 0) return;

      // per-sub 经代理：求值移进下方循环（每订阅 = 全局策略 subscriptionProxyPolicy 作用于该订阅 updateViaProxy）。
      // 先乐观清挂起，循环内遇「经代理但代理未起」的订阅再置 true——只跳过这些，直连订阅照常更新（鸡生蛋仅卡经代理项）。
      this.pendingProxyCatchup = false;

      const now = Date.now();
      const intervalMs = this.intervalMs(config);
      // 网络请求不占用配置写队列，成功和失败都等核对最新订阅后再处理。
      const fetched: Array<{ subId: string } & (SubscriptionFetch | { error: string })> = [];
      for (const sub of subs) {
        if (!sub.autoUpdate) continue;

        // 陈旧判断：从未更新或已超过间隔阈值；启动/代理就绪补更（ignoreStaleness）改为仅守 10min 地板
        const last = sub.lastUpdated ? Date.parse(sub.lastUpdated) : 0;
        const stale = opts?.ignoreStaleness
          ? !last || now - last >= SubscriptionScheduler.STARTUP_MIN_GAP_MS
          : !last || now - last >= intervalMs;
        if (!stale) continue;

        // 退避判断：失败源未到下次可尝试时刻则跳过
        if (!this.backoff.isEligible(sub.id, now)) continue;

        // per-sub 经代理且代理未起：跳过该订阅，挂起待代理就绪后补更（直连订阅不受影响）。
        // getProxyRunning 现取（非循环前快照）：代理在本轮拉取直连订阅期间就绪时，后续经代理订阅同轮即拉、不必等下个周期 tick。
        const { viaProxy, userAgent } = subscriptionRequest(config, sub);
        if (viaProxy && !this.getProxyRunning()) {
          this.pendingProxyCatchup = true;
          this.logManager.addLog(
            'info',
            `订阅「${sub.name}」经代理更新但代理未运行，本轮跳过（待代理就绪后自动补更）`,
            'SubScheduler'
          );
          continue;
        }

        try {
          // §16.3.4：条件 GET——provider 型订阅豁免；否则带上次 validator（304 → notModified 短路）。
          const conditional = sub.hasProviders
            ? undefined
            : { etag: sub.etag, lastModified: sub.lastModified };
          const result = await this.subscriptionService.fetchSubscription(
            sub.url,
            sub.id,
            viaProxy,
            userAgent,
            conditional
          );
          const servers = filterServers(result.servers, sub);
          if (!result.notModified && result.servers.length > 0 && servers.length === 0) {
            fetched.push({
              subId: sub.id,
              error: '过滤后没有剩余节点，已保留现有节点，请检查过滤关键词',
            });
          } else {
            fetched.push({ subId: sub.id, ...result, servers });
          }
        } catch (e) {
          // 原始异常可能含订阅凭据，只记录分类和状态码。
          const { errorKind, httpStatus } = classifySubscriptionFailure(e);
          fetched.push({ subId: sub.id, error: httpStatus ? `HTTP ${httpStatus}` : errorKind });
        }
      }

      if (fetched.length === 0) return;

      // 在同一事务内核对请求、合并节点并落盘，防止在途响应覆盖用户的编辑或手动刷新。
      const updated: string[] = [];
      let failed = 0;
      let referencedAffected = false;
      let selectedDelisted = false;
      let nodesChanged = false;
      const saved = await this.configManager.updateConfig((fresh) => {
        if (!fresh.autoUpdateSubscriptionOnStart) return null;
        const nowIso = new Date().toISOString();
        // F-A：仅「真实节点增/删/改」置位——304 / 内容等价的 200 不置。ON 开关据此只在真变更时 auto-apply，
        //   不在无变化的周期刷新空转重启（否则 ON 用户每个订阅更新间隔无谓断流一次）。
        // §2 矩阵 line 88「改/删被引用节点恒立即重启」（扩 F14）：被引用节点=选中/规则目标/detour链/
        //   endpoint（referencedServerIds 单一真值，与 canSkip 同口径）。循环前后各取一次引用集（refOld/refNext），
        //   任一被引用节点被本轮刷新增/删/改 → 运行核路由陈旧 → 恒重启对齐（不受开关，同手动路径 canSkip）。判据：
        //   删=不在最终 servers；增=新 id（不在 oldIds）；改=updatedAt===nowIso（reconcile 对内容变节点写本轮时间戳）。
        const refOld = referencedServerIds(fresh); // 循环前 fresh=旧 config
        const oldIds = new Set(fresh.servers.map((s) => s.id));
        // F14 逃死节点：仅当被下架的是「选中」节点才 reselect 存活出口（规则目标等被引用节点下架无需 reselect，
        //   重启后 generate 阶段处理悬空目标）。
        const selId =
          fresh.selectedServerId && !isDirectSelection(fresh.selectedServerId)
            ? fresh.selectedServerId
            : null;
        for (const f of fetched) {
          const sub = fresh.subscriptions?.find((x) => x.id === f.subId);
          if (!sub?.autoUpdate || !sameSubscriptionRequest(config, fresh, f.subId)) continue;
          if ('error' in f) {
            failed++;
            const { failures, delayMs } = this.backoff.recordFailure(sub.id, Date.now());
            this.logManager.addLog(
              'warn',
              `[${reason}] 订阅 [${sub.name}] 更新失败(第 ${failures} 次)，${Math.round(delayMs / 60_000)} 分钟后重试: ${f.error}`,
              'SubScheduler'
            );
            continue;
          }
          const diff = applySubscriptionRefresh(fresh, sub, f, {
            now: nowIso,
            deferSelection: true,
          });
          updated.push(sub.id);
          if (!diff.unchanged) nodesChanged = true;
        }

        if (updated.length === 0) return null;
        if (!nodesChanged) return fresh;
        const liveById = new Map(fresh.servers.map((s) => [s.id, s]));
        // §2 矩阵 line 88：任一被引用节点（refOld∪refNext，覆盖被删节点的旧引用 + 新增/改后的新引用）被本轮刷新
        //   增/删/改 → 运行核路由陈旧 → 恒重启对齐（同手动路径 canSkip 口径，不受开关）。
        const refNext = referencedServerIds(fresh); // 循环后 fresh=新 config（selectedServerId 仍=原 selId，reselect 在下方）
        for (const id of new Set([...refOld, ...refNext])) {
          const node = liveById.get(id);
          // 刷新前就已悬空的规则引用并非本轮删除，不能因此触发重启。
          if (oldIds.has(id) !== !!node || node?.updatedAt === nowIso) {
            referencedAffected = true;
            break;
          }
        }
        // F14：被下架的若是「选中」节点 → reselect 存活出口逃死节点（pickFallbackExit：无 latency 取首个候选，空则 direct）。
        selectedDelisted = !!selId && oldIds.has(selId) && !liveById.has(selId);
        if (selectedDelisted) {
          // 候选须过可用性谓词（排 subnet-only 组网节点，防静默直连，#291）；空则 DIRECT 哨兵。
          fresh.selectedServerId = pickViableFallbackExit(fresh.servers) ?? DIRECT_SERVER_ID;
        }
        return fresh;
      });
      if (!saved) return;
      for (const id of updated) this.backoff.recordSuccess(id);
      this.notifyConfigChanged(saved);
      // 变更源分流（§2 矩阵）：①被引用节点被增/删/改 = 正确性恒重启（不受开关）；②restartOnNodeChange ON 且**真有
      //   节点变更**（nodesChanged，非 304/内容等价空转）= auto-apply 全量入核。默认（OFF 且被引用节点未受影响）只落盘、
      //   新增未引用节点进「待应用」差集守「不打断连接」。applyConfigForcingRestart 内部 guard 代理未运行/换核窗口 + 单飞去抖。
      if (referencedAffected || (saved.restartOnNodeChange === true && nodesChanged)) {
        this.applyConfigForcingRestart(saved);
      }
      this.logManager.addLog(
        'info',
        `[${reason}] 订阅自动更新完成：成功 ${updated.length}，失败 ${failed}` +
          (selectedDelisted
            ? '（选中节点已下架，重选出口并重启）'
            : referencedAffected
              ? '（被引用节点变更，重启对齐）'
              : ''),
        'SubScheduler'
      );
    } finally {
      this.isRunning = false;
    }
  }
}
