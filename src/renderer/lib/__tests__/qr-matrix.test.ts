import jsQR from 'jsqr';
import { qrMatrix } from '../qr-matrix';
import { parseImportText, subscriptionShareLink } from '../../../shared/import-link';

/** 点阵 → 每格 4 像素的 RGBA 图片，再用应用自己的识别库读回。 */
function decode(matrix: boolean[][]): string | undefined {
  const scale = 4;
  const size = (matrix.length + 8) * scale;
  const data = new Uint8ClampedArray(size * size * 4).fill(255);
  for (let y = 0; y < size; y++)
    for (let x = 0; x < size; x++)
      if (matrix[Math.floor(y / scale) - 4]?.[Math.floor(x / scale) - 4])
        data.fill(0, (y * size + x) * 4, (y * size + x) * 4 + 3);
  return jsQR(data, size, size)?.data;
}

describe('qrMatrix', () => {
  it('订阅二维码能被识别并还原名称与地址', async () => {
    const url = 'https://a.test.com/sub?token=1+2&x=%2B';
    const text = decode((await qrMatrix(subscriptionShareLink('我的 机场+1', url)))!);
    expect(parseImportText(text!)).toEqual({ kind: 'subscription', name: '我的 机场+1', url });
  });

  it('含中文与 emoji 的内容不乱码', async () => {
    const text = 'trojan://pw@h.test.com:443#🇭🇰香港';
    expect(decode((await qrMatrix(text))!)).toBe(text);
  });

  it('长链接降低纠错等级，超出容量返回 null', async () => {
    expect(await qrMatrix('a'.repeat(2900))).not.toBeNull();
    expect(await qrMatrix('a'.repeat(3000))).toBeNull();
  });
});
