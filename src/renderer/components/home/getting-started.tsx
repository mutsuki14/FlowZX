import { useEffect, useState } from 'react';
import { Check, X } from 'lucide-react';
import { useTranslation } from 'react-i18next';
import { useAppStore } from '@/store/app-store';
import { cn } from '@/lib/utils';
import { isServerComplete } from '../../../shared/server-completeness';

const KEY = 'flowz_getting_started';

/** 首次使用引导：只对没有节点的新用户出现，首次连接成功或手动关闭后不再显示。 */
export function GettingStarted() {
  const { t } = useTranslation();
  const config = useAppStore((s) => s.config);
  const running = useAppStore((s) => s.connectionStatus?.proxyCore?.running ?? false);
  const setServerPageAction = useAppStore((s) => s.setServerPageAction);
  const setCurrentView = useAppStore((s) => s.setCurrentView);
  const [state, setState] = useState(() => localStorage.getItem(KEY));
  const count = config?.servers?.length ?? 0;

  const finish = () => {
    localStorage.setItem(KEY, 'done');
    setState('done');
  };
  useEffect(() => {
    if (!config || state === 'done') return;
    const next = running || (!state && count > 0) ? 'done' : 'active';
    if (next !== state) {
      localStorage.setItem(KEY, next);
      setState(next);
    }
  }, [config, state, running, count]);

  if (state !== 'active' || !config) return null;

  const selected = config.servers?.find((s) => s.id === config.selectedServerId);
  const hasNode = count > 0;
  const hasSelection = isServerComplete(selected);
  const steps = [
    { id: 'add', done: hasNode },
    { id: 'select', done: hasSelection },
    { id: 'takeover', done: false },
    { id: 'connect', done: false },
  ];
  const current = steps.findIndex((s) => !s.done);

  return (
    <section className="card flex flex-col gap-3 p-4" aria-label={t('gettingStarted.title')}>
      <div className="flex items-start justify-between gap-3">
        <div>
          <b className="text-sm">{t('gettingStarted.title')}</b>
          <p className="text-xs text-muted-foreground">{t('gettingStarted.desc')}</p>
        </div>
        <button
          type="button"
          className="btn ghost sm icon"
          title={t('gettingStarted.dismiss')}
          aria-label={t('gettingStarted.dismiss')}
          onClick={finish}
        >
          <X />
        </button>
      </div>
      <ol className="grid gap-2.5 sm:grid-cols-2 lg:grid-cols-4">
        {steps.map((s, i) => (
          <li key={s.id} className={cn('flex gap-2.5 text-xs', i > current && 'opacity-60')}>
            <span
              className={cn(
                'flex h-5 w-5 shrink-0 items-center justify-center rounded-full border text-[11px] font-semibold',
                s.done && 'border-transparent bg-[hsl(var(--ok))] text-white',
                i === current && 'border-[hsl(var(--flow))] text-[hsl(var(--flow-hi))]'
              )}
            >
              {s.done ? <Check className="h-3 w-3" /> : i + 1}
            </span>
            <div className="min-w-0">
              <div className="font-medium">{t(`gettingStarted.${s.id}`)}</div>
              <div className="text-muted-foreground">{t(`gettingStarted.${s.id}Desc`)}</div>
            </div>
          </li>
        ))}
      </ol>
      {!hasNode && (
        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            className="btn flow sm"
            onClick={() => {
              setServerPageAction('add-sub');
              setCurrentView('server');
            }}
          >
            {t('home.addSubscription')}
          </button>
          <button
            type="button"
            className="btn ghost sm"
            onClick={() => {
              setServerPageAction('import');
              setCurrentView('server');
            }}
          >
            {t('servers.importFromLocal')}
          </button>
        </div>
      )}
    </section>
  );
}
