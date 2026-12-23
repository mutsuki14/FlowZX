import { safeExternalUrl } from '../url';
import { LOGIN_ITEMS_SETTINGS_URL } from '../constants';

describe('safeExternalUrl', () => {
  it('放行 http(s) 与登录项设置深链', () => {
    expect(safeExternalUrl('https://github.com/a')).toBe('https://github.com/a');
    expect(safeExternalUrl('http://127.0.0.1:9090/ui')).toBe('http://127.0.0.1:9090/ui');
    expect(safeExternalUrl(LOGIN_ITEMS_SETTINGS_URL)).toBe(LOGIN_ITEMS_SETTINGS_URL);
  });
  it.each([
    'file:///C:/Windows/System32/calc.exe',
    'smb://host/share',
    'javascript:alert(1)',
    'ms-msdt:/id',
    'x-apple.systempreferences:com.apple.preference.security',
    '',
    null,
  ])('拒绝 %s', (url) => {
    expect(safeExternalUrl(url)).toBeNull();
  });
});
