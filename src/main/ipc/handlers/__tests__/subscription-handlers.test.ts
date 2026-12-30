/** 手动更新订阅时的节点名称过滤：生效、不清空订阅、provider 部分失败时同样生效。 */
const registered = new Map<string, (event: unknown, args: unknown) => Promise<unknown>>();
jest.mock('../../ipc-handler', () => ({
  registerIpcHandler: (channel: string, handler: (e: unknown, a: unknown) => Promise<unknown>) => {
    registered.set(channel, handler);
  },
}));
jest.mock('electron', () => ({ dialog: {}, app: { getVersion: () => '1.0.0' } }));

import { IPC_CHANNELS } from '../../../../shared/ipc-channels';
import type { ServerConfig, UserConfig, SubscriptionConfig } from '../../../../shared/types';
import { registerSubscriptionHandlers } from '../subscription-handlers';

const node = (id: string, name: string, over: Partial<ServerConfig> = {}) =>
  ({
    id,
    name,
    protocol: 'trojan',
    address: `${id}.com`,
    port: 443,
    password: 'p',
    subscriptionId: 'sub',
    ...over,
  }) as ServerConfig;

async function update(filter: object, old: ServerConfig[], result: object) {
  const config = {
    subscriptions: [{ id: 'sub', name: 'S', url: 'https://a.com/s', etag: 'old', ...filter }],
    servers: old,
    selectedServerId: null,
  };
  const saveConfig = jest.fn();
  const updateConfig = async (change: (current: typeof config) => typeof config | null) => {
    const next = change(config);
    if (next) saveConfig(next);
    return next;
  };
  registerSubscriptionHandlers(
    { fetchSubscription: jest.fn(async () => result) } as never,
    { loadConfig: async () => config, updateConfig } as never
  );
  const res = await registered.get(IPC_CHANNELS.SUBSCRIPTION_UPDATE_SERVERS)!(
    {},
    { subscriptionId: 'sub' }
  );
  return { res, saveConfig, names: config.servers.map((s) => s.name) };
}

describe('SUBSCRIPTION_UPDATE_SERVERS 节点过滤', () => {
  it('只写入过滤后的节点，已有的无关节点被清掉', async () => {
    const { res, names } = await update(
      { exclude: '剩余' },
      [node('a', '香港'), node('x', '剩余流量')],
      { servers: [node('a', '香港'), node('x', '剩余流量'), node('b', '日本')] }
    );
    expect(res).toMatchObject({ success: true, addedServers: 1, deletedServers: 1 });
    expect(names).toEqual(['香港', '日本']);
  });

  it('全部被过滤时报错并保留原有节点', async () => {
    const { res, names, saveConfig } = await update({ include: '不存在' }, [node('a', '香港')], {
      servers: [node('a', '香港')],
    });
    expect(res).toMatchObject({ success: false, error: expect.stringMatching(/.+/) });
    expect(names).toEqual(['香港']);
    expect(saveConfig).not.toHaveBeenCalled();
  });

  it('provider 部分失败时，保留下来的旧节点也按条件过滤', async () => {
    const { res, names } = await update(
      { exclude: '剩余' },
      [node('a', '香港'), node('p', '美国'), node('x', '剩余流量')],
      { servers: [node('a', '香港')], partial: true, failedProviders: [] }
    );
    expect(names).toEqual(['香港', '美国']);
    expect(res).toMatchObject({ deletedServers: 1 });
  });
});

const original: SubscriptionConfig = {
  id: 'sub',
  name: 'S',
  url: 'https://s.example.com',
  autoUpdate: false,
  createdAt: '2026-01-01',
  lastUpdated: '2026-01-02',
  etag: 'old',
  lastModified: 'old',
  userInfo: { total: 100 },
};

function setup(overrides: Partial<UserConfig> = {}) {
  const config = {
    subscriptions: [structuredClone(original)],
    servers: [node('a', 'HK')],
    selectedServerId: 'a',
    ...overrides,
  } as UserConfig;
  const fetchSubscription = jest.fn();
  const previewSubscription = jest.fn();
  const restart = jest.fn();
  const commit = jest.fn((next: UserConfig) => Object.assign(config, next));
  registerSubscriptionHandlers(
    { fetchSubscription, previewSubscription } as never,
    {
      loadConfig: async () => structuredClone(config),
      updateConfig: async (change: (current: UserConfig) => UserConfig | null) => {
        const next = change(structuredClone(config));
        if (next) commit(next);
        return next;
      },
    } as never,
    restart
  );
  const save = (changes: Partial<SubscriptionConfig>, id: string | null = 'sub') =>
    registered.get(IPC_CHANNELS.SUBSCRIPTION_SAVE)!(
      {},
      {
        id: id ?? undefined,
        subscription: { ...original, ...changes },
      }
    );
  const refresh = () =>
    registered.get(IPC_CHANNELS.SUBSCRIPTION_UPDATE_SERVERS)!({}, { subscriptionId: 'sub' });
  return { config, fetchSubscription, previewSubscription, restart, commit, save, refresh };
}

describe('对话框订阅预览与保存', () => {
  it.each([
    ['proxy', false, undefined, true, 'global'],
    ['direct', true, 'custom', false, 'custom'],
    ['follow', true, '  ', true, 'global'],
  ] as const)(
    '预览和保存遵守 %s 策略及 UA 优先级',
    async (policy, viaProxy, userAgent, via, ua) => {
      const { config, fetchSubscription, previewSubscription, commit, save } = setup({
        subscriptionProxyPolicy: policy,
        subscriptionUserAgent: 'global',
        subscriptions: [],
        servers: [],
      });
      await registered.get(IPC_CHANNELS.SUBSCRIPTION_PREVIEW)!(
        {},
        {
          url: original.url,
          viaProxy,
          userAgent,
          include: 'JP',
        }
      );
      expect(previewSubscription).toHaveBeenCalledWith(original.url, {
        viaProxy: via,
        userAgent: ua,
        include: 'JP',
        exclude: undefined,
      });
      expect(commit).not.toHaveBeenCalled();
      fetchSubscription.mockImplementation(async (_url, id) => ({
        servers: [node('a', 'HK', { subscriptionId: id }), node('b', 'JP', { subscriptionId: id })],
        etag: 'new',
      }));
      expect(
        await save({ updateViaProxy: viaProxy, userAgent, include: 'JP' }, null)
      ).toMatchObject({ ok: true });
      const sub = config.subscriptions![0];
      expect(sub.id).not.toBe(original.id);
      expect(sub.etag).toBe('new');
      expect(sub.userInfo).toBeUndefined();
      expect(fetchSubscription).toHaveBeenCalledTimes(1);
      expect(fetchSubscription).toHaveBeenCalledWith(original.url, sub.id, via, ua);
      expect(config.servers).toEqual([node('b', 'JP', { subscriptionId: sub.id })]);
      expect(commit).toHaveBeenCalledTimes(1);
    }
  );

  it('新增时拉取失败不留下空订阅或触发重启', async () => {
    const { fetchSubscription, commit, restart, save } = setup();
    fetchSubscription.mockRejectedValue(new Error('HTTP Error: 403 token=secret'));
    expect(await save({}, null)).toEqual({ ok: false, errorKind: 'http', httpStatus: 403 });
    expect(commit).not.toHaveBeenCalled();
    expect(restart).not.toHaveBeenCalled();
  });

  it('编辑后过滤为空或拉取失败，保留原条件、节点和缓存验证器', async () => {
    const { config, fetchSubscription, commit, restart, save } = setup();
    fetchSubscription
      .mockResolvedValueOnce({ servers: [node('a', 'HK')] })
      .mockRejectedValueOnce(new Error('net::ERR_NAME_NOT_RESOLVED'));
    expect(await save({ include: 'JP' })).toEqual({ ok: false, errorKind: 'filtered' });
    expect(await save({ url: 'https://bad.example.com' })).toEqual({ ok: false, errorKind: 'dns' });
    expect(config.subscriptions).toEqual([original]);
    expect(config.servers).toEqual([node('a', 'HK')]);
    expect(commit).not.toHaveBeenCalled();
    expect(restart).not.toHaveBeenCalled();
  });

  it('改过滤条件时全量拉取并重选出口，保留并发的其他设置', async () => {
    const { config, fetchSubscription, commit, restart, save } = setup();
    fetchSubscription.mockImplementation(async () => {
      config.mixedPort = 9012;
      return { servers: [node('a', 'HK'), node('b', 'JP')] };
    });
    expect(await save({ include: 'JP' })).toMatchObject({ ok: true });
    expect(fetchSubscription).toHaveBeenCalledWith(original.url, 'sub', false, undefined);
    expect(config.mixedPort).toBe(9012);
    expect(config.selectedServerId).toBe('b');
    expect(config.subscriptions![0]).toMatchObject({ include: 'JP', userInfo: original.userInfo });
    expect(config.subscriptions![0].etag).toBeUndefined();
    expect(commit).toHaveBeenCalledTimes(1);
    expect(restart).toHaveBeenCalledTimes(1);
  });

  it('仅更改 UA 重新拉取，节点内容未变不重启；改名不请求并保留元数据', async () => {
    const { config, fetchSubscription, restart, save } = setup();
    fetchSubscription.mockResolvedValue({ servers: [node('a', 'HK')], etag: 'ua2' });
    await save({ userAgent: 'ua2' });
    const updated = structuredClone(config.subscriptions![0]);
    await save({ name: 'renamed', userAgent: 'ua2' });
    expect(fetchSubscription).toHaveBeenCalledTimes(1);
    expect(fetchSubscription).toHaveBeenCalledWith(original.url, 'sub', false, 'ua2');
    expect(config.subscriptions).toEqual([{ ...updated, name: 'renamed', etag: 'ua2' }]);
    expect(restart).not.toHaveBeenCalled();
  });

  it('更换地址后不继承旧流量和旧 provider 节点', async () => {
    const { config, fetchSubscription, save } = setup();
    fetchSubscription.mockResolvedValue({
      servers: [node('b', 'JP')],
      partial: true,
      failedProviders: [],
    });
    await save({ url: 'https://new.example.com' });
    expect(config.servers.map((s) => s.name)).toEqual(['JP']);
    expect(config.subscriptions![0].userInfo).toBeUndefined();
  });

  it('保存期间订阅被删除，不复活订阅或节点', async () => {
    const { config, fetchSubscription, commit, save } = setup();
    fetchSubscription.mockImplementation(async () => {
      config.subscriptions = [];
      config.servers = [];
      return { servers: [node('b', 'JP')] };
    });
    expect(await save({ include: 'JP' })).toEqual({ ok: false, errorKind: 'stale' });
    expect(commit).not.toHaveBeenCalled();
  });

  it('手动刷新过期 304 不覆盖新设置和验证器', async () => {
    const { config, fetchSubscription, commit, refresh } = setup();
    fetchSubscription.mockImplementation(async () => {
      config.subscriptions![0].include = 'HK';
      return { notModified: true, servers: [], etag: 'stale' };
    });
    expect(await refresh()).toMatchObject({ success: false });
    expect(config.subscriptions![0].etag).toBe('old');
    expect(commit).not.toHaveBeenCalled();
  });
});
