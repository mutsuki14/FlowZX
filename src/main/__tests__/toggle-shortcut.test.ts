const register = jest.fn(() => true);
const unregister = jest.fn();
jest.mock('electron', () => ({ globalShortcut: { register, unregister } }));
import { applyToggleShortcut } from '../toggle-shortcut';

it('更换、冲突、取消', () => {
  const cb = jest.fn();
  expect(applyToggleShortcut('Control+Alt+P', cb)).toBe(true);
  expect(applyToggleShortcut('Control+Alt+P', cb)).toBe(true);
  expect(register).toHaveBeenCalledTimes(1);
  register.mockReturnValueOnce(false);
  expect(applyToggleShortcut('Control+Alt+O', cb)).toBe(false);
  expect(unregister).not.toHaveBeenCalled(); // 冲突时保留旧的
  expect(applyToggleShortcut('', cb)).toBe(true);
  expect(unregister).toHaveBeenCalledWith('Control+Alt+P');
});
