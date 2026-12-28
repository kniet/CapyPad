import { Component, input, output } from '@angular/core';

/**
 * The switch of the design (`sw`): on iOS a filled track with a white knob, on Android an outlined track whose small
 * knob grows and turns to the accent ink when on. The platform shapes come from `data-platform` on `<html>`. It does
 * not flip itself: the parent sets `checked` from what it stored, so a refused change springs back.
 */
@Component({
  selector: 'app-switch',
  template: `
    <button
      type="button"
      role="switch"
      [attr.aria-checked]="checked()"
      [attr.aria-label]="label()"
      [class.on]="checked()"
      [disabled]="disabled()"
      (click)="toggled.emit(!checked())"
    >
      <span class="knob"></span>
    </button>
  `,
  styles: `
    :host {
      display: block;
      flex: none;
    }
    button {
      position: relative;
      display: block;
      width: var(--sw-w);
      height: var(--sw-h);
      padding: 0;
      border: none;
      border-radius: 99px;
      background: var(--surface3);
      cursor: pointer;
      transition: background-color 0.2s ease-out;
    }
    button:disabled {
      cursor: default;
    }
    .knob {
      position: absolute;
      top: 2px;
      left: 2px;
      width: 27px;
      height: 27px;
      border-radius: 50%;
      background: #ffffff;
      box-shadow: 0 1px 3px rgba(0, 0, 0, 0.3);
      transition-property: top, left, width, height, background-color;
      transition-duration: 0.2s;
      transition-timing-function: ease-out;
    }
    .on {
      background: var(--accent);
    }
    .on .knob {
      left: 22px;
    }
    :host-context([data-platform='android']) button {
      border: 2px solid var(--sub);
      background: transparent;
    }
    :host-context([data-platform='android']) .knob {
      top: 6px;
      left: 6px;
      width: 16px;
      height: 16px;
      background: var(--sub);
    }
    :host-context([data-platform='android']) .on {
      border: none;
      background: var(--accent);
    }
    :host-context([data-platform='android']) .on .knob {
      top: 4px;
      left: 24px;
      width: 24px;
      height: 24px;
      background: var(--accent-ink);
    }
  `,
})
export class Switch {
  readonly checked = input.required<boolean>();
  /** What a screen reader calls the switch. */
  readonly label = input.required<string>();
  readonly disabled = input(false);
  /** The state the person asked for. */
  readonly toggled = output<boolean>();
}
