import type { SubscriptionConfig, UserConfig } from './types';
import { sameFilter } from './subscription-filter';
import { resolveSubscriptionViaProxy } from './subscription-proxy';

/** 预览、保存、手动和自动更新都按同一套全局覆盖策略发请求。 */
export function subscriptionRequest(
  config: UserConfig,
  sub: Pick<SubscriptionConfig, 'userAgent' | 'updateViaProxy'>
) {
  return {
    viaProxy: resolveSubscriptionViaProxy(config.subscriptionProxyPolicy, sub.updateViaProxy),
    userAgent: sub.userAgent?.trim() || config.subscriptionUserAgent?.trim() || undefined,
  };
}

/** 网络返回后在写入事务中复核。重命名等本地修改不使响应失效，合并时使用最新值。 */
export function sameSubscriptionRequest(a: UserConfig, b: UserConfig, id: string): boolean {
  const prev = a.subscriptions?.find((s) => s.id === id);
  const next = b.subscriptions?.find((s) => s.id === id);
  if (!prev || !next || prev.url !== next.url || prev.lastUpdated !== next.lastUpdated)
    return false;
  const before = subscriptionRequest(a, prev);
  const after = subscriptionRequest(b, next);
  return (
    before.viaProxy === after.viaProxy &&
    before.userAgent === after.userAgent &&
    sameFilter(prev, next)
  );
}
