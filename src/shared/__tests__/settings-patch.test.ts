import { applySettingsEdit, settingsEdit } from '../settings-patch';
import type { UserConfig } from '../types';
const base = {
  servers: [{ id: 'a' }],
  language: 'en-US',
  dnsConfig: { dnsTimeoutMs: 800, enableFakeIp: false },
  tunConfig: { mtu: 1300 },
} as UserConfig;
it('merges concurrent independent fields and does not transmit unrelated collections', () => {
  const edit = settingsEdit(base, { dnsConfig: { dnsTimeoutMs: 1000 }, tunConfig: { mtu: 1400 } });
  expect(JSON.stringify(edit)).not.toContain('servers');
  const current = applySettingsEdit(
    base,
    settingsEdit(base, { dnsConfig: { enableFakeIp: true }, language: 'zh-CN' })
  )!;
  const merged = applySettingsEdit(current, edit)!;
  expect(merged).toMatchObject({
    language: 'zh-CN',
    dnsConfig: { enableFakeIp: true, dnsTimeoutMs: 1000 },
    tunConfig: { mtu: 1400 },
  });
  expect(merged.servers).toBe(base.servers);
  expect(applySettingsEdit(merged, edit)).toBeNull();
});
it('rejects conflicting batches without partial writes and supports clearing options', () => {
  const current = { ...base, dnsConfig: { ...base.dnsConfig!, dnsTimeoutMs: 1200 } };
  expect(() =>
    applySettingsEdit(
      current,
      settingsEdit(base, { language: 'zh-CN', dnsConfig: { dnsTimeoutMs: undefined } })
    )
  ).toThrow('Settings changed');
  expect(current.language).toBe('en-US');
  expect(
    applySettingsEdit(current, settingsEdit(current, { dnsConfig: { dnsTimeoutMs: undefined } }))
      ?.dnsConfig?.dnsTimeoutMs
  ).toBeUndefined();
});
it('rejects unsupported fields', () => {
  expect(() =>
    applySettingsEdit(base, { changes: { unknown: true } as never, expected: {} })
  ).toThrow('Unsupported');
});
