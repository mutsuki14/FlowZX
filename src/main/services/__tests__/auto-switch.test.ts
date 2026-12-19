import { AutoSwitchService } from '../AutoSwitchService';
import type { UserConfig } from '../../../shared/types';
function fixture(policy?: UserConfig['autoSwitchPoolPolicy']) {
  let config = {
    autoSwitchNode: true,
    selectedServerId: '0',
    autoSwitchPoolPolicy: policy,
    autoSwitchFallbackPool: ['1'],
    servers: Array.from({ length: 101 }, (_, i) => ({
      id: String(i),
      name: String(i),
      address: String(i),
      port: 80,
    })),
  } as UserConfig;
  const switchMode = jest.fn();
  const svc = new AutoSwitchService(
    {
      loadConfig: async () => config,
      updateConfig: async (fn: (c: UserConfig) => UserConfig | null) => {
        const next = fn(config);
        if (next) config = next;
        return next;
      },
    } as never,
    { getStatus: () => ({ running: true }), isLifecycleBusy: () => false, switchMode } as never,
    { addLog: jest.fn() } as never,
    () => null
  );
  svc.enable();
  const run = async () => {
    try {
      await svc['triggerSwitch']('test', '0');
    } finally {
      svc.destroy();
    }
  };
  return {
    svc,
    run,
    switchMode,
    patch: (fields: Partial<UserConfig>) => {
      config = { ...config, ...fields };
    },
  };
}
it('bounds probes, retains concurrent edits and breaks latency ties in original order', async () => {
  const f = fixture();
  f.patch({ autoSwitchFallbackPool: [] });
  let n = 0,
    peak = 0;
  f.svc['measureLatency'] = async () => {
    peak = Math.max(peak, ++n);
    await Promise.resolve();
    n--;
    f.patch({ enableIPv6: true });
    return 5;
  };
  await f.run();
  expect(peak).toBe(16);
  expect(f.switchMode).toHaveBeenCalledWith(
    expect.objectContaining({ enableIPv6: true, selectedServerId: '1' })
  );
});
it.each(['strict', 'preferred'] as const)('respects %s after pool failure', async (policy) => {
  const f = fixture(policy);
  f.svc['measureLatency'] = async (host) => (host === '1' ? null : 12);
  await f.run();
  expect(f.switchMode).toHaveBeenCalledTimes(policy === 'strict' ? 0 : 1);
});
it.each(['manual', 'removed', 'disabled', 'cancel'] as const)(
  'abandons obsolete result: %s',
  async (action) => {
    const f = fixture();
    f.svc['measureLatency'] = async () => {
      if (action === 'manual') f.patch({ selectedServerId: '2' });
      if (action === 'removed') f.patch({ servers: [] });
      if (action === 'disabled') f.svc.disable();
      if (action === 'cancel') f.svc.cancelPending();
      return 4;
    };
    await f.run();
    expect(f.switchMode).not.toHaveBeenCalled();
  }
);

it('resumes a budget-limited pass instead of repeating the first nodes', async () => {
  const f = fixture();
  const seen: string[] = [];
  const clock = jest.spyOn(Date, 'now');
  let now = 1000000;
  clock.mockImplementation(() => now);
  f.patch({ autoSwitchFallbackPool: [] });
  f.svc['measureLatency'] = async (host) => {
    seen.push(host);
    now += 12000;
    return null;
  };
  try {
    await f.svc['triggerSwitch']('test', '0');
    expect(f.svc.snapshot().history[0].result).toBe('partial');
    now += 61000;
    await f.svc['triggerSwitch']('test', '0');
    expect(seen).toEqual(['1', '2']);
    expect(f.svc.snapshot().coverage).toEqual({ completed: 1, total: 100 });
  } finally {
    clock.mockRestore();
    f.svc.destroy();
  }
});
