import { Component, computed, input, output } from '@angular/core';
import { Avatar } from '../ui/avatar';
import { Sheet } from '../ui/sheet';
import { Switch } from '../ui/switch';
import { NoteItems } from './items.service';
import { partnerOf } from './note-groups';

/**
 * The "Udostępnij listę" sheet of the design (`sheetShare`): the switch that shares the list with the partner and
 * one row per person with what they may do. Without a partner a hint to link one in the settings takes the place of
 * the switch. The invitation link of the design is out of scope.
 */
@Component({
  selector: 'app-share-sheet',
  imports: [Avatar, Sheet, Switch],
  template: `
    <app-sheet label="Udostępnij listę" (closed)="closed.emit()">
      <div class="head">
        <h2>Udostępnij listę</h2>
        <p class="sub">„{{ list().note.name }}”</p>
      </div>
      @if (partner()) {
        <div class="panel row">
          <span class="row-text">
            <span class="strong">Współdziel z partnerem</span>
            <span class="row-desc">{{
              list().note.shared ? 'Oboje widzicie i edytujecie' : 'Lista jest tylko Twoja'
            }}</span>
          </span>
          <app-switch
            [checked]="list().note.shared"
            [disabled]="busy()"
            label="Współdziel z partnerem"
            (toggled)="sharedChange.emit($event)"
          />
        </div>
      } @else {
        <p class="panel hint">Połącz się z partnerem w Ustawieniach</p>
      }
      <div class="panel">
        @for (person of list().people; track $index) {
          <div class="row" [class.off]="!person.owner && !list().note.shared">
            <app-avatar [kind]="person.avatar" [size]="36" />
            <span class="row-text">
              <span class="strong">{{ person.name }}{{ person.viewer ? ' (Ty)' : '' }}</span>
              <span class="row-desc">{{ roleOf(person.owner) }}</span>
            </span>
          </div>
        }
      </div>
    </app-sheet>
  `,
  styles: `
    .head {
      display: flex;
      flex-direction: column;
      gap: 4px;
    }
    h2,
    p {
      margin: 0;
    }
    h2 {
      font-size: 21px;
      font-weight: 800;
    }
    .sub {
      font-size: 14px;
      color: var(--sub);
    }
    .panel {
      background: var(--surface2);
      border-radius: var(--r);
      overflow: hidden;
    }
    .hint {
      padding: 14px;
      font-size: 15px;
      color: var(--sub);
    }
    .strong {
      font-weight: 600;
    }
    .off {
      opacity: var(--disabled-opacity);
    }
  `,
})
export class ShareSheet {
  readonly list = input.required<NoteItems>();
  readonly busy = input(false);
  readonly closed = output<void>();
  /** The sharing the person asked for. */
  readonly sharedChange = output<boolean>();

  protected readonly partner = computed(() => partnerOf(this.list()));

  protected roleOf(owner: boolean): string {
    if (owner) {
      return 'Właściciel';
    }
    return this.list().note.shared ? 'Może edytować' : 'Brak dostępu';
  }
}
