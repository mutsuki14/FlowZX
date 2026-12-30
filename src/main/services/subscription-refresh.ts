import type { SubscriptionConfig, UserConfig } from '../../shared/types';
import { DIRECT_SERVER_ID } from '../../shared/direct-selection';
import { pickViableFallbackExit } from '../../shared/fallback-exit';
import { filterServers } from '../../shared/subscription-filter';
import { applySubscriptionPreferredCore } from '../../shared/xray';
import { SubscriptionService, type SubscriptionUpdateResult } from './SubscriptionService';

export type SubscriptionFetch = Awaited<ReturnType<SubscriptionService['fetchSubscription']>>;

/** 在配置事务中合并一次刷新或表单保存。调用方已检查过滤结果，304 除外。 */
export function applySubscriptionRefresh(
  config: UserConfig,
  sub: SubscriptionConfig,
  result: SubscriptionFetch,
  options: { now?: string; keepFailedProviders?: boolean; deferSelection?: boolean } = {}
): SubscriptionUpdateResult {
  const now = options.now ?? new Date().toISOString();
  const unchanged = {
    success: true,
    addedServers: 0,
    updatedServers: 0,
    deletedServers: 0,
    unchanged: true,
  };
  sub.lastUpdated = now;
  if (result.notModified) {
    if (result.etag) sub.etag = result.etag;
    if (result.lastModified) sub.lastModified = result.lastModified;
    return unchanged;
  }

  // 200 响应撤销的验证器也要清除，避免下次误命中 304。
  if (result.userInfo) sub.userInfo = result.userInfo;
  sub.etag = result.etag;
  sub.lastModified = result.lastModified;
  sub.hasProviders = result.hasProviders;

  const old = config.servers.filter((s) => s.subscriptionId === sub.id);
  const incoming = applySubscriptionPreferredCore(result.servers, sub.preferredCore);
  const diff = SubscriptionService.reconcileServers(old, incoming, now);
  if (!diff.contentChanged && !result.partial) return unchanged;

  // 部分 provider 暂时不可用时保留其旧节点，但不能把旧地址的节点带到新订阅源。
  let kept = diff.servers;
  if (options.keepFailedProviders !== false && result.partial && diff.deletedIds.size > 0) {
    const leftover = SubscriptionService.leftoverToKeep(
      old,
      diff.deletedIds,
      result.failedProviders
    );
    kept = filterServers([...kept, ...leftover], sub);
  }
  config.servers = [...config.servers.filter((s) => s.subscriptionId !== sub.id), ...kept];
  // 选中节点下架时优先选择仍可用的出口，避免置空后重启流量意外直连。
  const selected = config.selectedServerId;
  if (
    !options.deferSelection &&
    selected &&
    diff.deletedIds.has(selected) &&
    !kept.some((s) => s.id === selected)
  ) {
    config.selectedServerId = pickViableFallbackExit(config.servers) ?? DIRECT_SERVER_ID;
  }
  return {
    success: true,
    addedServers: diff.added,
    updatedServers: diff.updated,
    deletedServers: diff.deleted - (kept.length - diff.servers.length),
    userInfo: result.userInfo,
  };
}
