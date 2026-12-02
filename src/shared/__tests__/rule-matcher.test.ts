import { matchCustomRule, type MatchableRule } from '../rule-matcher';

describe('shared/rule-matcher', () => {
  const rules: MatchableRule[] = [
    { id: '1', enabled: false, type: 'domain', value: 'disabled.com', action: 'reject' },
    { id: '2', enabled: true, type: 'domain', value: 'api.openai.com', action: 'proxy' },
    { id: '3', enabled: true, type: 'domain_suffix', value: 'cn', action: 'direct' },
    { id: '4', enabled: true, type: 'domain_keyword', value: 'doubleclick', action: 'reject' },
    {
      id: '5',
      enabled: true,
      type: 'domain_regex',
      value: '^cdn\\d+\\.example\\.com$',
      action: 'proxy',
    },
    { id: '6', enabled: true, type: 'ip_cidr', value: '192.168.1.0/24', action: 'direct' },
    { id: '7', enabled: true, type: 'process_name', value: 'WeChat.exe', action: 'direct' },
  ];

  it('skips disabled rules and falls back to defaultRoute', () => {
    const res = matchCustomRule('disabled.com', rules, 'proxy');
    expect(res.matched).toBe(false);
    expect(res.rule).toBeNull();
    expect(res.action).toBe('proxy');
  });

  it('matches exact domain, suffix, keyword, regex, ip_cidr, and process_name top-down', () => {
    expect(matchCustomRule('API.OPENAI.COM', rules).rule?.id).toBe('2');
    expect(matchCustomRule('www.baidu.cn', rules).rule?.id).toBe('3');
    expect(matchCustomRule('ad.doubleclick.net', rules).rule?.id).toBe('4');
    expect(matchCustomRule('cdn42.example.com', rules).rule?.id).toBe('5');
    expect(matchCustomRule('192.168.1.55', rules).rule?.id).toBe('6');
    expect(matchCustomRule('C:\\Program Files\\WeChat\\WeChat.exe', rules).rule?.id).toBe('7');
  });
});
