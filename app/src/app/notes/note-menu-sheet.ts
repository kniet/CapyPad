import { Component, input, output, signal } from '@angular/core';
import { plural } from '../ui/plural';
import { Ripple } from '../ui/ripple';
import { Sheet } from '../ui/sheet';
import { Note } from './notes.service';

type Step = 'menu' | 'rename' | 'clear' | 'delete';

/**
 * The menu of the list screen, behind ⋯ (iOS) or ⋮ (Android): "Zmień nazwę", "Wyczyść listę" and, for the owner
 * only, "Usuń listę".
 * The design has no such menu, so it is built from the pieces of its sheets. Renaming and the confirmations
 * are further steps of the same sheet; the parent sends the request and closes the sheet once it went through, so a
 * refused name stays in the field to be fixed.
 */
@Component({
  selector: 'app-note-menu-sheet',
  imports: [Ripple, Sheet],
  template: `
    <app-sheet [label]="note().name" (closed)="closed.emit()">
      @switch (step()) {
        @case ('menu') {
          <h2 class="sheet-title">{{ note().name }}</h2>
          <div class="sheet-panel">
            <button type="button" class="row" (click)="startRename()">Zmień nazwę</button>
            @if (itemCount() > 0) {
              <button type="button" class="row danger-text" (click)="step.set('clear')">
                Wyczyść listę
              </button>
            }
            @if (note().owned) {
              <button type="button" class="row danger-text" (click)="step.set('delete')">
                Usuń listę
              </button>
            }
          </div>
        }
        @case ('rename') {
          <div class="bar">
            <h2 class="sheet-title">Zmień nazwę</h2>
            <button type="button" class="cancel hit" (click)="step.set('menu')">Anuluj</button>
          </div>
          <form class="sheet-form" (submit)="rename($event)">
            <input
              class="sheet-field"
              name="name"
              aria-label="Nazwa"
              autocomplete="off"
              [value]="name()"
              (input)="name.set($any($event.target).value)"
            />
            <button type="submit" class="sheet-button accent" appRipple [disabled]="busy()">
              Zapisz
            </button>
          </form>
        }
        @case ('clear') {
          <div class="sheet-head">
            <h2 class="sheet-title">Wyczyścić listę?</h2>
            <p class="sheet-sub">{{ clearWarning() }}</p>
          </div>
          <button
            type="button"
            class="sheet-button danger-text"
            [disabled]="busy()"
            (click)="cleared.emit()"
          >
            Wyczyść listę
          </button>
          <button type="button" class="sheet-button" (click)="step.set('menu')">Anuluj</button>
        }
        @case ('delete') {
          <div class="sheet-head">
            <h2 class="sheet-title">Usunąć listę?</h2>
            <p class="sheet-sub">{{ warning() }}</p>
          </div>
          <button
            type="button"
            class="sheet-button danger-text"
            [disabled]="busy()"
            (click)="deleted.emit()"
          >
            Usuń listę
          </button>
          <button type="button" class="sheet-button" (click)="step.set('menu')">Anuluj</button>
        }
      }
    </app-sheet>
  `,
  styles: `
    .bar {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 12px;
    }
    .cancel {
      border: none;
      background: none;
      color: var(--accent);
      font-size: 16px;
      font-weight: 600;
      cursor: pointer;
    }
  `,
})
export class NoteMenuSheet {
  readonly note = input.required<Note>();
  /** How many items the list has, ticked or not. */
  readonly itemCount = input(0);
  /** A request is on its way; nothing more is sent until it is back. */
  readonly busy = input(false);
  readonly closed = output<void>();
  /** The name the person asked for, as typed. */
  readonly renamed = output<string>();
  /** The person confirmed that every item goes. */
  readonly cleared = output<void>();
  /** The owner confirmed the delete. */
  readonly deleted = output<void>();

  protected readonly step = signal<Step>('menu');
  protected readonly name = signal('');

  /** Who loses what: a shared list goes for both people. */
  protected warning(): string {
    const { name, shared } = this.note();
    return `„${name}” zniknie ${shared ? 'u was obojga.' : 'razem z pozycjami.'}`;
  }

  protected clearWarning(): string {
    const count = this.itemCount();
    const items = `${count} ${plural(count, 'pozycja', 'pozycje', 'pozycji')}`;
    // "1 pozycja zniknie", "3 pozycje znikną", "5 pozycji zniknie".
    const verb = plural(count, 'zniknie', 'znikną', 'zniknie');
    return `${items} ${verb}${this.note().shared ? ' u was obojga' : ''}, także odhaczone. Tego nie da się cofnąć.`;
  }

  protected startRename(): void {
    this.name.set(this.note().name);
    this.step.set('rename');
  }

  protected rename(event: Event): void {
    event.preventDefault();
    if (!this.busy()) {
      this.renamed.emit(this.name());
    }
  }
}
