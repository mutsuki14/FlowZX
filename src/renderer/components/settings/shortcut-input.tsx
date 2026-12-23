import { useState } from 'react';
import { toast } from 'sonner';
import { useTranslation } from 'react-i18next';
import { api } from '@/ipc';
import { acceleratorFromKey, formatAccelerator } from '../../../shared/accelerator';

const isMac = window.electron?.platform === 'darwin';

/** 点击后按下组合键录入；冲突时提示并保留原设置。 */
export function ShortcutInput({
  value,
  onSave,
}: {
  value: string;
  onSave: (value: string) => Promise<void>;
}) {
  const { t } = useTranslation();
  const [recording, setRecording] = useState(false);

  const save = async (next: string) => {
    setRecording(false);
    const ok = await api.shortcut.setToggle(next).catch(() => false);
    if (ok) await onSave(next);
    else toast.error(t('settings.general.shortcutConflict'));
  };

  return (
    <div className="flex items-center gap-2">
      <button
        type="button"
        className="btn ghost sm"
        aria-label={t('settings.general.toggleShortcut')}
        onClick={() => setRecording(true)}
        onBlur={() => setRecording(false)}
        onKeyDown={(e) => {
          if (!recording || e.key === 'Tab') return;
          e.preventDefault();
          e.stopPropagation();
          if (e.key === 'Escape') return setRecording(false);
          const next = acceleratorFromKey(e.nativeEvent, isMac);
          if (next) void save(next);
        }}
      >
        {recording
          ? t('settings.general.shortcutRecording')
          : value
            ? formatAccelerator(value, isMac)
            : t('settings.general.shortcutUnset')}
      </button>
      {value && !recording && (
        <button type="button" className="btn ghost sm" onClick={() => void save('')}>
          {t('settings.general.shortcutClear')}
        </button>
      )}
    </div>
  );
}
