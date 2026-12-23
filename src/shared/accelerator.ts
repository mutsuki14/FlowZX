/** 全局快捷键（Electron accelerator）的录入与校验。 */

const KEY = /^(?:[A-Z0-9]|F(?:[1-9]|1\d|2[0-4])|Space|Up|Down|Left|Right)$/;
const MODIFIERS = new Set(['Control', 'Alt', 'Shift', 'Command', 'Super']);

/** 至少含一个 Shift 以外的修饰键，避免占用普通输入。 */
export function isValidAccelerator(value: unknown): value is string {
  if (typeof value !== 'string') return false;
  const parts = value.split('+');
  const key = parts.pop() ?? '';
  return (
    KEY.test(key) &&
    new Set(parts).size === parts.length &&
    parts.every((p) => MODIFIERS.has(p)) &&
    parts.some((p) => p !== 'Shift')
  );
}

export interface KeyInput {
  code: string;
  ctrlKey: boolean;
  altKey: boolean;
  shiftKey: boolean;
  metaKey: boolean;
}

/** 按物理键位识别，不受输入法和键盘布局影响；组合无效返回 null。 */
export function acceleratorFromKey(e: KeyInput, isMac: boolean): string | null {
  const key = e.code.replace(/^(Key|Digit|Arrow)/, '');
  const parts = [
    e.ctrlKey && 'Control',
    e.altKey && 'Alt',
    e.shiftKey && 'Shift',
    e.metaKey && (isMac ? 'Command' : 'Super'),
    key,
  ].filter(Boolean);
  const value = parts.join('+');
  return isValidAccelerator(value) ? value : null;
}

export function formatAccelerator(value: string, isMac: boolean): string {
  if (!isMac)
    return value.replace('Control', 'Ctrl').replace('Super', 'Win').split('+').join(' + ');
  const symbols: Record<string, string> = { Control: '⌃', Alt: '⌥', Shift: '⇧', Command: '⌘' };
  return value
    .split('+')
    .map((p) => symbols[p] ?? p)
    .join(' ');
}
