import { TestBed } from '@angular/core/testing';
import { Keyboard } from '@capacitor/keyboard';
import { KeyboardService } from './keyboard.service';

vi.mock('@capacitor/keyboard', () => ({
  Keyboard: { addListener: vi.fn(() => Promise.resolve({ remove: vi.fn() })) },
}));

describe('KeyboardService', () => {
  const root = document.documentElement;
  const start = (platform: string) => TestBed.inject(KeyboardService).start(platform);
  const emit = (event: string, info?: { keyboardHeight: number }) => {
    const calls = vi.mocked(Keyboard.addListener).mock.calls as unknown as [
      string,
      (info?: { keyboardHeight: number }) => void,
    ][];
    calls.filter(([name]) => name === event).forEach(([, listener]) => listener(info));
  };

  beforeEach(() => vi.clearAllMocks());

  afterEach(() => {
    TestBed.resetTestingModule();
    document.body.replaceChildren();
    delete root.dataset['keyboard'];
    root.style.removeProperty('--keyboard');
  });

  it('should leave Android alone, where the system shrinks the window itself', () => {
    start('android');

    expect(Keyboard.addListener).not.toHaveBeenCalled();
  });

  it('should tell the styles how much of the screen the keyboard takes, until it closes', () => {
    start('ios');

    emit('keyboardWillShow', { keyboardHeight: 336 });
    expect(root.style.getPropertyValue('--keyboard')).toBe('336px');
    expect(root.dataset['keyboard']).toBeDefined();

    // Another keyboard, such as emoji, has another height.
    emit('keyboardWillShow', { keyboardHeight: 380 });
    expect(root.style.getPropertyValue('--keyboard')).toBe('380px');

    emit('keyboardWillHide');
    expect(root.style.getPropertyValue('--keyboard')).toBe('');
    expect(root.dataset['keyboard']).toBeUndefined();
  });

  describe('a tap while a field is being typed in', () => {
    let field: HTMLInputElement;

    beforeEach(() => {
      document.body.innerHTML = `
        <main><p>text</p><button id="other">⋯</button></main>
        <div data-keeps-keyboard><input id="field" /><button id="add">+</button></div>
        <form><input id="next" /></form>`;
      field = document.querySelector('#field')!;
      start('ios');
      field.focus();
      field.value = 'mle';
    });

    const point = (type: string, selector: string, y = 0) =>
      document
        .querySelector(selector)!
        .dispatchEvent(new MouseEvent(type, { bubbles: true, clientX: 0, clientY: y }));
    const tap = (selector: string) => {
      point('pointerdown', selector);
      point('pointerup', selector);
      point('click', selector);
    };

    it('should close the keyboard outside the field and keep the text', () => {
      tap('p');

      expect(document.activeElement).not.toBe(field);
      expect(field.value).toBe('mle');
    });

    it('should keep the keyboard for the field and the button that belongs to it', () => {
      tap('#field');
      tap('#add');

      expect(document.activeElement).toBe(field);
    });

    it('should let another button do its work first', () => {
      let focused: Element | null = null;
      const button = document.querySelector('#other')!;
      button.addEventListener('click', () => (focused = document.activeElement));

      point('pointerdown', '#other');
      point('pointerup', '#other');
      expect(document.activeElement).toBe(field);
      point('click', '#other');

      expect(focused).toBe(field);
      expect(document.activeElement).not.toBe(field);
    });

    it('should not take the keyboard from a field the tap moved to', () => {
      const next = document.querySelector<HTMLInputElement>('#next')!;
      point('pointerdown', '#other');
      next.focus();
      point('pointerup', '#other');
      point('click', '#other');

      expect(document.activeElement).toBe(next);
    });

    it('should not take a scroll for a tap', () => {
      point('pointerdown', 'p');
      point('pointerup', 'p', 40);
      point('pointerdown', 'p');
      point('pointercancel', 'p');
      point('pointerup', 'p');

      expect(document.activeElement).toBe(field);
    });
  });
});
