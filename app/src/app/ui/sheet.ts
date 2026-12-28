import { Component, DestroyRef, inject, input, output } from '@angular/core';
import { BackButtonService } from './back-button.service';

/**
 * The bottom sheet of the design: a dimmed backdrop and a panel rising from the bottom with a grab handle, holding
 * whatever is projected into it. The parent shows it with `@if` (so the content starts afresh every time) and hides it
 * on `closed`, which a tap on the backdrop or the Android back button emits. Above the keyboard of iOS the panel gets
 * shorter and scrolls.
 */
@Component({
  selector: 'app-sheet',
  template: `
    <button type="button" class="scrim" aria-label="Zamknij" (click)="closed.emit()"></button>
    <div class="sheet-surface" role="dialog" aria-modal="true" [attr.aria-label]="label()">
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

  constructor() {
    const unregister = inject(BackButtonService).push(() => this.closed.emit());
    inject(DestroyRef).onDestroy(unregister);
  }
}
