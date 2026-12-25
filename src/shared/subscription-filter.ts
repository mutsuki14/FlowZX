/**
 * 订阅节点按名称过滤（与安卓端 NodeFilter 同规则）：关键词以逗号、| 或换行分隔，不区分大小写，
 * 名称包含任意一个即匹配；留空不限制。
 */
import type { ServerConfig, SubscriptionConfig } from './types';

export type NodeFilter = Pick<SubscriptionConfig, 'include' | 'exclude'>;

const keywords = (text?: string) =>
  (text ?? '')
    .split(/[,，|\n]/)
    .map((k) => k.trim().toLowerCase())
    .filter(Boolean);

export function filterServers(servers: ServerConfig[], filter: NodeFilter): ServerConfig[] {
  const keep = keywords(filter.include);
  const drop = keywords(filter.exclude);
  if (keep.length === 0 && drop.length === 0) return servers;

  const kept = new Set<ServerConfig>();
  const byId = new Map(servers.map((s) => [s.id, s]));
  for (const s of servers) {
    const name = s.name.toLowerCase();
    if (keep.length > 0 && !keep.some((k) => name.includes(k))) continue;
    if (drop.some((k) => name.includes(k))) continue;
    // 保留下来的节点所依赖的前置节点一并保留：删掉前置会让该节点绕过代理链直接连接
    for (
      let cur: ServerConfig | undefined = s;
      cur && !kept.has(cur);
      cur = cur.detour ? byId.get(cur.detour) : undefined
    ) {
      kept.add(cur);
    }
  }
  return servers.filter((s) => kept.has(s));
}

/** 过滤条件是否有实质变化（空格、大小写、分隔符差异不算）。 */
export function sameFilter(a: NodeFilter, b: NodeFilter): boolean {
  const norm = (f: NodeFilter) => JSON.stringify([keywords(f.include), keywords(f.exclude)]);
  return norm(a) === norm(b);
}
