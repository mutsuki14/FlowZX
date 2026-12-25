/** 手动更新订阅时的节点名称过滤：生效、不清空订阅、provider 部分失败时同样生效。 */
const registered = new Map<string, (event: unknown, args: unknown) => Promise<unknown>>();
jest.mock('../../ipc-handler', () => ({
  registerIpcHandler: (channel: string, handler: (e: unknown, a: unknown) => Promise<unknown>) => {
    registered.set(channel, handler);
  },
}));
jest.mock('electron', () => ({ dialog: {}, app: { getVersion: () => '1.0.0' } }));

import { IPC_CHANNELS } from '../../../../shared/ipc-channels';
import type { ServerConfig } from '../../../../shared/types';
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
  const saveConfig = jest.fn(async () => {});
  registerSubscriptionHandlers(
    { fetchSubscription: jest.fn(async () => result) } as never,
    { loadConfig: async () => config, saveConfig } as never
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
