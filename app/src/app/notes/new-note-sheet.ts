import { Component, inject, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ConnectionService } from '../offline/connection.service';
import { problemMessage } from '../ui/problem';
import { Ripple } from '../ui/ripple';
import { Segment, SegmentOption } from '../ui/segment';
import { Sheet } from '../ui/sheet';
import { ToastService } from '../ui/toast.service';
import { NOTE_TYPES } from './note-types';
import { Note, NotesService, NoteType } from './notes.service';

const TYPES: readonly SegmentOption<NoteType>[] = NOTE_TYPES.map(({ type, label }) => ({
  value: type,
  label,
}));

/**
 * The "Nowa lista" sheet: the type segment and an optional name. The design starts from templates there, which are out
 * of scope, so the name field and the create button are built from its other parts.
 */
@Component({
  selector: 'app-new-note-sheet',
  imports: [FormsModule, Ripple, Segment, Sheet],
  template: `
    <app-sheet label="Nowa lista" (closed)="closed.emit()">
      <div class="head">
        <h2>Nowa lista</h2>
        <button type="button" class="cancel hit" (click)="closed.emit()">Anuluj</button>
      </div>
      <app-segment [options]="types" [(value)]="type" />
      <form (submit)="create($event)">
        <input
          name="name"
          aria-label="Nazwa"
          placeholder="Nazwa (opcjonalnie)"
          autocomplete="off"
          [(ngModel)]="name"
        />
        <button type="submit" class="create" appRipple [disabled]="busy() || offline()">
          Utwórz listę
        </button>
      </form>
    </app-sheet>
  `,
  styles: `
    .head {
      display: flex;
      justify-content: space-between;
      align-items: center;
    }
    h2 {
      margin: 0;
      font-size: 21px;
      font-weight: 800;
    }
    .cancel {
      border: none;
      background: none;
      color: var(--accent);
      font-size: 16px;
      font-weight: 600;
      cursor: pointer;
    }
    form {
      display: flex;
      flex-direction: column;
      gap: 14px;
    }
    input {
      height: 48px;
      padding: 0 16px;
      border: none;
      border-radius: var(--input-r);
      background: var(--surface2);
      font-size: 16px;
      outline: none;
    }
    .create {
      height: 52px;
      border: none;
      border-radius: var(--input-r);
      background: var(--accent);
      color: var(--accent-ink);
      font-size: 16px;
      font-weight: 700;
      cursor: pointer;
    }
    .create:disabled {
      opacity: var(--disabled-opacity);
    }
  `,
})
export class NewNoteSheet {
  private readonly notes = inject(NotesService);
  private readonly toasts = inject(ToastService);

  protected readonly offline = inject(ConnectionService).offline;

  readonly closed = output<void>();
  readonly created = output<Note>();

  protected readonly types = TYPES;
  protected readonly type = signal<NoteType>('SHOPPING');
  protected readonly name = signal('');
  protected readonly busy = signal(false);

  protected async create(event: Event): Promise<void> {
    event.preventDefault();
    if (this.busy() || this.offline()) {
      return;
    }
    this.busy.set(true);
    try {
      this.created.emit(await this.notes.create(this.type(), this.name()));
    } catch (error) {
      this.toasts.show(problemMessage(error, 'Nie udało się utworzyć listy.'));
      this.busy.set(false);
    }
  }
}
