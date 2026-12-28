import { Component, computed, input, output } from '@angular/core';
import { Avatar } from '../ui/avatar';
import { currentPlatform } from '../ui/platform';
import { previewOf, statusOf } from './home-folders';
import { NoteSummary } from './notes.service';

/**
 * A list on the home screen, as the design draws it: the name with a dot when the partner changed something since the
 * last visit, the status ("3 do kupienia", "Wszystko gotowe", "Pusta") followed by the first open items, the avatars of
 * the pair on a shared list and, on iOS, a chevron.
 */
@Component({
  selector: 'app-note-row',
  imports: [Avatar],
  template: `
    <button type="button" (click)="open.emit()">
      <span class="text">
        <span class="name">
          {{ note().name }}
          @if (note().changed) {
            <span class="badge" role="img" aria-label="Zmiany"></span>
          }
        </span>
        <span class="sub"
          ><span class="status" [class.open]="status().open">{{ status().text }}</span>
          {{ preview() }}</span
        >
      </span>
      @if (note().shared) {
        <span class="people">
          @for (person of note().people; track $index) {
            <app-avatar [kind]="person.avatar" [size]="24" ring="var(--surface)" />
          }
        </span>
      }
      @if (ios) {
        <span class="chevron" aria-hidden="true">›</span>
      }
    </button>
  `,
  styles: `
    :host {
      display: block;
    }
    :host(:not(:first-child)) {
      border-top: 1px solid var(--line);
    }
    button {
      width: 100%;
      display: flex;
      align-items: center;
      gap: 12px;
      padding: 13px 14px;
      border: none;
      background: none;
      text-align: left;
      cursor: pointer;
      transition: background-color 0.15s ease-out;
    }
    button:active {
      background-color: var(--pressed);
    }
    .text {
      flex: 1;
      min-width: 0;
      display: flex;
      flex-direction: column;
      gap: 3px;
    }
    .name {
      display: flex;
      align-items: center;
      gap: 8px;
      font-size: 16px;
      font-weight: 700;
    }
    .badge {
      flex: none;
      width: 8px;
      height: 8px;
      border-radius: 50%;
      background: var(--accent);
    }
    .sub {
      font-size: 13.5px;
      color: var(--sub);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }
    .status {
      color: var(--accent);
      font-weight: 600;
    }
    .status.open {
      color: var(--text);
    }
    .people {
      display: flex;
    }
    .people app-avatar + app-avatar {
      margin-left: -8px;
    }
    .chevron {
      color: var(--sub2);
      font-size: 22px;
      line-height: 1;
    }
  `,
})
export class NoteRow {
  readonly note = input.required<NoteSummary>();
  readonly open = output<void>();

  protected readonly ios = currentPlatform() === 'ios';
  protected readonly status = computed(() => statusOf(this.note()));
  protected readonly preview = computed(() => previewOf(this.note()));
}
