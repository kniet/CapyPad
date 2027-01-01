import { Component, input, model } from '@angular/core';

/** One choice of a segment. */
export interface SegmentOption<T extends string> {
  value: T;
  label: string;
}

/**
 * The segmented control of the design (`seg`): equal buttons on a sunken track, the chosen one lifted (iOS) or tinted
 * with the accent (Android) through `--seg-on`. More than three options take two rows.
 */
@Component({
  selector: 'app-segment',
  host: { role: 'radiogroup', '[class.many]': 'options().length > 3' },
  template: `
    @for (option of options(); track option.value) {
      <button
        type="button"
        role="radio"
        [attr.aria-checked]="option.value === value()"
        [class.on]="option.value === value()"
        (click)="value.set(option.value)"
      >
        {{ option.label }}
      </button>
    }
  `,
  styles: `
    :host {
      display: flex;
      gap: 3px;
      padding: 3px;
      border: 1px solid var(--line);
      border-radius: var(--seg-r);
      background: var(--bg);
    }
    /* Too many for one line of a phone: rows of three, the last one shared by what is left. */
    :host(.many) {
      flex-wrap: wrap;
    }
    :host(.many) button {
      flex-basis: 30%;
    }
    button {
      flex: 1;
      height: 34px;
      border: none;
      border-radius: var(--seg-in-r);
      background: transparent;
      color: var(--sub);
      font-size: 14px;
      font-weight: 500;
      cursor: pointer;
    }
    .on {
      background: var(--seg-on);
      color: var(--text);
      font-weight: 700;
    }
  `,
})
export class Segment<T extends string> {
  readonly options = input.required<readonly SegmentOption<T>[]>();
  readonly value = model.required<T>();
}
