import { Component, computed, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { Router } from '@angular/router';
import { ConnectionService, isOffline } from '../offline/connection.service';
import { OfflineBar } from '../offline/offline-bar';
import { SyncService } from '../offline/sync.service';
import { AppResumeService } from '../ui/app-resume.service';
import { currentPlatform } from '../ui/platform';
import { problemMessage } from '../ui/problem';
import { Ripple } from '../ui/ripple';
import { ToastService } from '../ui/toast.service';
import { folders, listCount } from './home-folders';
import { NewNoteSheet } from './new-note-sheet';
import { NoteRow } from './note-row';
import { Note, NotesService } from './notes.service';

/** How often the home screen asks for the lists, so the partner's changes show without leaving it. */
export const POLL_MS = 5000;

/**
 * The home screen of the design (`isHome`): the header with the settings button, the search over list names and items,
 * the lists grouped into Zakupy and Wyjazdy, and the way to a new list (the floating button on Android, the bottom bar
 * with the list count on iOS). The lists are read on entering, again whenever the app comes back to the foreground, and
 * every few seconds while it is there; the search stays as typed. Without network it shows the lists stored on the
 * phone, and only a new list has to wait.
 */
@Component({
  selector: 'app-notes-page',
  imports: [NewNoteSheet, NoteRow, OfflineBar, Ripple],
  host: { class: 'screen' },
  template: `
    <header>
      @if (ios) {
        <div class="ios-bar">
          <button
            type="button"
            class="ios-menu hit"
            aria-label="Ustawienia"
            (click)="openSettings()"
          >
            ⋯
          </button>
        </div>
        <div class="ios-head">
          <h1 class="ios-title">Listy</h1>
          <input
            type="search"
            class="search ios-search"
            placeholder="Szukaj list i produktów"
            aria-label="Szukaj"
            [value]="query()"
            (input)="query.set($any($event.target).value)"
          />
        </div>
      } @else {
        <div class="android-bar">
          <h1 class="android-title">Capypad</h1>
          <button
            type="button"
            class="android-menu"
            aria-label="Ustawienia"
            (click)="openSettings()"
          >
            ⋮
          </button>
        </div>
        <div class="android-head">
          <input
            type="search"
            class="search android-search"
            placeholder="Szukaj list i produktów"
            aria-label="Szukaj"
            [value]="query()"
            (input)="query.set($any($event.target).value)"
          />
        </div>
      }
      <app-offline-bar />
    </header>
    <main class="folders scroll-area" [class.above-bar]="ios">
      @for (folder of folders(); track folder.type) {
        <section class="group">
          <div class="group-title folder-title">
            <span>{{ folder.name }}</span><span>{{ folder.notes.length }}</span>
          </div>
          <div class="card">
            @for (note of folder.notes; track note.id) {
              <app-note-row [note]="note" (open)="openNote(note.id)" />
            }
          </div>
        </section>
      }
      @if (notes.summaries(); as all) {
        @if (all.length === 0) {
          <p class="nothing">Nie masz jeszcze żadnej listy</p>
        } @else if (folders().length === 0) {
          <p class="nothing">Nic nie znaleziono</p>
        }
      } @else if (offline()) {
        <p class="nothing">Listy pokażą się po połączeniu z internetem</p>
      }
    </main>
    @if (ios) {
      <footer class="ios-footer">
        <span class="spacer"></span>
        <span class="count">{{ count() }}</span>
        <button
          type="button"
          class="ios-new"
          appRipple
          [disabled]="offline()"
          (click)="creating.set(true)"
        >
          + Nowa lista
        </button>
      </footer>
    } @else {
      <button
        type="button"
        class="fab"
        appRipple
        [disabled]="offline()"
        (click)="creating.set(true)"
      >
        <span class="plus" aria-hidden="true">+</span>Nowa lista
      </button>
    }
    @if (creating()) {
      <app-new-note-sheet
        animate.leave="sheet-leave"
        (closed)="creating.set(false)"
        (created)="onCreated($event)"
      />
    }
  `,
  styles: `
    header {
      flex: none;
      padding-top: env(safe-area-inset-top);
    }
    h1 {
      margin: 0;
    }
    .ios-bar button,
    .android-bar button {
      border: none;
      border-radius: 50%;
      display: grid;
      place-items: center;
      line-height: 1;
      cursor: pointer;
    }
    .ios-bar {
      display: flex;
      justify-content: flex-end;
      padding: 4px 16px 0;
    }
    .ios-menu {
      width: 34px;
      height: 34px;
      background: var(--surface2);
      color: var(--accent);
      font-size: 18px;
      font-weight: 700;
    }
    .ios-head {
      display: flex;
      flex-direction: column;
      gap: 12px;
      padding: 2px 20px 12px;
    }
    .ios-title {
      font-size: 34px;
      font-weight: 800;
      letter-spacing: -0.02em;
    }
    .android-bar {
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 6px 6px 6px 20px;
    }
    .android-title {
      font-size: 22px;
      font-weight: 700;
    }
    .android-menu {
      width: 48px;
      height: 48px;
      background: none;
      font-size: 22px;
    }
    .android-head {
      padding: 2px 16px 14px;
    }
    .search {
      width: 100%;
      border: none;
      background: var(--surface2);
      color: var(--text);
      font-size: 16px;
      outline: none;
      -webkit-appearance: none;
      appearance: none;
    }
    .ios-search {
      height: 38px;
      border-radius: 11px;
      padding: 0 12px;
    }
    .android-search {
      height: 52px;
      border-radius: 28px;
      padding: 0 22px;
    }
    .folders {
      display: flex;
      flex-direction: column;
      gap: 22px;
      padding: 4px 16px calc(110px + env(safe-area-inset-bottom));
    }
    .above-bar {
      padding-bottom: calc(71px + var(--bar-bottom));
    }
    .folder-title {
      display: flex;
      justify-content: space-between;
      font-variant-numeric: tabular-nums;
    }
    .nothing {
      margin: 0;
      padding: 40px 20px;
      text-align: center;
      color: var(--sub);
      font-size: 15px;
    }
    .ios-footer {
      position: fixed;
      left: 0;
      right: 0;
      bottom: 0;
      display: flex;
      justify-content: space-between;
      align-items: center;
      padding: 4px 20px var(--bar-bottom);
      background: color-mix(in srgb, var(--bg) 82%, transparent);
      backdrop-filter: blur(20px);
      border-top: 1px solid var(--line);
    }
    .spacer {
      width: 110px;
    }
    .count {
      font-size: 12px;
      color: var(--sub);
      font-variant-numeric: tabular-nums;
    }
    .ios-new {
      width: 110px;
      min-height: 44px;
      padding: 6px 0;
      border-radius: 12px;
      border: none;
      background: none;
      color: var(--accent);
      font-size: 16px;
      font-weight: 700;
      text-align: right;
      cursor: pointer;
    }
    .fab {
      position: fixed;
      right: 16px;
      bottom: calc(40px + env(safe-area-inset-bottom));
      height: 56px;
      padding: 0 20px;
      display: flex;
      align-items: center;
      gap: 10px;
      border: none;
      border-radius: 16px;
      background: var(--accent);
      color: var(--accent-ink);
      font-size: 15px;
      font-weight: 700;
      box-shadow:
        0 1px 2px rgb(0 0 0 / 0.25),
        0 2px 6px rgb(0 0 0 / 0.15);
      cursor: pointer;
    }
    .ios-new:disabled {
      opacity: var(--disabled-opacity);
      cursor: default;
    }
    /* Not see-through: the button floats over the rows. */
    .fab:disabled {
      background: var(--surface3);
      color: var(--sub);
      cursor: default;
    }
    .plus {
      font-size: 24px;
      line-height: 1;
    }
  `,
})
export class NotesPage implements OnInit {
  private readonly router = inject(Router);
  private readonly toasts = inject(ToastService);
  private readonly sync = inject(SyncService);
  protected readonly notes = inject(NotesService);
  protected readonly offline = inject(ConnectionService).offline;

  protected readonly ios = currentPlatform() === 'ios';
  protected readonly query = signal('');
  protected readonly creating = signal(false);
  protected readonly folders = computed(() => folders(this.notes.summaries() ?? [], this.query()));
  protected readonly count = computed(() => listCount(this.notes.summaries()?.length ?? 0));

  private paused = false;

  constructor() {
    const resume = inject(AppResumeService);
    const stopResume = resume.onResume(() => {
      this.paused = false;
      void this.refresh();
    });
    const stopPause = resume.onPause(() => (this.paused = true));
    const timer = setInterval(() => void this.poll(), POLL_MS);
    inject(DestroyRef).onDestroy(() => {
      stopResume();
      stopPause();
      clearInterval(timer);
    });
  }

  ngOnInit(): void {
    void this.refresh();
  }

  protected openSettings(): void {
    void this.router.navigateByUrl('/settings');
  }

  protected openNote(noteId: number): void {
    void this.router.navigateByUrl(`/notes/${noteId}`);
  }

  protected onCreated(note: Note): void {
    this.creating.set(false);
    this.toasts.show(`Utworzono „${note.name}”`);
    this.openNote(note.id);
  }

  /** A quiet refresh: a failure, such as no network, waits for the next one without a toast every few seconds. */
  private async poll(): Promise<void> {
    // Without network the service tries again on its own.
    if (this.paused || document.hidden || this.offline()) {
      return;
    }
    await this.sync.sync().catch(() => undefined);
  }

  private async refresh(): Promise<void> {
    try {
      await this.sync.sync();
    } catch (error) {
      if (isOffline(error)) {
        return; // The bar says so.
      }
      this.toasts.show(problemMessage(error, 'Nie udało się odświeżyć list.'));
    }
  }
}
