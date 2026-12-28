import { Injectable } from '@angular/core';
import { Keyboard } from '@capacitor/keyboard';

/** How long the field is kept in view while the layout shrinks; a little longer than the transition in styles.scss. */
const REVEAL_MS = 350;
/** How far a finger may move and still tap. */
const TAP_SLOP_PX = 10;

/**
 * The on-screen keyboard of iOS, which covers the WebView and changes neither `dvh` nor any inset. The plugin keeps
 * WebKit from pushing the page up (`resize: 'none'` and `scrollEnabled: false` in capacitor.config.ts) and only says how
 * tall the keyboard is; the styles then end the screen above it, with `--keyboard` and `data-keyboard` on `<html>`.
 *
 * As the bar with "done" above the keyboard is hidden, a tap outside the field closes it. A button gets its click
 * first, and one that belongs to the field, in the same form or under `data-keeps-keyboard`, keeps the keyboard open.
 *
 * On Android the system shrinks the window itself and the browser handles the taps, so nothing happens there.
 */
@Injectable({ providedIn: 'root' })
export class KeyboardService {
  private readonly root = document.documentElement;
  /** The finger that went down while a field had the focus. */
  private press: { field: HTMLElement; x: number; y: number } | null = null;

  /** Starts listening. Called once, when the app starts. */
  start(platform: string): void {
    if (platform !== 'ios') {
      return;
    }
    void Keyboard.addListener('keyboardWillShow', ({ keyboardHeight }) =>
      this.cover(keyboardHeight),
    );
    void Keyboard.addListener('keyboardWillHide', () => this.cover(0));
    document.addEventListener('pointerdown', (event) => {
      const field = document.activeElement;
      this.press = isField(field) ? { field, x: event.clientX, y: event.clientY } : null;
    });
    document.addEventListener('pointercancel', () => (this.press = null));
    document.addEventListener('pointerup', (event) => this.released(event));
    document.addEventListener('click', (event) => this.leave(event.target));
  }

  private cover(height: number): void {
    if (height <= 0) {
      this.root.style.removeProperty('--keyboard');
      delete this.root.dataset['keyboard'];
      return;
    }
    this.root.style.setProperty('--keyboard', `${height}px`);
    this.root.dataset['keyboard'] = '';
    this.reveal(performance.now() + REVEAL_MS);
  }

  /** Keeps the field in view while the area around it shrinks. */
  private reveal(until: number): void {
    const field = document.activeElement;
    if (!isField(field)) {
      return;
    }
    // Optional: jsdom has no scrolling.
    field.scrollIntoView?.({ block: 'nearest' });
    if (performance.now() < until) {
      requestAnimationFrame(() => this.reveal(until));
    }
  }

  private released(event: PointerEvent): void {
    const press = this.press;
    if (!press) {
      return;
    }
    if (Math.hypot(event.clientX - press.x, event.clientY - press.y) > TAP_SLOP_PX) {
      this.press = null;
    } else if (!(event.target as Element).closest('button, a')) {
      // Nothing to press here, and iOS sends no click to such an element.
      this.leave(event.target);
    }
  }

  /** Closes the keyboard after a tap on something that has nothing to do with the field. */
  private leave(target: EventTarget | null): void {
    const field = this.press?.field;
    this.press = null;
    if (!field || field !== document.activeElement || !(target instanceof Element)) {
      return;
    }
    const own = field.closest('form, [data-keeps-keyboard]');
    if (!isField(target) && !own?.contains(target)) {
      field.blur();
    }
  }
}

function isField(element: Element | null): element is HTMLElement {
  return element instanceof HTMLInputElement || element instanceof HTMLTextAreaElement;
}
