import { IpcMainInvokeEvent, dialog } from 'electron';
import * as fs from 'fs/promises';
import * as path from 'path';
import { IPC_CHANNELS } from '../../../shared/ipc-channels';
import type { SubscriptionConfig, ImportParseResult, UserConfig } from '../../../shared/types';
import { registerIpcHandler } from '../ipc-handler';
import { SubscriptionService, SubscriptionUpdateResult } from '../../services/SubscriptionService';
import {
  classifySubscriptionFailure,
  type SubscriptionPreviewResult,
  type SubscriptionSaveRequest,
  type SubscriptionSaveResult,
} from '../../../shared/subscription-preview';
import { ConfigManager } from '../../services/ConfigManager';
import { sameSubscriptionRequest, subscriptionRequest } from '../../../shared/subscription-request';
import { applyPreferredCoreToExistingServers } from '../../../shared/xray';
import { filterServers, sameFilter, type NodeFilter } from '../../../shared/subscription-filter';
import {
  applySubscriptionRefresh,
  type SubscriptionFetch,
} from '../../services/subscription-refresh';
import { mt } from '../../i18n';
import { randomUUID } from 'crypto';

/**
 * @param applyConfigForcingRestart §16.3.4b：手动订阅更新（节点集变化）→ 强制核去抖重启入池（绕 P2-A）。call-time 取
 *   proxyManager（对齐 scheduler 装配、防循环依赖）；缺省=不重启（如单测/无代理实例）。
 */
export function registerSubscriptionHandlers(
  subscriptionService: SubscriptionService,
  configManager: ConfigManager,
  applyConfigForcingRestart?: (config: UserConfig) => void
): void {
  registerIpcHandler<
    { subscription: Omit<SubscriptionConfig, 'id' | 'createdAt'> },
    SubscriptionConfig
  >(
    IPC_CHANNELS.SUBSCRIPTION_ADD,
    async (
      _event: IpcMainInvokeEvent,
      args: { subscription: Omit<SubscriptionConfig, 'id' | 'createdAt'> }
    ) => {
      const config = await configManager.loadConfig();
      if (!config.subscriptions) {
        config.subscriptions = [];
      }

      const now = new Date().toISOString();
      const newSubscription: SubscriptionConfig = {
        ...args.subscription,
        id: randomUUID(),
        createdAt: now,
      };

      config.subscriptions.push(newSubscription);
      await configManager.saveConfig(config);

      return newSubscription;
    }
  );

  // 对话框新增和编辑共用：先在事务外拉取一次，校验通过才把订阅和节点一起提交。
  // 本地导入的 SUBSCRIPTION_ADD 仍然只登记地址，不联网。
  registerIpcHandler<SubscriptionSaveRequest, SubscriptionSaveResult>(
    IPC_CHANNELS.SUBSCRIPTION_SAVE,
    async (_event, { subscription: draft, id }) => {
      const base = await configManager.loadConfig();
      const prev = id === undefined ? undefined : base.subscriptions?.find((s) => s.id === id);
      if (id !== undefined && !prev) return { ok: false, errorKind: 'stale' };
      const sub: SubscriptionConfig = {
        id: prev?.id ?? randomUUID(),
        createdAt: prev?.createdAt ?? new Date().toISOString(),
        name: draft.name.trim(),
        url: draft.url.trim(),
        autoUpdate: draft.autoUpdate,
        include: draft.include?.trim() || undefined,
        exclude: draft.exclude?.trim() || undefined,
        preferredCore: draft.preferredCore,
        userAgent: draft.userAgent?.trim() || undefined,
        updateViaProxy: draft.updateViaProxy,
      };
      const request = subscriptionRequest(base, sub);
      const sameSource = prev?.url === sub.url;
      const needsFetch =
        !prev ||
        !sameSource ||
        !sameFilter(prev, sub) ||
        subscriptionRequest(base, prev).userAgent !== request.userAgent;
      let result: SubscriptionFetch | undefined;
      if (needsFetch) {
        try {
          // 过滤、UA 或地址变化时必须全量拉取，旧 ETag 无法证明本地节点集仍适用。
          result = await subscriptionService.fetchSubscription(
            sub.url,
            sub.id,
            request.viaProxy,
            request.userAgent
          );
        } catch (error) {
          return { ok: false, ...classifySubscriptionFailure(error) };
        }
        if (result.notModified || !result.servers.length) return { ok: false, errorKind: 'empty' };
        result.servers = filterServers(result.servers, sub);
        if (!result.servers.length) return { ok: false, errorKind: 'filtered' };
      }

      let restart = false;
      const saved = await configManager.updateConfig((config) => {
        if (prev && !sameSubscriptionRequest(base, config, prev.id)) return null;
        const latestRequest = subscriptionRequest(config, sub);
        if (
          result &&
          (latestRequest.viaProxy !== request.viaProxy ||
            latestRequest.userAgent !== request.userAgent)
        )
          return null;
        const subs = (config.subscriptions ??= []);
        const index = subs.findIndex((s) => s.id === sub.id);
        if (prev) {
          const current = subs[index];
          // 编辑时不覆盖另一个窗口或导入操作刚修改的表单。
          if (
            current.name !== prev.name ||
            current.autoUpdate !== prev.autoUpdate ||
            current.preferredCore !== prev.preferredCore ||
            current.userAgent !== prev.userAgent ||
            current.updateViaProxy !== prev.updateViaProxy
          )
            return null;
          if (sameSource) sub.userInfo = current.userInfo;
          if (!result) {
            sub.lastUpdated = current.lastUpdated;
            sub.etag = current.etag;
            sub.lastModified = current.lastModified;
            sub.hasProviders = current.hasProviders;
          }
          subs[index] = sub;
        } else {
          subs.push(sub);
        }
        if (result) {
          const diff = applySubscriptionRefresh(config, sub, result, {
            keepFailedProviders: !!sameSource,
          });
          restart =
            !diff.unchanged && (!result.partial || !prev || !sameSource || !sameFilter(prev, sub));
        }
        if (prev && (prev.preferredCore ?? 'sing-box') !== (sub.preferredCore ?? 'sing-box')) {
          const applied = applyPreferredCoreToExistingServers(
            config.servers,
            sub.id,
            sub.preferredCore
          );
          config.servers = applied.servers;
          restart ||= applied.changed;
        }
        return config;
      });
      if (!saved) return { ok: false, errorKind: 'stale' };
      if (restart) applyConfigForcingRestart?.(saved);
      return { ok: true, sub };
    }
  );

  registerIpcHandler<{ subscriptionId: string }, void>(
    IPC_CHANNELS.SUBSCRIPTION_DELETE,
    async (_event: IpcMainInvokeEvent, args: { subscriptionId: string }) => {
      const config = await configManager.loadConfig();
      if (!config.subscriptions) return;

      const index = config.subscriptions.findIndex((s) => s.id === args.subscriptionId);
      if (index === -1) {
        throw new Error(`订阅不存在: ${args.subscriptionId}`);
      }

      config.subscriptions.splice(index, 1);

      config.servers = config.servers.filter((s) => s.subscriptionId !== args.subscriptionId);

      if (config.selectedServerId) {
        const stillExists = config.servers.some((s) => s.id === config.selectedServerId);
        if (!stillExists) {
          config.selectedServerId = null;
        }
      }

      await configManager.saveConfig(config);
    }
  );

  registerIpcHandler<{ subscriptionId: string }, SubscriptionUpdateResult>(
    IPC_CHANNELS.SUBSCRIPTION_UPDATE_SERVERS,
    async (_event: IpcMainInvokeEvent, args: { subscriptionId: string }) => {
      const config = await configManager.loadConfig();
      if (!config.subscriptions) throw new Error('没有订阅配置');

      const subscription = config.subscriptions.find((s) => s.id === args.subscriptionId);
      if (!subscription) {
        throw new Error(`订阅不存在: ${args.subscriptionId}`);
      }

      try {
        // provider 可能独立变化，不能只凭主正文的 304 跳过。
        const conditional = subscription.hasProviders
          ? undefined
          : { etag: subscription.etag, lastModified: subscription.lastModified };
        const request = subscriptionRequest(config, subscription);
        const result = await subscriptionService.fetchSubscription(
          subscription.url,
          subscription.id,
          request.viaProxy,
          request.userAgent,
          conditional
        );
        const filtered = filterServers(result.servers, subscription);
        if (!result.notModified && filtered.length === 0) throw new Error(mt('subFilterEmpty'));

        let diff: SubscriptionUpdateResult | undefined;
        const saved = await configManager.updateConfig((latest) => {
          if (!sameSubscriptionRequest(config, latest, subscription.id)) return null;
          const current = latest.subscriptions!.find((s) => s.id === subscription.id)!;
          diff = applySubscriptionRefresh(latest, current, { ...result, servers: filtered });
          return latest;
        });
        if (!saved || !diff) throw new Error(mt('subStale'));
        // 部分 provider 失败时可能已完整恢复旧节点，沿用不重启策略。
        if (!diff.unchanged && !result.partial) applyConfigForcingRestart?.(saved);
        return diff;
      } catch (error: any) {
        return {
          success: false,
          addedServers: 0,
          updatedServers: 0,
          deletedServers: 0,
          error: error.message,
        };
      }
    }
  );

  // 显式预览不写配置，使用与保存和刷新相同的全局策略。
  registerIpcHandler<
    { url: string; viaProxy?: boolean; userAgent?: string } & NodeFilter,
    SubscriptionPreviewResult
  >(
    IPC_CHANNELS.SUBSCRIPTION_PREVIEW,
    async (
      _event: IpcMainInvokeEvent,
      args: { url: string; viaProxy?: boolean; userAgent?: string } & NodeFilter
    ) => {
      const config = await configManager.loadConfig();
      return subscriptionService.previewSubscription(args.url, {
        ...subscriptionRequest(config, {
          updateViaProxy: args.viaProxy,
          userAgent: args.userAgent,
        }),
        include: args.include,
        exclude: args.exclude,
      });
    }
  );

  // 本地导入解析（不联网）：文件/文本 → 预览（自建节点 + Clash 订阅条目 + 统计）。不可识别格式 throw → 渲染端门控报错。
  registerIpcHandler<{ text: string }, ImportParseResult>(
    IPC_CHANNELS.LOCAL_IMPORT_PARSE,
    async (_event: IpcMainInvokeEvent, args: { text: string }) => {
      return subscriptionService.parseLocalContent(args?.text ?? '');
    }
  );

  // 本地导入选文件：弹系统原生文件对话框 + 读内容回传。替代渲染端 HTML <input type=file>——避开 Chromium 原生
  // 控件英文文案（"Choose File / No file chosen"，受 Chromium app locale 控、非 i18next），系统对话框天然跟随
  // 系统语言、文件名+按钮走 i18next；10 MB 上限与解析门限（local-import-dialog）一致。取消返 canceled，读失败返 error。
  registerIpcHandler<
    void,
    { canceled: boolean; content?: string; fileName?: string; error?: 'too_large' | 'read_failed' }
  >(IPC_CHANNELS.LOCAL_IMPORT_PICK_FILE, async (_event: IpcMainInvokeEvent) => {
    const result = await dialog.showOpenDialog({
      title: mt('localImportPickTitle'),
      filters: [
        { name: mt('localImportFilterConfig'), extensions: ['json', 'yaml', 'yml', 'txt', 'conf'] },
        { name: mt('localImportFilterAll'), extensions: ['*'] },
      ],
      properties: ['openFile'],
    });
    if (result.canceled || result.filePaths.length === 0) {
      return { canceled: true };
    }
    const filePath = result.filePaths[0];
    try {
      const stat = await fs.stat(filePath);
      if (stat.size > 10 * 1024 * 1024) {
        return { canceled: false, error: 'too_large' };
      }
      const content = await fs.readFile(filePath, 'utf-8');
      return { canceled: false, content, fileName: path.basename(filePath) };
    } catch {
      return { canceled: false, error: 'read_failed' };
    }
  });

  // 启动补更/周期更新已由 SubscriptionScheduler 接管（含退避+防丢更新两阶段），此处不再注册 UPDATE_ALL
}
