import { Component, input, output } from '@angular/core';
import { currentPlatform } from './platform';

/**
 * The header of a screen one level below the lists, as the design draws it (`isSub`): on iOS the accent "‹ Listy" back
 * button above a large title, on Android an arrow next to the title.
 */
@Component({
  selector: 'app-sub-header',
  template: `
    @if (ios) {
      <button type="button" class="ios-back hit" aria-label="Wstecz" (click)="back.emit()">
        <span class="chevron" aria-hidden="true">‹</span>{{ backLabel() }}
      </button>
      <h1 class="ios-title">{{ title() }}</h1>
    } @else {
      <div class="android">
        <button type="button" class="android-back" aria-label="Wstecz" (click)="back.emit()">
          <svg class="arrow" viewBox="0 0 24 24" width="24" height="24" aria-hidden="true">
            <path d="M19 12H5M11 6l-6 6 6 6" />
          </svg>
        </button>
        <h1 class="android-title">{{ title() }}</h1>
      </div>
    }
  `,
  styles: `
    :host {
      display: block;
      flex: none;
      padding-top: env(safe-area-inset-top);
    }
    button {
      border: none;
      background: none;
      cursor: pointer;
    }
    h1 {
      margin: 0;
    }
    .ios-back {
      display: flex;
      align-items: center;
      gap: 2px;
      margin: 2px 0 0 6px;
      padding: 6px;
      color: var(--accent);
      font-size: 17px;
    }
    .chevron {
      font-size: 30px;
      line-height: 1;
      margin-top: -4px;
    }
    .ios-title {
      padding: 6px 20px 14px;
      font-size: 32px;
      font-weight: 800;
      letter-spacing: -0.02em;
    }
    .android {
      display: flex;
      align-items: center;
      gap: 4px;
      padding: 6px 14px 14px 4px;
    }
    .android-back {
      display: grid;
      place-items: center;
      flex: none;
      width: 48px;
      height: 48px;
      border-radius: 50%;
      color: var(--text);
    }
    .arrow {
      fill: none;
      stroke: currentColor;
      stroke-width: 2;
      stroke-linecap: round;
      stroke-linejoin: round;
    }
    .android-title {
      font-size: 22px;
      font-weight: 700;
    }
  `,
})
export class SubHeader {
  readonly title = input.required<string>();
  /** The screen the back button returns to, named on iOS only. */
  readonly backLabel = input('Listy');
  readonly back = output<void>();

  protected readonly ios = currentPlatform() === 'ios';
}
