import { findImportLink, parseImportText } from '../import-link';

const url = 'https://a.test.com/sub?token=1&x=2';
const enc = encodeURIComponent(url);

describe('parseImportText', () => {
  it.each([
    `clash://install-config?url=${enc}&name=My%20Sub`,
    `sing-box://import-remote-profile?url=${enc}#My%20Sub`,
    `flowzx://import?name=My+Sub&url=${enc}`,
    `sub://${Buffer.from(url).toString('base64')}#My%20Sub`,
    `${url}#My%20Sub`,
  ])('识别订阅 %s', (text) => {
    const r = parseImportText(text);
    expect(r).toMatchObject({ kind: 'subscription', name: 'My Sub' });
    expect(r?.kind === 'subscription' && r.url.startsWith(url)).toBe(true);
  });

  it('没有名称时用域名', () =>
    expect(parseImportText(url)).toEqual({ kind: 'subscription', name: 'a.test.com', url }));

  it.each(['http://u:p@1.2.3.4:8080#n', 'vless://x@h:443#n', 'proxies:\n  - {}', `${url}\nss://x`])(
    '其余内容交给导入解析 %s',
    (text) => expect(parseImportText(text)).toEqual({ kind: 'text', text })
  );

  it.each([
    '',
    'clash://quit',
    'clash://install-config?url=file%3A%2F%2F%2Fetc%2Fpasswd',
    'sub://%%',
  ])('拒绝 %s', (text) => expect(parseImportText(text)).toBeNull());
});

describe('findImportLink', () => {
  it('只取一键导入链接', () => {
    expect(findImportLink(['app.exe', '--hidden', 'clash://install-config?url=x'])).toBe(
      'clash://install-config?url=x'
    );
    expect(findImportLink(['C:\\FlowZ.exe', '--hidden', 'https://x', 'file:///x'])).toBeNull();
    expect(findImportLink(['clash://' + 'x'.repeat(20000)])).toBeNull();
  });
});
