import { useState, useEffect, useRef } from 'react';
import { toast } from 'sonner';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Switch } from '@/components/ui/switch';
import {
  Loader2,
  Link as LinkIcon,
  Edit,
  Activity,
  AlertTriangle,
  ChevronDown,
  ListFilter,
} from 'lucide-react';
import type { SubscriptionConfig, SubscriptionPreferredCore } from '@/bridge/types';
import {
  SUBSCRIPTION_ERROR_I18N_KEY,
  type SubscriptionDraft,
  type SubscriptionPreviewResult,
  type SubscriptionSaveResult,
} from '@shared/subscription-preview';
import { useTranslation } from 'react-i18next';
import { formatBytes } from '@/lib/format';
import { getVersionInfo, previewSubscription } from '@/bridge/api-wrapper';
import { InfoTooltip } from './shared/info-tooltip';

interface SubscriptionDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  subscription?: SubscriptionConfig;
  /** 新增时的预填内容（一键导入链接 / 二维码）。 */
  draft?: { name: string; url: string };
  onSave: (subscription: SubscriptionDraft) => Promise<SubscriptionSaveResult>;
  subscriptionUserAgent?: string;
  // 全局订阅代理策略：'follow' 时本 per-sub 开关可设；'proxy'/'direct' 时被全局覆盖、置灰。
  subscriptionProxyPolicy?: 'follow' | 'proxy' | 'direct';
}

export function SubscriptionDialog({
  open,
  onOpenChange,
  subscription,
  draft,
  onSave,
  subscriptionProxyPolicy = 'follow',
  subscriptionUserAgent,
}: SubscriptionDialogProps) {
  const { t } = useTranslation();
  const [name, setName] = useState('');
  const [url, setUrl] = useState('');
  const [autoUpdate, setAutoUpdate] = useState(false); // 新增订阅默认【关闭】自动更新：避免订阅刷新带来节点变动触发重启断流，由用户按需手动开启（开启时下方提示重启代价）
  const [userAgent, setUserAgent] = useState('');
  const [updateViaProxy, setUpdateViaProxy] = useState(false); // per-sub 经代理更新（默认关）
  const [preferredCore, setPreferredCore] = useState<SubscriptionPreferredCore>('sing-box');
  const [include, setInclude] = useState('');
  const [exclude, setExclude] = useState('');
  const [appVersion, setAppVersion] = useState('');
  const [isSaving, setIsSaving] = useState(false);
  const [preview, setPreview] = useState<SubscriptionPreviewResult>();
  const [previewing, setPreviewing] = useState(false);
  const previewId = useRef(0);

  // 切换对话框或修改请求条件后，即使旧请求晚到也不能显示其结果。
  useEffect(() => {
    previewId.current++;
    setPreview(undefined);
    setPreviewing(false);
  }, [
    open,
    subscription,
    draft,
    url,
    userAgent,
    include,
    exclude,
    updateViaProxy,
    subscriptionProxyPolicy,
    subscriptionUserAgent,
  ]);

  const handlePreview = async () => {
    const id = ++previewId.current;
    setPreviewing(true);
    setPreview(undefined);
    const result = await previewSubscription(url.trim(), {
      viaProxy: updateViaProxy,
      userAgent: userAgent.trim() || undefined,
      include: include.trim(),
      exclude: exclude.trim(),
    });
    if (previewId.current !== id) return;
    setPreview(result);
    setPreviewing(false);
  };
  const previewError = preview?.errorKind && SUBSCRIPTION_ERROR_I18N_KEY[preview.errorKind];
  // 字段级校验错误内联展示（§6：可归位到字段的错误不走 toast 通知流，就地红框+红字）。
  const [nameError, setNameError] = useState('');
  const [urlError, setUrlError] = useState('');

  // 取 app 版本以拼出默认 UA placeholder（FlowZ/<版本>），与主进程 defaultSubscriptionUserAgent() 保持一致。
  useEffect(() => {
    if (!open || appVersion) return;
    getVersionInfo()
      .then((res) => {
        if (res.success && res.data?.appVersion) setAppVersion(res.data.appVersion);
      })
      .catch(() => {
        /* 取版本失败：placeholder 退化为 FlowZ/<版本>，不影响保存 */
      });
  }, [open, appVersion]);

  const defaultUserAgent =
    subscriptionUserAgent?.trim() || (appVersion ? `FlowZ/${appVersion}` : 'FlowZ/<version>');

  useEffect(() => {
    if (open) {
      setNameError('');
      setUrlError('');
      if (subscription) {
        setName(subscription.name);
        setUrl(subscription.url);
        setAutoUpdate(subscription.autoUpdate);
        setUserAgent(subscription.userAgent ?? '');
        setUpdateViaProxy(subscription.updateViaProxy ?? false);
        setPreferredCore(subscription.preferredCore ?? 'sing-box');
        setInclude(subscription.include ?? '');
        setExclude(subscription.exclude ?? '');
      } else {
        setName(draft?.name ?? '');
        setUrl(draft?.url ?? '');
        setAutoUpdate(false);
        setUserAgent('');
        setUpdateViaProxy(false);
        setPreferredCore('sing-box');
        setInclude('');
        setExclude('');
      }
    }
  }, [open, subscription, draft]);

  const handleSave = async () => {
    let hasError = false;
    if (!name.trim()) {
      setNameError(t('sub.requireName'));
      hasError = true;
    }
    if (!url.trim()) {
      setUrlError(t('sub.requireUrl'));
      hasError = true;
    }
    if (hasError) return;

    try {
      setIsSaving(true);
      setPreview(undefined);
      const trimmedUa = userAgent.trim();
      const result = await onSave({
        name: name.trim(),
        url: url.trim(),
        autoUpdate,
        // 非空才写入 userAgent；空则不带该字段（落回全局/默认 UA）。
        ...(trimmedUa ? { userAgent: trimmedUa } : {}),
        // 仅 true 才写入（默认关 = 不带字段，落回直连）。
        ...(updateViaProxy ? { updateViaProxy: true } : {}),
        // 仅 'xray' 才写入（默认 'sing-box' = 不带字段，兼容存量）。
        ...(preferredCore === 'xray' ? { preferredCore: 'xray' } : {}),
        ...(include.trim() ? { include: include.trim() } : {}),
        ...(exclude.trim() ? { exclude: exclude.trim() } : {}),
      });
      if (result.ok) {
        onOpenChange(false);
      } else if (result.errorKind) {
        const { title, detail } = SUBSCRIPTION_ERROR_I18N_KEY[result.errorKind];
        toast.error(t(title), { description: t(detail, { status: result.httpStatus }) });
      }
    } catch {
      // onSave 内部已 toast；异常同样不关窗，保留用户输入
    } finally {
      setIsSaving(false);
    }
  };

  const isEditing = !!subscription;

  const formatDate = (timestamp?: number) => {
    if (!timestamp) return t('sub.unknown', 'Unknown');
    const date = new Date(timestamp * 1000);
    return date.toLocaleDateString(undefined, {
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
    });
  };

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        if (!isSaving) onOpenChange(next);
      }}
    >
      <DialogContent className="max-h-[90vh] overflow-y-auto sm:max-w-[425px]">
        <DialogHeader>
          <DialogTitle className="flex items-center gap-2">
            {isEditing ? <Edit className="h-5 w-5" /> : <LinkIcon className="h-5 w-5" />}
            {isEditing ? t('sub.editTitle') : t('sub.addTitle')}
          </DialogTitle>
          <DialogDescription>{isEditing ? t('sub.editDesc') : t('sub.addDesc')}</DialogDescription>
        </DialogHeader>
        <fieldset disabled={isSaving} className="grid min-w-0 gap-4 py-4">
          <div className="space-y-2">
            <Label htmlFor="sub-name">{t('sub.nameLabel')}</Label>
            <Input
              id="sub-name"
              placeholder={t('sub.namePlaceholder')}
              value={name}
              onChange={(e) => {
                setName(e.target.value);
                if (nameError) setNameError('');
              }}
              aria-invalid={!!nameError}
              className={nameError ? 'border-destructive focus-visible:ring-destructive' : ''}
            />
            {nameError && <p className="text-sm text-destructive">{nameError}</p>}
          </div>
          <div className="space-y-2">
            <Label htmlFor="sub-url">{t('sub.urlLabel')}</Label>
            <Input
              id="sub-url"
              placeholder="https://example.com/api/v1/client/subscribe?token=xxx"
              value={url}
              onChange={(e) => {
                setUrl(e.target.value);
                if (urlError) setUrlError('');
              }}
              aria-invalid={!!urlError}
              className={urlError ? 'border-destructive focus-visible:ring-destructive' : ''}
            />
            {urlError && <p className="text-sm text-destructive">{urlError}</p>}
          </div>

          <div className="space-y-2">
            <div className="flex items-center gap-1.5">
              <Label>{t('sub.preferredCore', '优先内核')}</Label>
              <InfoTooltip
                content={t(
                  'sub.preferredCoreDescFull',
                  '选择该订阅导入节点时优先使用的内核：sing-box（默认，仅必须特性走 Xray）或 Xray（兼容节点自动启用 Xray，不兼容协议如 Hysteria2/TUIC/WireGuard 自动回落 sing-box）。'
                )}
              />
            </div>
            <div
              className="grid grid-cols-2 gap-2"
              role="radiogroup"
              aria-label={t('sub.preferredCore', '优先内核')}
            >
              <Button
                type="button"
                variant={preferredCore === 'sing-box' ? 'default' : 'outline'}
                size="sm"
                role="radio"
                aria-checked={preferredCore === 'sing-box'}
                onClick={() => setPreferredCore('sing-box')}
              >
                {t('sub.preferredCoreSingbox', 'sing-box（默认）')}
              </Button>
              <Button
                type="button"
                variant={preferredCore === 'xray' ? 'default' : 'outline'}
                size="sm"
                role="radio"
                aria-checked={preferredCore === 'xray'}
                onClick={() => setPreferredCore('xray')}
              >
                {t('sub.preferredCoreXray', 'Xray')}
              </Button>
            </div>
            <div className="text-[0.8rem] text-muted-foreground">
              {t('sub.preferredCoreDesc', '不兼容 Xray 的协议将自动回落到 sing-box。')}
            </div>
          </div>

          <div className="space-y-2">
            <div className="flex items-center gap-1.5">
              <Label htmlFor="sub-user-agent">{t('sub.userAgent')}</Label>
              <InfoTooltip content={t('sub.userAgentDescFull')} />
            </div>
            <Input
              id="sub-user-agent"
              placeholder={t('sub.userAgentPlaceholder', { ua: defaultUserAgent })}
              value={userAgent}
              onChange={(e) => setUserAgent(e.target.value)}
            />
            <div className="text-[0.8rem] text-muted-foreground">{t('sub.userAgentDesc')}</div>
          </div>

          <div className="space-y-2">
            <Label htmlFor="sub-exclude">{t('sub.exclude')}</Label>
            <Input
              id="sub-exclude"
              placeholder={t('sub.excludePlaceholder')}
              value={exclude}
              onChange={(e) => setExclude(e.target.value)}
            />
            <Label htmlFor="sub-include" className="block pt-2">
              {t('sub.include')}
            </Label>
            <Input
              id="sub-include"
              placeholder={t('sub.includePlaceholder')}
              value={include}
              onChange={(e) => setInclude(e.target.value)}
            />
            <div className="text-[0.8rem] text-muted-foreground">{t('sub.filterDesc')}</div>
            <div className="flex flex-wrap items-center gap-2 pt-1">
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={handlePreview}
                disabled={previewing || !url.trim()}
                aria-busy={previewing}
              >
                {previewing ? (
                  <Loader2 className="me-2 h-4 w-4 animate-spin" />
                ) : (
                  <ListFilter className="me-2 h-4 w-4" />
                )}
                {t('sub.preview.action')}
              </Button>
              <span role="status" className="text-sm text-muted-foreground">
                {preview?.totalCount !== undefined &&
                  t('sub.preview.summary', {
                    kept: preview.nodeCount,
                    total: preview.totalCount,
                  })}
              </span>
            </div>
            {preview?.partial && <p className="text-sm text-warning">{t('sub.preview.partial')}</p>}
            {previewError && (
              <p role="alert" className="text-sm text-destructive">
                {t(previewError.detail, { status: preview?.httpStatus })}
              </p>
            )}
          </div>

          {isEditing && subscription?.userInfo && (
            <div className="bg-muted/50 rounded-lg p-3 text-sm flex flex-col gap-1.5 border">
              <div className="flex items-center text-muted-foreground gap-1.5 mb-1">
                <Activity className="h-4 w-4" />
                <span className="font-medium text-foreground">{t('sub.planInfo')}</span>
              </div>
              <div className="flex justify-between">
                <span>{t('sub.usedTraffic')}</span>
                <span className="font-medium">
                  {formatBytes(
                    (subscription.userInfo.upload || 0) + (subscription.userInfo.download || 0)
                  )}
                </span>
              </div>
              <div className="flex justify-between">
                <span>{t('sub.totalTraffic')}</span>
                <span className="font-medium">
                  {subscription.userInfo.total === undefined
                    ? t('sub.unknown', 'Unknown')
                    : formatBytes(subscription.userInfo.total)}
                </span>
              </div>
              <div className="flex justify-between">
                <span>{t('sub.expireTime')}</span>
                <span className="font-medium">{formatDate(subscription.userInfo.expire)}</span>
              </div>
            </div>
          )}

          {/* 高级设置（默认折叠，用户反馈）：自动更新 + 经代理更新。 */}
          <details className="group rounded-lg border shadow-sm">
            <summary className="flex cursor-pointer select-none items-center justify-between px-3 py-2.5 text-sm font-medium [&::-webkit-details-marker]:hidden">
              <span>{t('sub.advancedSection', '高级')}</span>
              <ChevronDown className="h-4 w-4 text-muted-foreground transition-transform group-open:rotate-180" />
            </summary>
            <div className="flex flex-col gap-3 border-t p-3">
              <div className="flex items-center justify-between rounded-lg bg-muted/40 p-3">
                <div className="space-y-0.5">
                  <Label htmlFor="sub-auto-update">{t('sub.autoUpdate')}</Label>
                  <div className="text-[0.8rem] text-muted-foreground">
                    {t('sub.autoUpdateDesc')}
                  </div>
                </div>
                <Switch id="sub-auto-update" checked={autoUpdate} onCheckedChange={setAutoUpdate} />
              </div>
              {/* 开启自动更新即提示重启代价（订阅刷新带来节点变动会重启代理、短暂断流） */}
              {autoUpdate && (
                <p className="flex items-start gap-1.5 px-1 text-[0.8rem] text-warning">
                  <AlertTriangle className="mt-0.5 h-3.5 w-3.5 flex-shrink-0" />
                  <span>{t('sub.autoUpdateRestartHint')}</span>
                </p>
              )}

              {/* 经代理更新（per-sub）：仅全局策略为「跟随订阅设置」(follow) 时可设；'proxy'/'direct' 被全局覆盖、置灰 */}
              <div className="flex items-center justify-between rounded-lg bg-muted/40 p-3">
                <div className="space-y-0.5">
                  <div className="flex items-center gap-1.5">
                    <Label htmlFor="sub-via-proxy">{t('sub.updateViaProxy', '经代理更新')}</Label>
                    <InfoTooltip
                      content={t(
                        'sub.updateViaProxyDescFull',
                        '开启后该订阅经运行中的代理拉取（订阅地址被直连封锁时用）；代理未运行时本轮跳过、就绪后自动补更。仅当「更新与测速」的全局「订阅更新经代理」为「跟随订阅设置」时本开关生效。'
                      )}
                    />
                  </div>
                  <div className="text-[0.8rem] text-muted-foreground">
                    {subscriptionProxyPolicy === 'proxy'
                      ? t('sub.updateViaProxyOverrideProxy', '已由全局策略覆盖：全部订阅经代理')
                      : subscriptionProxyPolicy === 'direct'
                        ? t('sub.updateViaProxyOverrideDirect', '已由全局策略覆盖：全部订阅直连')
                        : t(
                            'sub.updateViaProxyDesc',
                            '该订阅经运行中的代理拉取（代理未运行则就绪后补更）'
                          )}
                  </div>
                </div>
                <Switch
                  id="sub-via-proxy"
                  checked={updateViaProxy}
                  onCheckedChange={setUpdateViaProxy}
                  disabled={subscriptionProxyPolicy !== 'follow'}
                />
              </div>
            </div>
          </details>
        </fieldset>
        <DialogFooter>
          <Button variant="outline" onClick={() => onOpenChange(false)} disabled={isSaving}>
            {t('sub.cancel')}
          </Button>
          <Button onClick={handleSave} disabled={isSaving || previewing}>
            {isSaving && <Loader2 className="me-2 h-4 w-4 animate-spin" />}
            {isEditing ? t('sub.saveChange') : t('sub.addAndUpdate')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
