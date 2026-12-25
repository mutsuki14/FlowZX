import { filterServers, sameFilter } from '../subscription-filter';
import type { ServerConfig } from '../types';

const node = (id: string, name: string, detour?: string) =>
  ({ id, name, protocol: 'trojan', address: 'a.com', port: 443, detour }) as ServerConfig;
const names = (servers: ServerConfig[]) => servers.map((s) => s.name);

describe('filterServers', () => {
  const all = [node('1', '香港 01'), node('2', '剩余流量：1 GB'), node('3', 'JP Tokyo')];

  it('未设置条件时原样返回', () => {
    expect(filterServers(all, {})).toBe(all);
    expect(filterServers(all, { include: ' , ', exclude: '，|' })).toBe(all);
  });

  it('排除、只保留、不区分大小写、中英文分隔符', () => {
    expect(names(filterServers(all, { exclude: '剩余，官网' }))).toEqual(['香港 01', 'JP Tokyo']);
    expect(names(filterServers(all, { include: 'jp|香港' }))).toEqual(['香港 01', 'JP Tokyo']);
    expect(names(filterServers(all, { include: '香港,JP', exclude: 'tokyo' }))).toEqual([
      '香港 01',
    ]);
  });

  it('保留节点依赖的前置节点不被过滤，成环也能结束', () => {
    const chain = [node('a', '出口', 'b'), node('b', '官网中转', 'c'), node('c', '官网入口', 'a')];
    expect(names(filterServers(chain, { exclude: '官网' }))).toEqual([
      '出口',
      '官网中转',
      '官网入口',
    ]);
    expect(names(filterServers(chain.slice(1), { exclude: '官网' }))).toEqual([]);
  });
});

it('sameFilter 忽略写法差异', () => {
  expect(sameFilter({ exclude: 'A, b' }, { exclude: 'a，B' })).toBe(true);
  expect(sameFilter({}, { include: '' })).toBe(true);
  expect(sameFilter({ include: 'a' }, { exclude: 'a' })).toBe(false);
});
