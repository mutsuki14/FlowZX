/** 「开启 / 关闭代理」全局快捷键。默认不设置，不占用任何系统按键。 */
import { globalShortcut } from 'electron';
import { isValidAccelerator } from '../shared/accelerator';

let current = '';

/** 切换到新快捷键；被其他程序占用时保留原快捷键并返回 false。空串 = 取消。 */
export function applyToggleShortcut(value: unknown, onToggle: () => void): boolean {
  const next = isValidAccelerator(value) ? value : '';
  if (next === current) return true;
  if (next) {
    try {
      if (!globalShortcut.register(next, onToggle)) return false;
    } catch {
      return false;
    }
  }
  if (current) globalShortcut.unregister(current);
  current = next;
  return true;
}
