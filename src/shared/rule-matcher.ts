import { cidrContains } from './ip';

/**
 * PC 端规则命中诊断器（纯函数，主进程与渲染端共用）。
 * 自上而下按顺序评估自定义规则，返回首条命中的规则及最终动作；未命中则返回兜底路由。
 */
export interface MatchableRule {
  id: string;
  enabled: boolean;
  type: string;
  value: string;
  action: string;
}

export interface RuleMatchResult {
  matched: boolean;
  rule: MatchableRule | null;
  action: string;
}

function matchSingleRule(query: string, lowerQuery: string, rule: MatchableRule): boolean {
  const rawVal = (rule.value || '').trim();
  if (!rawVal) return false;
  const v = rawVal.toLowerCase();
  switch (rule.type) {
    case 'domain':
      return lowerQuery === v;
    case 'domain_suffix':
      return lowerQuery === v || lowerQuery.endsWith(`.${v}`);
    case 'domain_keyword':
      return lowerQuery.includes(v);
    case 'domain_regex':
      try {
        return new RegExp(rawVal, 'i').test(query);
      } catch {
        return false;
      }
    case 'ip_cidr':
      // An address (not another range) against a single strict CIDR or host.
      return (
        /^[a-f0-9:.]+$/.test(lowerQuery) &&
        /^[a-f0-9:.]+(?:\/(?:0|[1-9]\d{0,2}))?$/.test(v) &&
        cidrContains(v, lowerQuery)
      );
    case 'process_name':
      return lowerQuery === v || lowerQuery.endsWith(`/${v}`) || lowerQuery.endsWith(`\\${v}`);
    default:
      return false;
  }
}

export function matchCustomRule(
  query: string,
  rules: readonly MatchableRule[],
  defaultRoute: 'proxy' | 'direct' = 'proxy'
): RuleMatchResult {
  const trimmed = query.trim();
  if (!trimmed) {
    return { matched: false, rule: null, action: defaultRoute };
  }
  const lowerQuery = trimmed.toLowerCase();
  for (let i = 0; i < rules.length; i++) {
    const rule = rules[i];
    if (!rule.enabled) continue;
    if (matchSingleRule(trimmed, lowerQuery, rule)) {
      return { matched: true, rule, action: rule.action };
    }
  }
  return { matched: false, rule: null, action: defaultRoute };
}
