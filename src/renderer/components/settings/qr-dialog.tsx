import { useEffect, useState } from 'react';
import { AlertTriangle } from 'lucide-react';
import { useTranslation } from 'react-i18next';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { qrMatrix } from '@/lib/qr-matrix';

const QUIET_ZONE = 4;

export interface QrContent {
  title: string;
  text: string;
}

/** 供另一台设备扫码导入的二维码。content 为 null 时关闭。 */
export function QrDialog({ content, onClose }: { content: QrContent | null; onClose: () => void }) {
  const { t } = useTranslation();
  // undefined = 生成中；null = 内容过长
  const [matrix, setMatrix] = useState<boolean[][] | null | undefined>();
  const text = content?.text;

  useEffect(() => {
    setMatrix(undefined);
    if (!text) return;
    let cancelled = false;
    void qrMatrix(text)
      .catch(() => null)
      .then((m) => {
        if (!cancelled) setMatrix(m);
      });
    return () => {
      cancelled = true;
    };
  }, [text]);

  const size = matrix ? matrix.length + QUIET_ZONE * 2 : 0;
  return (
    <Dialog open={!!content} onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="sm:max-w-[425px]">
        <DialogHeader>
          <DialogTitle className="truncate pe-6">{content?.title}</DialogTitle>
          <DialogDescription>{t('qr.hint')}</DialogDescription>
        </DialogHeader>
        {matrix && (
          // 固定白底黑码：深色主题下反色的二维码很多扫码器认不出
          <svg
            viewBox={`0 0 ${size} ${size}`}
            shapeRendering="crispEdges"
            role="img"
            aria-label={t('servers.showQr')}
            className="mx-auto aspect-square w-full max-w-[min(100%,60vh)] rounded-md bg-white fill-black"
          >
            <path
              d={matrix
                .flatMap((row, y) =>
                  row.map((dark, x) => (dark ? `M${x + QUIET_ZONE} ${y + QUIET_ZONE}h1v1h-1z` : ''))
                )
                .join('')}
            />
          </svg>
        )}
        {matrix === null && <p className="text-sm text-destructive">{t('qr.tooLong')}</p>}
        <p className="flex items-start gap-1.5 text-[0.8rem] text-warning">
          <AlertTriangle className="mt-0.5 h-3.5 w-3.5 flex-shrink-0" />
          <span>{t('qr.warning')}</span>
        </p>
      </DialogContent>
    </Dialog>
  );
}
