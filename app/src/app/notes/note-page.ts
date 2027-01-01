import {
  afterNextRender,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { ConnectionService } from '../offline/connection.service';
import { OfflineBar } from '../offline/offline-bar';
import { OfflineStore } from '../offline/offline-store';
import { SyncService } from '../offline/sync.service';
import { ListSettingsService } from '../settings/list-settings.service';
import { AppResumeService } from '../ui/app-resume.service';
import { prefersReducedMotion } from '../ui/motion';
import { problemMessage } from '../ui/problem';
import { plural } from '../ui/plural';
import { ToastAction, ToastService } from '../ui/toast.service';
import { UpNavigation } from '../ui/up-navigation';
import {
  AddOptions,
  addToast,
  hintOf,
  previewKey,
  withAdded,
  withoutAdded,
  withoutItem,
  withRestored,
} from './add-feedback';
import { Composer } from './composer';
import { lastFragment, splitDraft } from './draft';
import { ItemRow } from './item-row';
import { ItemEdit, ItemSheet } from './item-sheet';
import { Item, ItemPreview, ItemsService, ItemSnapshot, NoteItems } from './items.service';
import { NoteHeader } from './note-header';
import { NoteMenuSheet } from './note-menu-sheet';
import {
  allItems,
  avatarsOf,
  changedIds,
  groupsOf,
  OTHER,
  subtitleOf,
  withUnsent,
} from './note-groups';
import { noteTypeInfo } from './note-types';
import { NotesService } from './notes.service';
import { ShareSheet } from './share-sheet';

/** A delete of an item, which "Cofnij" may take back. */
interface Deletion {
  request: Promise<NoteItems>;
  snapshot: ItemSnapshot;
}

/** How often an open shared list asks whether the partner changed it. */
export const POLL_MS = 3000;
/** How long an item the partner changed stays tinted, as in the design. */
export const FLASH_MS = 1600;
/** How long typing pauses before the hint above the field is asked for. */
export const PREVIEW_DEBOUNCE_MS = 250;
/** How long "Cofnij" stays offered after a delete. */
export const UNDO_MS = 4000;
/**
 * How long a list that is not shared keeps asking for changes after an add left items in "Inne": the backend may still
 * move them with Gemini.
 */
export const CATEGORIZING_WATCH_MS = 30_000;

/**
 * The list screen of the design (`isList`): the header with the share button, the items grouped in the pair's
 * category order, ticking items off and the share sheet. A shared list asks every few seconds, while the app is in the
 * foreground, whether anything changed; the backend answers 304 while nothing did, and items the partner added or
 * changed are tinted for a moment.
 *
 * The field at the bottom adds what is typed, split at commas and line breaks: the rows appear at once and the
 * backend's answer replaces them, with the toast of the design. While typing, a hint above the field says where the
 * fragment being typed would go. Swiping a row to the left deletes it at once, with "Cofnij" on the toast.
 *
 * Tapping an item opens its sheet, to move it to another category (which the pair remembers) or change its content;
 * the menu in the header renames the list, clears it of all items or, for the owner, deletes it.
 *
 * What it shows is the list in `OfflineStore`, so it opens at once and without network too. A tick goes through
 * `SyncService`, which keeps it until it is sent; every other change needs the backend and is locked while offline.
 */
@Component({
  selector: 'app-note-page',
  imports: [Composer, ItemRow, ItemSheet, NoteHeader, NoteMenuSheet, OfflineBar, ShareSheet],
  host: { class: 'screen' },
  template: `
    @if (shown(); as list) {
      <app-note-header
        [title]="list.note.name"
        [subtitle]="subtitle()"
        [shared]="list.note.shared"
        [avatars]="avatars()"
        [locked]="offline()"
        (back)="goHome()"
        (share)="openSharing()"
        (menu)="menu.set(true)"
      />
      <app-offline-bar />
      <main class="scroll-area">
        @if (empty()) {
          <p class="empty">{{ info().empty }}</p>
        }
        @for (group of groups(); track group.key) {
          <section class="items">
            @if (group.name) {
              <div class="items-title">
                <span class="dot" [style.background]="group.dot"></span>
                <span class="name">{{ group.name }}</span>
                <span class="count">{{ group.items.length }}</span>
              </div>
            }
            <div class="card">
              @for (item of group.items; track item.id) {
                <app-item-row
                  [item]="item"
                  [flash]="flashed().has(item.id)"
                  [locked]="offline()"
                  [unsent]="sync.waiting() && store.unsent().has(item.id)"
                  (ticked)="tick(item.id, $event)"
                  (removed)="remove(item)"
                  (opened)="picked.set(item)"
                />
              }
            </div>
          </section>
        }
      </main>
      <app-composer
        [placeholder]="info().placeholder"
        [categories]="pickable()"
        [picked]="category()"
        [hint]="hint()"
        [draft]="draft()"
        [disabled]="offline()"
        (draftChange)="typed($event)"
        (pickedChange)="pickCategory($event)"
        (added)="add($event)"
      />
      @if (sharing()) {
        <app-share-sheet
          animate.leave="sheet-leave"
          [list]="list"
          [busy]="pending() > 0 || offline()"
          (closed)="sharing.set(false)"
          (sharedChange)="share($event)"
        />
      }
      @if (picked(); as item) {
        <app-item-sheet
          animate.leave="sheet-leave"
          [item]="item"
          [categories]="list.categories"
          [busy]="busy() || offline()"
          (closed)="picked.set(null)"
          (edited)="edit(item, $event)"
        />
      }
      @if (menu()) {
        <app-note-menu-sheet
          animate.leave="sheet-leave"
          [note]="list.note"
          [itemCount]="itemCount()"
          [busy]="busy() || offline()"
          (closed)="menu.set(false)"
          (renamed)="rename($event)"
          (cleared)="clearList()"
          (deleted)="deleteList()"
        />
      }
    }
  `,
  styles: `
    main {
      display: flex;
      flex-direction: column;
      gap: 18px;
      padding: 0 16px 20px;
    }
    .empty {
      margin: 0;
      padding: 32px 22px;
      border-radius: var(--r);
      border: 1px dashed var(--line);
      color: var(--sub);
      font-size: 15px;
      line-height: 1.5;
      text-align: center;
      text-wrap: pretty;
    }
    .items {
      display: flex;
      flex-direction: column;
      gap: 7px;
    }
    .items-title {
      display: flex;
      align-items: center;
      gap: 8px;
      padding: 0 4px;
      font-size: 13px;
    }
    .dot {
      flex: none;
      width: 8px;
      height: 8px;
      border-radius: 50%;
    }
    .name {
      flex: 1;
      font-weight: 700;
      color: var(--sub);
      letter-spacing: 0.04em;
      text-transform: uppercase;
    }
    .count {
      color: var(--sub2);
      font-weight: 600;
      font-variant-numeric: tabular-nums;
    }
  `,
})
export class NotePage {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly items = inject(ItemsService);
  private readonly notes = inject(NotesService);
  protected readonly store = inject(OfflineStore);
  protected readonly sync = inject(SyncService);
  private readonly connection = inject(ConnectionService);
  private readonly settings = inject(ListSettingsService);
  private readonly upNavigation = inject(UpNavigation);
  private readonly toasts = inject(ToastService);

  /** The route parameter, bound by the router. */
  readonly noteId = input.required<string>();

  protected readonly offline = this.connection.offline;
  /** The list as the backend last sent it. */
  private readonly stored = computed(() => this.store.lists().get(this.id) ?? null);
  /** The same with my adds and deletes on their way, until the next state from the backend replaces it. */
  private readonly list = linkedSignal(() => this.stored());
  /** The list as I see it, with my ticks the backend does not know yet. */
  private readonly view = computed(() => {
    const list = this.list();
    return list && withUnsent(list, this.store.unsent());
  });
  /** The settings of the lists are read, so the groups do not jump. */
  protected readonly shown = computed(() => (this.settings.loaded() ? this.view() : null));
  protected readonly sharing = signal(false);
  /** The item whose sheet is open. */
  protected readonly picked = signal<Item | null>(null);
  protected readonly menu = signal(false);
  /** A request of an open sheet is on its way. */
  protected readonly busy = signal(false);
  /** Changes of mine on their way to the backend; polling waits for them. */
  protected readonly pending = signal(0);
  protected readonly flashed = signal<ReadonlySet<number>>(new Set());
  protected readonly draft = signal('');
  /** The preview of the fragment being typed, or `null` while there is none to show. */
  private readonly preview = signal<ItemPreview | null>(null);

  protected readonly info = computed(() => noteTypeInfo(this.list()?.note.type ?? 'SHOPPING'));
  /** The categories to pick from while adding, where nothing guesses them. */
  protected readonly pickable = computed(() => {
    const list = this.list();
    return list && !this.info().guesses
      ? list.categories.filter((category) => category.id !== OTHER)
      : [];
  });
  /** The category picked for what is added next. */
  protected readonly category = signal<string | null>(null);
  protected readonly itemCount = computed(() => {
    const list = this.view();
    return list ? allItems(list).length : 0;
  });
  protected readonly hint = computed(() => {
    const list = this.view();
    const preview = this.preview();
    return list && preview ? hintOf(list, preview, this.options()) : null;
  });

  protected readonly groups = computed(() => {
    const list = this.view();
    return list ? groupsOf(list, this.settings.doneBottom()) : [];
  });
  protected readonly empty = computed(() => this.view()?.groups.length === 0);
  protected readonly subtitle = computed(() => {
    const list = this.view();
    return list ? subtitleOf(list) : '';
  });
  protected readonly avatars = computed(() => {
    const list = this.list();
    return list ? avatarsOf(list) : [];
  });

  /** The list was opened just now and is being brought up to date. */
  private opening = false;
  /** The page is on its way out. */
  private left = false;
  /** What was stored and shown when {@link arrived} last looked. */
  private previous: { stored: NoteItems | null; view: NoteItems | null } | null = null;
  private paused = false;
  /** Until when a list that is not shared is polled, while Gemini may move what an add left in "Inne". */
  private watchUntil = 0;
  private flashTimer: ReturnType<typeof setTimeout> | undefined;
  private previewTimer: ReturnType<typeof setTimeout> | undefined;
  /**
   * Previews already asked for, by {@link previewKey}; an add places known lines with them at once. Forgotten whenever
   * the list changes.
   */
  private readonly previews = new Map<string, ItemPreview>();
  /** The deletes the "Cofnij" of the shown toast brings back; a delete while it shows joins them. */
  private undoable: { action: ToastAction; deletions: Deletion[] } | null = null;
  /** Rows shown before the backend answers get negative ids, counting down. */
  private nextTempId = -1;

  constructor() {
    void this.settings.load();
    // On entering, and again whenever the network is back.
    effect(() => {
      const offline = this.offline();
      untracked(() => (offline ? this.lock() : void this.refresh()));
    });
    effect(() => {
      const now = { stored: this.stored(), view: this.view() };
      untracked(() => this.arrived(now));
    });
    const resume = inject(AppResumeService);
    const stopResume = resume.onResume(() => {
      this.paused = false;
      void this.poll();
    });
    const stopPause = resume.onPause(() => (this.paused = true));
    const timer = setInterval(() => void this.poll(), POLL_MS);
    inject(DestroyRef).onDestroy(() => {
      this.left = true;
      stopResume();
      stopPause();
      clearInterval(timer);
      clearTimeout(this.flashTimer);
      clearTimeout(this.previewTimer);
    });
  }

  private get id(): number {
    return Number(this.noteId());
  }

  /** Sends the waiting ticks, brings the list up to date and records the visit. */
  private async refresh(): Promise<void> {
    const wasShown = this.stored() !== null;
    this.opening = this.previous === null;
    try {
      await this.sync.flush();
      await this.items.load(this.id);
      await this.notes.visit(this.id);
    } catch (error) {
      if (wasShown && isGone(error)) {
        this.leaveGone();
      } else if (!this.stored()) {
        this.leaveWith(problemMessage(error, 'Nie udało się otworzyć listy.'));
      }
      // Anything else leaves the stored list on the screen, for the next poll to refresh.
    } finally {
      this.opening = false;
    }
  }

  /** The network is gone: a list never loaded cannot be shown, and a delete cannot be taken back any more. */
  private lock(): void {
    if (!this.stored()) {
      this.leaveWith('Tej listy nie ma jeszcze w telefonie');
    }
    if (this.undoable && this.toasts.current()?.action === this.undoable.action) {
      this.toasts.dismiss();
    }
  }

  protected goHome(): void {
    this.left = true;
    this.upNavigation.up('/');
  }

  private leaveWith(message: string): void {
    if (!this.left) {
      this.toasts.show(message);
      this.goHome();
    }
  }

  private leaveGone(): void {
    this.leaveWith('Lista nie jest już dostępna');
  }

  protected tick(itemId: number, done: boolean): void {
    this.sync.tick(this.id, itemId, done);
  }

  /** Keeps what is typed and asks, once typing pauses, what the fragment being typed would become. */
  protected typed(text: string): void {
    this.draft.set(text);
    clearTimeout(this.previewTimer);
    const fragment = lastFragment(text);
    if (fragment.length < 2) {
      this.preview.set(null);
      return;
    }
    const known = this.previews.get(previewKey(fragment));
    if (known) {
      this.preview.set(known);
      return;
    }
    this.previewTimer = setTimeout(() => void this.askPreview(fragment), PREVIEW_DEBOUNCE_MS);
  }

  /** Another category gives the same text another duplicate, so what was asked before no longer holds. */
  protected pickCategory(category: string | null): void {
    this.category.set(category);
    this.previews.clear();
    this.preview.set(null);
    this.typed(this.draft());
  }

  private async askPreview(fragment: string): Promise<void> {
    const category = this.category();
    try {
      const preview = await this.items.preview(this.id, fragment, category ?? undefined);
      if (category !== this.category()) {
        return;
      }
      this.previews.set(previewKey(fragment), preview);
      if (previewKey(lastFragment(this.draft())) === previewKey(fragment)) {
        this.preview.set(preview);
      }
    } catch {
      // The hint is a nicety: without an answer the field works as before.
    }
  }

  /** Adds what is typed: the rows show at once, and the backend's answer replaces them. */
  protected async add(text: string): Promise<void> {
    const list = this.list();
    const lines = splitDraft(text);
    if (!list || lines.length === 0) {
      return;
    }
    const options = this.options();
    this.draft.set('');
    this.preview.set(null);
    clearTimeout(this.previewTimer);
    this.pending.update((count) => count + 1);
    const optimistic = withAdded(list, lines, this.previews, options, this.nextTempId);
    this.nextTempId -= lines.length;
    this.list.set(optimistic.list);
    this.showFlash(optimistic.flash);
    this.revealFlash();
    try {
      const result = await this.items.add(this.id, lines, options);
      if (
        this.info().guesses &&
        options.autoCategories &&
        leftInOther(result.items, result.added)
      ) {
        this.watchUntil = Date.now() + CATEGORIZING_WATCH_MS;
      }
      this.showFlash(new Set([...result.added, ...result.merged.map((item) => item.id)]));
      // A merge may have tinted a row elsewhere on the list.
      this.revealFlash();
      this.toasts.show(addToast(result));
    } catch (error) {
      this.list.update((current) =>
        current ? withoutAdded(current, list, optimistic.flash) : current,
      );
      // Ahead of what was typed meanwhile, so neither is lost.
      this.draft.update((typed) => (typed.trim() ? `${text}, ${typed}` : text));
      this.toasts.show(problemMessage(error, 'Nie udało się dodać.'));
    } finally {
      this.pending.update((count) => count - 1);
    }
  }

  /** Deletes the item at once and offers to bring it back for a few seconds. */
  protected async remove(item: Item): Promise<void> {
    const list = this.list();
    if (!list) {
      return;
    }
    const snapshot: ItemSnapshot = {
      content: item.content,
      category: item.category,
      done: item.done,
    };
    this.pending.update((count) => count + 1);
    this.list.set(withoutItem(list, item.id));
    const deletion: Deletion = { request: this.items.remove(this.id, item.id), snapshot };
    this.offerUndo(deletion);
    try {
      await deletion.request;
    } catch (error) {
      this.list.update((current) => (current ? withRestored(current, list, item) : current));
      this.toasts.show(problemMessage(error, 'Nie udało się usunąć.'));
    } finally {
      this.pending.update((count) => count - 1);
    }
  }

  /**
   * Shows the toast with "Cofnij" for a delete. While the toast of earlier deletes still shows, the new one joins them:
   * one toast counts them all, and "Cofnij" brings them all back.
   */
  private offerUndo(deletion: Deletion): void {
    const earlier =
      this.undoable && this.toasts.current()?.action === this.undoable.action
        ? this.undoable.deletions
        : [];
    const deletions = [...earlier, deletion];
    const count = deletions.length;
    this.showUndo(
      count === 1
        ? `Usunięto „${deletion.snapshot.content}”`
        : `Usunięto ${count} ${plural(count, 'pozycję', 'pozycje', 'pozycji')}`,
      deletions,
    );
  }

  private showUndo(message: string, deletions: Deletion[]): void {
    const action: ToastAction = {
      label: 'Cofnij',
      run: () => {
        this.undoable = null;
        void this.undo(deletions);
      },
    };
    this.undoable = { action, deletions };
    this.toasts.show(message, { action, durationMs: UNDO_MS });
  }

  /**
   * Brings deleted items back, each once its delete went through, with their category and state. When the list has no
   * room for them (409), "Cofnij" stays on offer for those not back yet, to try again after making some.
   */
  private async undo(deletions: Deletion[]): Promise<void> {
    this.pending.update((count) => count + 1);
    let back = 0;
    try {
      for (const { request, snapshot } of deletions) {
        try {
          await request;
        } catch {
          // The delete failed and the row is back already: nothing to undo.
          back++;
          continue;
        }
        await this.items.restore(this.id, snapshot);
        back++;
      }
    } catch (error) {
      const message = problemMessage(error, 'Nie udało się przywrócić pozycji.');
      if (error instanceof HttpErrorResponse && error.status === 409 && !this.left) {
        this.showUndo(message, deletions.slice(back));
      } else {
        this.toasts.show(message);
      }
    } finally {
      this.pending.update((count) => count - 1);
    }
  }

  private options(): AddOptions {
    return {
      merge: this.settings.merge(),
      autoCategories: this.settings.autoCategories(),
      category: this.category() ?? undefined,
    };
  }

  /**
   * Stores what the item sheet asked for and closes the sheet once it went through. Another category is remembered
   * by the backend for the pair, which the toast of the design says.
   */
  protected async edit(item: Item, change: ItemEdit): Promise<void> {
    await this.whileBusy('Nie udało się zapisać zmiany.', async () => {
      let next: NoteItems;
      try {
        next = await this.items.edit(this.id, item.id, change.content, change.category);
      } catch (error) {
        if (isGone(error)) {
          // The partner deleted it meanwhile; a list that is gone altogether is left by the next poll.
          this.list.update((current) => (current ? withoutItem(current, item.id) : current));
          this.closeGoneSheet();
          return;
        }
        throw error;
      }
      this.picked.set(null);
      this.showFlash(new Set([item.id]));
      if (change.category !== item.category) {
        const category = next.categories.find((candidate) => candidate.id === change.category);
        this.toasts.show(`Przeniesiono do „${category?.name ?? change.category}” · zapamiętam`);
      }
    });
  }

  protected async rename(name: string): Promise<void> {
    await this.whileBusy('Nie udało się zmienić nazwy.', async () => {
      await this.notes.rename(this.id, name);
      this.menu.set(false);
    });
  }

  protected async clearList(): Promise<void> {
    await this.whileBusy('Nie udało się wyczyścić listy.', async () => {
      await this.items.clear(this.id);
      this.menu.set(false);
      this.toasts.show('Wyczyszczono listę');
    });
  }

  protected async deleteList(): Promise<void> {
    const name = this.list()?.note.name ?? '';
    await this.whileBusy('Nie udało się usunąć listy.', async () => {
      await this.notes.remove(this.id);
      this.menu.set(false);
      this.toasts.show(`Usunięto „${name}”`);
      this.goHome();
    });
  }

  /**
   * Runs a request of an open sheet: one at a time, with polling held off, and a toast with the backend's reason when
   * it fails, leaving the sheet open to try again.
   */
  private async whileBusy(fallback: string, request: () => Promise<void>): Promise<void> {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.pending.update((count) => count + 1);
    try {
      await request();
    } catch (error) {
      this.toasts.show(problemMessage(error, fallback));
    } finally {
      this.pending.update((count) => count - 1);
      this.busy.set(false);
    }
  }

  /** Opens the share sheet and asks again who the partner is: they may have linked while the list was open. */
  protected openSharing(): void {
    this.sharing.set(true);
    this.items.load(this.id).catch(() => undefined);
  }

  protected async share(shared: boolean): Promise<void> {
    if (this.pending() > 0) {
      return;
    }
    this.pending.update((count) => count + 1);
    try {
      const note = await this.items.share(this.id, shared);
      if (!note.owned && !note.shared) {
        // The partner left the list: it is no longer theirs to see.
        this.sharing.set(false);
        this.goHome();
      }
    } catch (error) {
      this.toasts.show(problemMessage(error, 'Nie udało się zmienić udostępniania.'));
    } finally {
      this.pending.update((count) => count - 1);
    }
  }

  /**
   * Asks whether the partner changed the open shared list, or Gemini moved what an add left in "Inne", while the app is
   * in the foreground.
   */
  private async poll(): Promise<void> {
    const before = this.stored();
    const watched = before?.note.shared || Date.now() < this.watchUntil;
    const asleep = this.paused || document.hidden || this.opening;
    // Without network `SyncService` tries again, and its first success refreshes the list here.
    const closed = this.offline() || this.connection.resting();
    if (!watched || asleep || closed || this.pending() > 0) {
      return;
    }
    try {
      await this.sync.flush();
      await this.items.load(this.id);
      if (this.stored() !== before) {
        void this.notes.visit(this.id).catch(() => undefined);
      }
    } catch (error) {
      if (isGone(error)) {
        this.leaveGone();
      }
      // Anything else, such as no network, waits for the next poll without a toast every few seconds.
    }
  }

  /**
   * Follows a new state from the backend, whoever asked for it: tints what is not as it was shown (the partner's
   * changes; mine were shown before), closes the sheet of an item that is gone and leaves a list that is.
   */
  private arrived(now: { stored: NoteItems | null; view: NoteItems | null }): void {
    const before = this.previous;
    this.previous = now;
    if (!before?.stored || before.stored === now.stored) {
      return;
    }
    if (!now.stored || !now.view) {
      // Signing out empties the store too, and the login screen comes next.
      if (this.store.owner() !== null) {
        this.leaveGone();
      }
      return;
    }
    // A duplicate or a category asked for before may no longer hold.
    this.previews.clear();
    const picked = this.picked();
    if (picked && !allItems(now.view).some((item) => item.id === picked.id)) {
      this.closeGoneSheet();
    }
    if (before.view && !this.opening) {
      this.showFlash(changedIds(before.view, now.view));
    }
  }

  /** Closes the sheet of an item that is no longer on the list. */
  private closeGoneSheet(): void {
    this.picked.set(null);
    this.toasts.show('Pozycja została usunięta');
  }

  /** Tints the rows, next to those still tinted. */
  private showFlash(ids: Set<number>): void {
    if (ids.size === 0) {
      return;
    }
    clearTimeout(this.flashTimer);
    this.flashed.update((flashed) => new Set([...flashed, ...ids]));
    this.flashTimer = setTimeout(() => this.flashed.set(new Set()), FLASH_MS);
  }

  /**
   * Once the tinted rows are drawn, scrolls the list just enough to show the first of them: what was just added may
   * land in a group below the fold or under the field. Without animation when the system asks for less motion.
   */
  private revealFlash(): void {
    afterNextRender(
      () => {
        const row = this.host.nativeElement.querySelector('app-item-row.flash');
        // Optional: jsdom has no scrolling.
        row?.scrollIntoView?.({
          block: 'nearest',
          behavior: prefersReducedMotion() ? 'auto' : 'smooth',
        });
      },
      { injector: this.injector },
    );
  }
}

function isGone(error: unknown): boolean {
  return error instanceof HttpErrorResponse && error.status === 404;
}

/** Whether any of the items just added ended up in "Inne". */
function leftInOther(list: NoteItems, added: number[]): boolean {
  const ids = new Set(added);
  return allItems(list).some((item) => ids.has(item.id) && item.category === OTHER);
}
