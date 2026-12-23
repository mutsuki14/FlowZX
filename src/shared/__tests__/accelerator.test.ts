import { acceleratorFromKey, formatAccelerator, isValidAccelerator } from '../accelerator';

const key = (code: string, mods = {}) => ({
  code,
  ctrlKey: false,
  altKey: false,
  shiftKey: false,
  metaKey: false,
  ...mods,
});

it('录入组合键', () => {
  expect(acceleratorFromKey(key('KeyP', { ctrlKey: true, altKey: true }), false)).toBe(
    'Control+Alt+P'
  );
  expect(acceleratorFromKey(key('F9', { metaKey: true }), true)).toBe('Command+F9');
  expect(acceleratorFromKey(key('ArrowUp', { altKey: true }), false)).toBe('Alt+Up');
  for (const e of [
    key('KeyP'),
    key('KeyP', { shiftKey: true }),
    key('ControlLeft', { ctrlKey: true }),
  ])
    expect(acceleratorFromKey(e, false)).toBeNull();
});

it('校验与显示', () => {
  for (const v of ['', 'P', 'Shift+P', 'Control+Control+P', 'Control+Foo', 'Control', 1, undefined])
    expect(isValidAccelerator(v)).toBe(false);
  expect(formatAccelerator('Control+Alt+P', false)).toBe('Ctrl + Alt + P');
  expect(formatAccelerator('Alt+Command+P', true)).toBe('⌥ ⌘ P');
});
