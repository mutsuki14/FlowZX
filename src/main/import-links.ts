/**
 * 一键导入链接（flowzx:// 及可选接管的 clash:// 等）的系统注册与转交。
 * 链接只暂存并通知渲染端，由界面预填对话框，绝不自动导入。
 */
import { app } from 'electron';
import { OWN_IMPORT_SCHEME, SHARED_IMPORT_SCHEMES } from '../shared/import-link';

let pending: string | null = null;
let notify: (() => void) | null = null;

export function receiveImportLink(link: string): void {
  pending = link;
  notify?.();
}

export const takeImportLink = (): string | null => {
  const link = pending;
  pending = null;
  return link;
};

/** 主窗口与 IPC 就绪后设置；此前收到的链接由渲染端挂载时主动取走。 */
export function onImportLink(listener: () => void): void {
  notify = listener;
}

let ownRegistered = false;
let sharedHandled = false;

/** 幂等：只在状态变化时调用系统注册。关闭接管时仅撤销仍指向本应用的关联。 */
export function applyImportSchemes(handleShared: boolean): void {
  if (!app.isPackaged) return; // 开发态注册会指向裸 electron
  // Windows 便携版每次解压到临时目录，须注册外层 exe
  const exe = process.env.PORTABLE_EXECUTABLE_FILE || process.execPath;
  if (!ownRegistered) {
    ownRegistered = true;
    app.setAsDefaultProtocolClient(OWN_IMPORT_SCHEME, exe);
  }
  if (handleShared === sharedHandled) return;
  sharedHandled = handleShared;
  for (const scheme of SHARED_IMPORT_SCHEMES) {
    if (handleShared) app.setAsDefaultProtocolClient(scheme, exe);
    else if (app.isDefaultProtocolClient(scheme, exe))
      app.removeAsDefaultProtocolClient(scheme, exe);
  }
}
