/**
 * 外部内容（一键导入链接 / 二维码 / 拖入的文本）的识别。纯函数，只判断「是什么」，
 * 是否导入一律由用户在对话框里确认。
 */
import { safeHttpUrl } from './url';

export type ImportDraft =
  | { kind: 'subscription'; name: string; url: string }
  | { kind: 'text'; text: string };

/** 自有 scheme：安装后始终由本应用处理。 */
export const OWN_IMPORT_SCHEME = 'flowzx';
/** 与其他客户端共用的 scheme：只有用户在设置里开启后才接管。 */
export const SHARED_IMPORT_SCHEMES = ['clash', 'clashmeta', 'mihomo', 'sing-box'] as const;

const IMPORT_SCHEMES = new Set<string>([OWN_IMPORT_SCHEME, ...SHARED_IMPORT_SCHEMES]);
const MAX_LINK_LENGTH = 16 * 1024;

const schemeOf = (text: string) => /^([a-z][a-z0-9+.-]*):/i.exec(text)?.[1].toLowerCase() ?? '';

/** 从命令行参数中取出一键导入链接（Windows / Linux 经 argv 传入）。 */
export function findImportLink(argv: readonly string[]): string | null {
  return (
    argv
      .find((a) => a.length <= MAX_LINK_LENGTH && IMPORT_SCHEMES.has(schemeOf(a.trim())))
      ?.trim() ?? null
  );
}

function subscription(rawUrl: string | null, name: string | null | undefined): ImportDraft | null {
  const url = rawUrl && safeHttpUrl(rawUrl.trim());
  if (!url) return null;
  return { kind: 'subscription', name: name?.trim() || new URL(url).hostname, url };
}

function decode(text: string): string {
  try {
    return decodeURIComponent(text);
  } catch {
    return text;
  }
}

export function parseImportText(raw: string): ImportDraft | null {
  const text = raw.trim();
  if (!text) return null;
  const scheme = schemeOf(text);

  if (IMPORT_SCHEMES.has(scheme)) {
    const [body, hash = ''] = text.split('#', 2);
    const params = new URLSearchParams(body.split('?').slice(1).join('?'));
    return subscription(params.get('url'), params.get('name') || decode(hash));
  }
  if (scheme === 'sub') {
    const [body, hash = ''] = text.slice('sub://'.length).split('#', 2);
    try {
      const b64 = body.split('?')[0].replace(/-/g, '+').replace(/_/g, '/');
      return subscription(atob(b64), decode(hash));
    } catch {
      return null;
    }
  }
  // 单独一行网址：带路径或参数的是订阅；http(s)://user:pass@host:port 这类是 HTTP 代理节点
  if ((scheme === 'http' || scheme === 'https') && !/\s/.test(text)) {
    const url = safeHttpUrl(text);
    if (url) {
      const u = new URL(url);
      if (u.pathname !== '/' || u.search) return subscription(url, decode(u.hash.slice(1)));
    }
  }
  return { kind: 'text', text };
}

/** 订阅的一键导入链接，用于生成二维码（安卓端同格式）。 */
export function subscriptionShareLink(name: string, url: string): string {
  return `${OWN_IMPORT_SCHEME}://install-config?url=${encodeURIComponent(url)}&name=${encodeURIComponent(name)}`;
}
