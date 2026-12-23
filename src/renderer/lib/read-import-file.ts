import { parseImportText, type ImportDraft } from '../../shared/import-link';

const MAX_TEXT_BYTES = 10 * 1024 * 1024;
export type ImportFileError = 'too_large' | 'no_qr' | 'read_failed';

/** 图片识别二维码，其余按文本读取。全程在本机完成。失败抛出 ImportFileError 字符串。 */
export async function readImportFile(file: File): Promise<ImportDraft> {
  if (file.type.startsWith('image/')) {
    const text = await decodeQr(file).catch(() => null);
    const draft = text && parseImportText(text);
    if (!draft) throw 'no_qr' satisfies ImportFileError;
    return draft;
  }
  if (file.size > MAX_TEXT_BYTES) throw 'too_large' satisfies ImportFileError;
  const draft = parseImportText(await file.text());
  if (!draft) throw 'read_failed' satisfies ImportFileError;
  return draft;
}

async function decodeQr(file: Blob): Promise<string | null> {
  const [{ default: jsQR }, bitmap] = await Promise.all([import('jsqr'), createImageBitmap(file)]);
  // 大图先缩小（识别快得多），认不出再用更高分辨率
  for (const max of [1000, 2400]) {
    const scale = Math.min(1, max / Math.max(bitmap.width, bitmap.height));
    const w = Math.max(1, Math.round(bitmap.width * scale));
    const h = Math.max(1, Math.round(bitmap.height * scale));
    const ctx = new OffscreenCanvas(w, h).getContext('2d')!;
    ctx.fillStyle = 'white';
    ctx.fillRect(0, 0, w, h);
    ctx.drawImage(bitmap, 0, 0, w, h);
    const hit = jsQR(ctx.getImageData(0, 0, w, h).data, w, h);
    if (hit?.data) return hit.data;
    if (scale === 1) break;
  }
  return null;
}
