import { NgTemplateOutlet } from '@angular/common';
import { Component, input, output } from '@angular/core';
import { Avatar } from '../ui/avatar';
import { currentPlatform } from '../ui/platform';
import { NotePerson } from './notes.service';

/**
 * The header of the list screen (`isList` in the design): on iOS "‹ Listy" and the share button above a large title
 * and the subtitle, on Android an arrow, the title and the share button in one row with the subtitle below. Next to
 * the share button sits the menu of the list, ⋯ on iOS and ⋮ on Android, as on the home screen.
 */
@Component({
  selector: 'app-note-header',
  imports: [Avatar, NgTemplateOutlet],
  template: `
    @if (ios) {
      <div class="ios-bar">
        <button type="button" class="ios-back hit" aria-label="Wstecz" (click)="back.emit()">
          <span class="chevron" aria-hidden="true">‹</span>Listy
        </button>
        <span class="actions">
          <ng-container *ngTemplateOutlet="shareButton" />
          <button
            type="button"
            class="menu ios-menu hit"
            aria-label="Więcej"
            [disabled]="locked()"
            (click)="menu.emit()"
          >
            ⋯
          </button>
        </span>
      </div>
      <div class="ios-head">
        <h1 class="ios-title">{{ title() }}</h1>
        <p class="sub">{{ subtitle() }}</p>
      </div>
    } @else {
      <div class="android-bar">
        <button type="button" class="android-back" aria-label="Wstecz" (click)="back.emit()">
          <svg class="arrow" viewBox="0 0 24 24" width="24" height="24" aria-hidden="true">
            <path d="M19 12H5M11 6l-6 6 6 6" />
          </svg>
        </button>
        <h1 class="android-title">{{ title() }}</h1>
        <ng-container *ngTemplateOutlet="shareButton" />
        <button
          type="button"
          class="menu android-menu"
          aria-label="Więcej"
          [disabled]="locked()"
          (click)="menu.emit()"
        >
          ⋮
        </button>
      </div>
      <p class="sub android-sub">{{ subtitle() }}</p>
    }
    <ng-template #shareButton>
      <button type="button" class="share hit" [disabled]="locked()" (click)="share.emit()">
        <span class="people">
          @for (person of avatars(); track $index) {
            <app-avatar
              [kind]="person.avatar"
              [size]="24"
              [ring]="ios ? 'var(--surface2)' : 'var(--bg)'"
            />
          }
        </span>
        {{ shared() ? 'Wspólna' : 'Udostępnij' }}
      </button>
    </ng-template>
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
    button:disabled {
      opacity: var(--disabled-opacity);
      cursor: default;
    }
    h1,
    p {
      margin: 0;
    }
    .ios-bar {
      display: flex;
      justify-content: space-between;
      align-items: center;
      padding: 2px 14px 0 6px;
    }
    .ios-back {
      display: flex;
      align-items: center;
      gap: 2px;
      padding: 6px;
      color: var(--accent);
      font-size: 17px;
    }
    .chevron {
      font-size: 30px;
      line-height: 1;
      margin-top: -4px;
    }
    .ios-head {
      display: flex;
      flex-direction: column;
      gap: 4px;
      padding: 6px 20px 14px;
    }
    .ios-title {
      font-size: 30px;
      font-weight: 800;
      letter-spacing: -0.02em;
      line-height: 1.1;
    }
    .sub {
      font-size: 14px;
      color: var(--sub);
    }
    .android-bar {
      display: flex;
      align-items: center;
      gap: 4px;
      padding: 6px 14px 6px 4px;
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
      flex: 1;
      min-width: 0;
      font-size: 21px;
      font-weight: 700;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }
    .android-sub {
      padding: 0 20px 14px 56px;
    }
    .share {
      display: flex;
      align-items: center;
      gap: 8px;
      height: 34px;
      padding: 0 12px 0 6px;
      border-radius: 17px;
      background: var(--surface2);
      font-size: 14px;
      font-weight: 600;
    }
    .android-bar .share {
      height: 40px;
      padding: 0 14px 0 8px;
      border-radius: 20px;
      border: 1px solid var(--line);
      background: none;
    }
    .actions {
      display: flex;
      align-items: center;
      gap: 8px;
    }
    .menu {
      display: grid;
      place-items: center;
      border-radius: 50%;
      line-height: 1;
    }
    .ios-menu {
      width: 34px;
      height: 34px;
      background: var(--surface2);
      color: var(--accent);
      font-size: 18px;
      font-weight: 700;
    }
    .android-menu {
      flex: none;
      width: 48px;
      height: 48px;
      margin-right: -10px;
      font-size: 22px;
    }
    .people {
      display: flex;
    }
    .people app-avatar + app-avatar {
      margin-left: -8px;
    }
  `,
})
export class NoteHeader {
  readonly title = input.required<string>();
  readonly subtitle = input.required<string>();
  readonly shared = input.required<boolean>();
  readonly avatars = input.required<NotePerson[]>();
  /** Sharing and the menu cannot be used now, as without network. */
  readonly locked = input(false);
  readonly back = output<void>();
  readonly share = output<void>();
  /** The person opened the menu of the list. */
  readonly menu = output<void>();

  protected readonly ios = currentPlatform() === 'ios';
}
