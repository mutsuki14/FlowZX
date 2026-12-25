/** 二维码点阵（true = 深色）；内容超出二维码容量时返回 null。 */
export async function qrMatrix(text: string): Promise<boolean[][] | null> {
  const { default: qrcode } = await import('qrcode-generator');
  // 该库按「每字符一字节」编码，先转成 UTF-8 字节串
  const bytes = Array.from(new TextEncoder().encode(text), (b) => String.fromCharCode(b)).join('');
  for (const level of ['M', 'L'] as const) {
    try {
      const qr = qrcode(0, level);
      qr.addData(bytes, 'Byte');
      qr.make();
      const n = qr.getModuleCount();
      return Array.from({ length: n }, (_, y) =>
        Array.from({ length: n }, (_, x) => qr.isDark(y, x))
      );
    } catch {
      // 容量不足：降低纠错等级再试
    }
  }
  return null;
}
