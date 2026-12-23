import type { UserConfig } from './types';

// Settings never replace unrelated collections. DNS/TUN edits
// compare only touched leaves, so two windows can edit independent options.
const fields = [
  'appRoutingEnabled',
  'selectedServerId',
  'proxyModeType',
  'appRules',
  'customRules',
  'customAppPresets',
  'servers',
  'autoStart',
  'silentStart',
  'autoConnect',
  'minimizeToTray',
  'autoCheckUpdate',
  'autoLightweightMode',
  'rememberWindowSize',
  'autoPrivacyMode',
  'desktopNotifications',
  'disableAutoRestartOnConfigChange',
  'hardwareAcceleration',
  'toggleProxyShortcut',
  'handleImportLinks',
  'windowEffects',
  'language',
  'autoUpdateCore',
  'restrictCoreUpdateToCompatibleMinor',
  'coreIncludePrerelease',
  'xrayIncludePrerelease',
  'logLevel',
  'disableLogFile',
  'diagnosticCapture',
  'singboxDashboard',
  'autoSwitchFallbackPool',
  'autoSwitchPoolPolicy',
  'fakeIpFilter',
  'resolveDestination',
  'allowLan',
  'bypassLAN',
  'autoSwitchNode',
  'meshLoginFallbackDirect',
  'enableIPv6',
  'blockQuic',
  'blockBrowserDoh',
  'interruptConnectionsOnSwitch',
  'restartOnNodeChange',
  'tlsFragment',
  'autoUpdateSubscriptionOnStart',
  'speedTestUrl',
  'mixedPort',
  'fakeIpFilterList',
  'bypassLANList',
  'browserDohList',
  'webrtcLeakProtection',
  'subscriptionUpdateIntervalHours',
  'subscriptionProxyPolicy',
  'mainSessionViaProxy',
] as const satisfies readonly (keyof UserConfig)[];
export type SettingsPatch = Partial<Pick<UserConfig, (typeof fields)[number]>> & {
  dnsConfig?: Partial<NonNullable<UserConfig['dnsConfig']>>;
  tunConfig?: Partial<UserConfig['tunConfig']>;
};
export interface SettingsEdit {
  changes: SettingsPatch;
  expected: SettingsPatch;
}
export interface SettingsDelta {
  patch: Partial<UserConfig>;
  revision: number;
}
const allowed = new Set<string>(fields);
const sections = {
  dnsConfig: new Set([
    'enableFakeIp',
    'fakeIpTunAutoEnable',
    'extraDomesticDns',
    'extraForeignDns',
    'domesticDns',
    'foreignDns',
    'dnsTimeoutMs',
    'resolveNodeDomainsAhead',
    'takeoverSystemDns',
    'optimisticCache',
    'nodeResolverPool',
    'nodeResolverSingle',
    'nodeResolverCustom',
  ]),
  tunConfig: new Set([
    'mtu',
    'inboundExcludeCidrs',
    'neighborDomains',
    'macFilterMode',
    'macFilterList',
    'stack',
  ]),
};
export function settingsEdit(base: UserConfig, changes: SettingsPatch): SettingsEdit {
  const expected: SettingsPatch = {};
  for (const key of Object.keys(changes) as (keyof SettingsPatch)[]) {
    if (key === 'dnsConfig' || key === 'tunConfig') {
      const section = base[key] as Record<string, unknown> | undefined;
      Object.assign(expected, {
        [key]: Object.fromEntries(Object.keys(changes[key] ?? {}).map((k) => [k, section?.[k]])),
      });
    } else Object.assign(expected, { [key]: base[key] });
  }
  return { changes, expected };
}

// Compare-and-set the full batch or reject it. Arrays are atomic values.
export function applySettingsEdit(
  current: UserConfig,
  { changes, expected }: SettingsEdit
): UserConfig | null {
  let changed = false;
  function merge(base: object, patch: object, previous: object, keys: Set<string>) {
    const result: Record<string, unknown> = { ...base };
    for (const [key, value] of Object.entries(patch)) {
      if (!keys.has(key)) throw new Error('Unsupported setting: ' + key);
      const actual = JSON.stringify(result[key]);
      if (actual === JSON.stringify(value)) continue;
      if (actual !== JSON.stringify((previous as Record<string, unknown>)[key]))
        throw new Error('Settings changed. Reload before retrying.');
      result[key] = value;
      changed = true;
    }
    return result;
  }
  const { dnsConfig, tunConfig, ...flat } = changes;
  const result = merge(current, flat, expected, allowed);
  if (dnsConfig)
    result.dnsConfig = merge(
      current.dnsConfig ?? {},
      dnsConfig,
      expected.dnsConfig ?? {},
      sections.dnsConfig
    );
  if (tunConfig)
    result.tunConfig = merge(
      current.tunConfig ?? {},
      tunConfig,
      expected.tunConfig ?? {},
      sections.tunConfig
    );
  return changed ? (result as unknown as UserConfig) : null;
}
