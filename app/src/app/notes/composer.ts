import { Component, computed, input, model, output } from '@angular/core';
import { Ripple } from '../ui/ripple';
import { Hint } from './add-feedback';

/**
 * The field at the bottom of a list (the composer of the design): the hint for the fragment being typed, the input and
 * the round "+" button, faded while there is nothing to add. Enter adds too. While `disabled`, as without network, the
 * field keeps what was typed.
 */
@Component({
  selector: 'app-composer',
  imports: [Ripple],
  // Tapping "+" keeps the keyboard open for the next item (KeyboardService).
  host: { 'data-keeps-keyboard': '' },
  template: `
    @if (hint(); as hint) {
      <div class="hint" aria-live="polite">
        <span class="dot" [style.background]="hint.dot"></span>
        <span class="label">{{ hint.label }}</span>
        <span class="text">{{ hint.text }}</span>
      </div>
    }
    <div class="entry">
      <input
        type="text"
        enterkeyhint="done"
        autocapitalize="sentences"
        [attr.aria-label]="placeholder()"
        [placeholder]="placeholder()"
        [value]="draft()"
        [disabled]="disabled()"
        (input)="draft.set($any($event.target).value)"
        (keydown.enter)="add()"
      />
      <button
        type="button"
        class="add"
        aria-label="Dodaj"
        [class.idle]="idle()"
        [disabled]="disabled()"
        [appRipple]="!idle()"
        (click)="add()"
      >
        +
      </button>
    </div>
  `,
  styles: `
    :host {
      flex: none;
      display: flex;
      flex-direction: column;
      gap: 8px;
      padding: 10px 12px var(--bar-bottom);
      border-top: 1px solid var(--line);
      background: var(--bg);
    }
    .hint {
      display: flex;
      align-items: center;
      gap: 8px;
      padding: 0 6px;
      font-size: 13px;
      color: var(--sub);
    }
    .dot {
      flex: none;
      width: 8px;
      height: 8px;
      border-radius: 50%;
    }
    .label {
      color: var(--text);
      font-weight: 700;
      white-space: nowrap;
    }
    .text {
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }
    /* Not "row", which styles.scss pads like a row of the settings. */
    .entry {
      display: flex;
      gap: 8px;
      align-items: center;
    }
    input {
      flex: 1;
      min-width: 0;
      height: 46px;
      padding: 0 16px;
      border-radius: var(--input-r);
      border: 1px solid var(--line);
      background: var(--surface);
      color: var(--text);
      font: inherit;
      font-size: 16px;
      outline: none;
    }
    input:disabled {
      opacity: var(--disabled-opacity);
    }
    .add {
      flex: none;
      width: 46px;
      height: 46px;
      border-radius: var(--add-r);
      border: none;
      background: var(--accent);
      color: var(--accent-ink);
      font-size: 24px;
      font-weight: 700;
      line-height: 1;
      cursor: pointer;
    }
    .add.idle {
      opacity: var(--disabled-opacity);
    }
  `,
})
export class Composer {
  readonly placeholder = input.required<string>();
  readonly hint = input<Hint | null>(null);
  readonly draft = model('');
  readonly disabled = input(false);
  /** The person asked to add what is typed; ignored while it is blank. */
  readonly added = output<string>();

  protected readonly idle = computed(() => this.disabled() || this.draft().trim().length === 0);

  protected add(): void {
    if (!this.idle()) {
      this.added.emit(this.draft());
    }
  }
}
