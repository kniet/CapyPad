import { Component, DestroyRef, ElementRef, inject, input, output, viewChild } from '@angular/core';
import { BackButtonService } from './back-button.service';

/** How far a finger moves before it decides between a pull and a scroll. */
const SLOP_PX = 8;
/** The share of the panel's height past which letting go closes it; never more than {@link MAX_CLOSE_PX}. */
const CLOSE_SHARE = 0.3;
const MAX_CLOSE_PX = 120;
/** A flick this fast, in px per ms, decides by its direction, however short it was. */
const FLICK_SPEED = 0.4;

/** A finger on the sheet, which pulls it down once `started`. */
interface Pull {
  touchId: number;
  startX: number;
  startY: number;
  /** The last move, for the speed of letting go. */
  last: { y: number; time: number };
  speed: number;
  started: boolean;
}

/**
 * The bottom sheet of the design: a dimmed backdrop and a panel rising from the bottom with a grab handle, holding
 * whatever is projected into it. The parent shows it with `@if` (so the content starts afresh every time) and hides it
 * on `closed`, which a tap on the backdrop, the Android back button or a pull down emits. The panel follows a finger
 * that pulls it down from anywhere, once its content is scrolled to the top; let go far enough, or with a flick, it
 * leaves, otherwise it springs back. Above the keyboard of iOS the panel gets
 * shorter and scrolls.
 */
@Component({
  selector: 'app-sheet',
  // Angular adds them as not passive, so a pull can keep the content from scrolling.
  host: {
    '(touchstart)': 'down($event)',
    '(touchmove)': 'move($event)',
    '(touchend)': 'lift($event, false)',
    '(touchcancel)': 'lift($event, true)',
  },
  template: `
    <button type="button" class="scrim" aria-label="Zamknij" (click)="closed.emit()"></button>
    <div #panel class="sheet-surface" role="dialog" aria-modal="true" [attr.aria-label]="label()">
      <div class="handle" aria-hidden="true"></div>
      <ng-content />
    </div>
  `,
  styles: `
    :host {
      position: fixed;
      inset: 0;
      z-index: 20;
      display: flex;
      flex-direction: column;
      justify-content: flex-end;
      padding-bottom: var(--keyboard);
      transition: padding-bottom var(--keyboard-motion);
    }
    /* The panel goes on behind the keyboard, whose corners are round and see-through. */
    :host::after {
      content: '';
      position: absolute;
      inset: auto 0 0;
      height: var(--keyboard);
      background: var(--surface);
    }
    .scrim {
      position: absolute;
      inset: 0;
      border: none;
      padding: 0;
      cursor: default;
      background: rgba(0, 0, 0, 0.55);
      touch-action: none;
      transition: opacity 220ms ease-out;
    }
    .sheet-surface {
      position: relative;
      max-height: 82%;
      overflow-y: auto;
      scrollbar-width: none;
      overscroll-behavior: contain;
      display: flex;
      flex-direction: column;
      gap: 14px;
      padding: 8px 16px var(--sheet-bottom);
      background: var(--surface);
      border-radius: var(--sheet-r) var(--sheet-r) 0 0;
      transition:
        translate 220ms ease-out,
        opacity 220ms ease-out;
    }
    .sheet-surface.pulled {
      transition: none;
    }
    @starting-style {
      .scrim {
        opacity: 0;
      }
      .sheet-surface {
        translate: 0 100%;
        opacity: 0;
      }
    }
    .handle {
      align-self: center;
      width: 36px;
      height: 5px;
      margin-bottom: 4px;
      border-radius: 3px;
      background: var(--sub2);
    }
  `,
})
export class Sheet {
  /** What a screen reader calls the sheet, its title. */
  readonly label = input.required<string>();
  readonly closed = output<void>();

  private readonly panel = viewChild.required<ElementRef<HTMLElement>>('panel');
  private pull: Pull | null = null;

  constructor() {
    const unregister = inject(BackButtonService).push(() => this.closed.emit());
    inject(DestroyRef).onDestroy(unregister);
  }

  protected down(event: TouchEvent): void {
    const touch = event.touches[0];
    // A second finger ends the pull, and a finger in the field that is being edited moves the caret.
    if (event.touches.length > 1 || event.target === document.activeElement) {
      this.springBack();
      return;
    }
    this.pull = {
      touchId: touch.identifier,
      startX: touch.clientX,
      startY: touch.clientY,
      last: { y: touch.clientY, time: event.timeStamp },
      speed: 0,
      started: false,
    };
  }

  protected move(event: TouchEvent): void {
    const pull = this.pull;
    const touch = pull && touchOf(event, pull);
    if (!pull || !touch) {
      return;
    }
    const panel = this.panel().nativeElement;
    const way = touch.clientY - pull.startY;
    if (!pull.started) {
      const across = Math.abs(touch.clientX - pull.startX);
      if (Math.max(Math.abs(way), across) <= SLOP_PX) {
        return;
      }
      if (way <= across || panel.scrollTop > 0) {
        this.pull = null; // A scroll, or nothing of ours.
        return;
      }
      pull.started = true;
      panel.classList.add('pulled');
    }
    if (event.cancelable) {
      event.preventDefault();
    }
    const elapsed = event.timeStamp - pull.last.time;
    if (elapsed > 0) {
      pull.speed = (touch.clientY - pull.last.y) / elapsed;
      pull.last = { y: touch.clientY, time: event.timeStamp };
    }
    panel.style.translate = `0 ${Math.max(0, way)}px`;
  }

  protected lift(event: TouchEvent, cancelled: boolean): void {
    const pull = this.pull;
    const touch = pull && touchOf(event, pull);
    if (!pull || !touch) {
      return;
    }
    if (!pull.started) {
      this.pull = null;
      return;
    }
    const panel = this.panel().nativeElement;
    const way = touch.clientY - pull.startY;
    // A finger that stopped before it let go has not flicked.
    const speed = event.timeStamp - pull.last.time > 80 ? 0 : pull.speed;
    const far = way > Math.min(MAX_CLOSE_PX, panel.offsetHeight * CLOSE_SHARE);
    if (!cancelled && (Math.abs(speed) >= FLICK_SPEED ? speed > 0 : far)) {
      this.pull = null;
      // The way out of `.sheet-leave` starts where the finger left the panel.
      panel.style.setProperty('--sheet-out', '100%');
      this.closed.emit();
      return;
    }
    this.springBack();
  }

  private springBack(): void {
    if (this.pull?.started) {
      const panel = this.panel().nativeElement;
      panel.classList.remove('pulled');
      panel.style.translate = '';
    }
    this.pull = null;
  }
}

function touchOf(event: TouchEvent, pull: Pull): Touch | undefined {
  return Array.from(event.changedTouches).find(({ identifier }) => identifier === pull.touchId);
}
