import { Component, inject } from '@angular/core';
import { ToastAction, ToastService } from './toast.service';

/**
 * Draws the current toast as the design's pill above the bottom of the screen. A screen moves it with
 * `--toast-bottom` (the note list sits it above the composer).
 */
@Component({
  selector: 'app-toast-host',
  template: `
    @if (toasts.current(); as toast) {
      <div class="toast" role="status" animate.leave="toast-leave">
        <span>{{ toast.message }}</span>
        @if (toast.action; as action) {
          <button type="button" (click)="run(action)">{{ action.label }}</button>
        }
      </div>
    }
  `,
  styles: `
    :host {
      position: fixed;
      left: 16px;
      right: 16px;
      bottom: calc(var(--safe-bottom) + var(--keyboard) + var(--toast-bottom, 100px));
      display: flex;
      justify-content: center;
      z-index: 30;
      pointer-events: none;
    }
    .toast {
      max-width: 100%;
      display: flex;
      align-items: center;
      gap: 14px;
      padding: 11px 16px;
      border-radius: var(--toast-r);
      background: var(--text);
      color: var(--bg);
      font-size: 14px;
      font-weight: 700;
      box-shadow:
        0 1px 2px rgb(0 0 0 / 0.25),
        0 2px 6px rgb(0 0 0 / 0.15);
      text-align: center;
      text-wrap: pretty;
      pointer-events: auto;
      transition:
        translate 150ms ease-out,
        opacity 150ms ease-out;
    }
    @starting-style {
      .toast {
        translate: 0 8px;
        opacity: 0;
      }
    }
    .toast-leave {
      translate: 0 4px;
      opacity: 0;
      transition-duration: 120ms;
    }
    button {
      position: relative;
      border: none;
      background: none;
      padding: 0;
      /* The accent itself reaches only about 1.5-2:1 on the light toast; darkened toward its ink it keeps the hue
         and passes 4.5:1 in every theme. */
      color: color-mix(in oklch, var(--accent) 40%, var(--accent-ink));
      text-decoration: underline;
      text-underline-offset: 2px;
      font: inherit;
      font-weight: 800;
      cursor: pointer;
    }
    /* The word is small; the finger gets 44 px around it without the toast growing. */
    button::after {
      content: '';
      position: absolute;
      inset: -13px -10px;
    }
  `,
})
export class ToastHost {
  protected readonly toasts = inject(ToastService);

  protected run(action: ToastAction): void {
    action.run();
    this.toasts.dismiss();
  }
}
