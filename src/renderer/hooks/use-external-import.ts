import { useEffect } from 'react';
import { toast } from 'sonner';
import i18n from '../i18n';
import { api } from '../ipc/api-client';
import { ipcClient } from '../ipc/ipc-client';
import { IPC_CHANNELS } from '../../shared/ipc-channels';
import { parseImportText, type ImportDraft } from '../../shared/import-link';
import { readImportFile, type ImportFileError } from '../lib/read-import-file';
import { useAppStore } from '../store/app-store';

export function importFileErrorText(error: unknown): string {
  const kind = error as ImportFileError;
  if (kind === 'too_large') return i18n.t('localImport.errTooLarge');
  if (kind === 'no_qr') return i18n.t('localImport.errNoQr');
  return i18n.t('localImport.errRead');
}

/** 转到节点页并预填导入对话框。 */
export function openImport(draft: ImportDraft): void {
  const { setImportDraft, setCurrentView } = useAppStore.getState();
  setImportDraft(draft);
  setCurrentView('server');
}

/** 一键导入链接与拖入窗口的文件；全局挂一次。 */
export function useExternalImport(): void {
  const isPrivacyMode = useAppStore((s) => s.isPrivacyMode);
  useEffect(() => {
    if (isPrivacyMode) return; // 解锁后再取
    const take = async () => {
      const link = await api.localImport.takeLink().catch(() => null);
      if (!link) return;
      const draft = parseImportText(link);
      if (draft) openImport(draft);
      else toast.error(i18n.t('localImport.errLink'));
    };
    void take(); // 应用由链接启动时，事件早于挂载
    return ipcClient.on(IPC_CHANNELS.EVENT_IMPORT_LINK, () => void take());
  }, [isPrivacyMode]);

  useEffect(() => {
    const hasFiles = (e: DragEvent) => !!e.dataTransfer?.types.includes('Files');
    const over = (e: DragEvent) => {
      if (hasFiles(e)) e.preventDefault();
    };
    const drop = (e: DragEvent) => {
      if (!hasFiles(e)) return;
      e.preventDefault();
      const file = e.dataTransfer?.files[0];
      if (!file || useAppStore.getState().isPrivacyMode) return;
      readImportFile(file)
        .then(openImport)
        .catch((err) => toast.error(importFileErrorText(err)));
    };
    window.addEventListener('dragover', over);
    window.addEventListener('drop', drop);
    return () => {
      window.removeEventListener('dragover', over);
      window.removeEventListener('drop', drop);
    };
  }, []);

  // Ctrl/Cmd+F 聚焦当前页的搜索框
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (!(e.ctrlKey || e.metaKey) || e.altKey || e.shiftKey || e.code !== 'KeyF') return;
      const input = document.querySelector<HTMLInputElement>('input[data-page-search]');
      if (!input || document.querySelector('[role="dialog"],[role="alertdialog"]')) return;
      e.preventDefault();
      input.focus();
      input.select();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, []);
}
