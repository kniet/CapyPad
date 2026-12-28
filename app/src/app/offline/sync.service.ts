import { HttpErrorResponse } from '@angular/common/http';
import { computed, DestroyRef, effect, inject, Injectable, signal, untracked } from '@angular/core';
import { ItemsService } from '../notes/items.service';
import { NotesService } from '../notes/notes.service';
import { CategoryOrdersService } from '../settings/category-orders.service';
import { AppResumeService } from '../ui/app-resume.service';
import { problemMessage } from '../ui/problem';
import { ToastService } from '../ui/toast.service';
import { ConnectionService, isOffline } from './connection.service';
import { OfflineStore, UnsentTick } from './offline-store';

/** How often the service looks whether there is something to do; without network, how often it tries again. */
export const HEARTBEAT_MS = 5000;
/** How often the lists are refreshed when no screen asks for them. */
export const REFRESH_MS = 60_000;
/** How often every list is asked for, not only those whose row on the home screen changed. */
export const FULL_REFRESH_MS = 5 * 60_000;
/** The first wait after the backend failed on a tick; it doubles up to {@link MAX_RETRY_MS}. */
export const RETRY_MS = 5000;
export const MAX_RETRY_MS = 5 * 60_000;

/**
 * Keeps `OfflineStore` and the backend together while the app is in the foreground: sends the ticks, then loads what
 * changed. Without network the same round, tried every few seconds, notices that the network is back.
 *
 * Refreshing costs one request, `GET /api/notes`: a list is asked for only when its row there, or the category order,
 * differs from when it was last loaded. The row does not show everything (a new category of an item), so every few
 * minutes, after a break in the connection, and when asked to (`refreshAll`), all lists are asked for with their versions, mostly answered by 304.
 */
@Injectable({ providedIn: 'root' })
export class SyncService {
  private readonly items = inject(ItemsService);
  private readonly notes = inject(NotesService);
  private readonly orders = inject(CategoryOrdersService);
  private readonly store = inject(OfflineStore);
  private readonly connection = inject(ConnectionService);
  private readonly resume = inject(AppResumeService);
  private readonly toasts = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);

  private readonly stuck = signal(false);
  /** Whether unsent ticks have to wait, so they are worth a mark; otherwise they are gone in a moment. */
  readonly waiting = computed(() => this.connection.offline() || this.stuck());

  private flushing: Promise<boolean> | null = null;
  private syncing: Promise<void> | null = null;
  private paused = false;
  private syncedAt = 0;
  private fullAt = -Infinity;
  /** Counts the calls of {@link refreshAll}, and up to which of them all lists were loaded. */
  private fullAsked = 0;
  private fullAnswered = 0;
  /** What the row of each list looked like when the list was last loaded. */
  private readonly seen = new Map<number, string>();
  private seenOwner: string | null = null;
  /** The ticks the backend failed on, with when to try again. */
  private readonly retries = new WeakMap<UnsentTick, { wait: number; at: number }>();

  constructor() {
    effect(() => {
      if (!this.connection.offline() && this.store.owner() !== null) {
        untracked(() => {
          if (this.connection.lostAt >= this.fullAt && this.connection.lostAt > 0) {
            this.syncQuietly();
          }
        });
      }
    });
  }

  /** Starts the rounds. Called once, when the app starts. */
  start(): void {
    this.resume.onPause(() => (this.paused = true));
    this.resume.onResume(() => {
      this.paused = false;
      this.syncQuietly();
    });
    // Only hints that it is worth looking now; the request decides.
    const look = () => this.syncQuietly();
    window.addEventListener('online', look);
    window.addEventListener('offline', look);
    const timer = setInterval(() => this.beat(), HEARTBEAT_MS);
    this.destroyRef.onDestroy(() => {
      window.removeEventListener('online', look);
      window.removeEventListener('offline', look);
      clearInterval(timer);
    });
  }

  /** Ticks the item off or back on: kept on the phone at once and sent as soon as the backend can be reached. */
  tick(noteId: number, itemId: number, done: boolean): void {
    this.store.tick({ noteId, itemId, done });
    void this.flush();
  }

  /**
   * Sends the unsent ticks one after another, those made meanwhile included; `false` when it had to stop, because the
   * backend was not reached or asked for a pause. `force` also tries the ticks the backend has just failed on.
   */
  flush(force = false): Promise<boolean> {
    if (force && this.flushing) {
      return this.flushing.then(() => this.flush(true));
    }
    this.flushing ??= this.send(force).then((done) => {
      this.flushing = null;
      this.stuck.set(this.store.unsent().size > 0);
      return done;
    });
    return this.flushing;
  }

  /** Sends the ticks and then refreshes the lists; one round at a time, a second caller waits for the same one. */
  sync(): Promise<void> {
    this.syncing ??= this.round().finally(() => {
      this.syncing = null;
      this.syncedAt = Date.now();
    });
    return this.syncing;
  }

  /**
   * Loads every list again after a change they all show, such as a new avatar or partner, which moves no row of the
   * home screen. A round under way may have asked before the change, so another one follows it. Never rejects: what
   * fails now is made up for by the next round.
   */
  async refreshAll(): Promise<void> {
    this.fullAsked++;
    await this.syncing?.catch(() => undefined);
    await this.sync().catch(() => undefined);
  }

  private syncQuietly(): void {
    if (this.store.owner() !== null) {
      this.sync().catch(() => undefined);
    }
  }

  private beat(): void {
    if (this.paused || document.hidden || this.connection.resting()) {
      return;
    }
    if (this.connection.offline() || Date.now() - this.syncedAt >= REFRESH_MS) {
      this.syncQuietly();
    } else if (this.store.unsent().size > 0) {
      void this.flush();
    }
  }

  private async send(force: boolean): Promise<boolean> {
    const tried = new Set<UnsentTick>();
    for (;;) {
      const tick = [...this.store.unsent().values()].find(
        (candidate) =>
          !tried.has(candidate) && (force || (this.retries.get(candidate)?.at ?? 0) <= Date.now()),
      );
      if (!tick) {
        return true;
      }
      if (this.connection.resting()) {
        return false;
      }
      tried.add(tick);
      try {
        await this.items.setDone(tick.noteId, tick.itemId, tick.done);
        this.store.settle(tick);
      } catch (error) {
        if (stops(error)) {
          return false;
        }
        this.handleRefusal(tick, error);
      }
    }
  }

  /** Decides about a tick the backend answered with an error: a passing one keeps it, a final one forgets it. */
  private handleRefusal(tick: UnsentTick, error: unknown): void {
    const status = error instanceof HttpErrorResponse ? error.status : 500;
    if (status >= 500 || status === 408 || status === 425) {
      const wait = Math.min((this.retries.get(tick)?.wait ?? RETRY_MS / 2) * 2, MAX_RETRY_MS);
      this.retries.set(tick, { wait, at: Date.now() + wait });
      return;
    }
    this.store.settle(tick);
    // 404: the partner deleted the item or the list, so there is nothing left to tick.
    if (status !== 404) {
      this.toasts.show(problemMessage(error, 'Nie udało się zapisać zmiany.'));
    }
  }

  private async round(): Promise<void> {
    const startedAt = Date.now();
    const asked = this.fullAsked;
    if (this.connection.resting() || !(await this.flush())) {
      return;
    }
    if (this.seenOwner !== this.store.owner()) {
      this.seenOwner = this.store.owner();
      this.seen.clear();
      this.fullAt = -Infinity;
    }
    const rows = await this.notes.load();
    if (!rows) {
      return;
    }
    const full =
      startedAt - this.fullAt >= FULL_REFRESH_MS ||
      this.connection.lostAt >= this.fullAt ||
      asked > this.fullAnswered;
    let complete = true;
    if (full) {
      complete = await this.attempt(async () => {
        await this.orders.load();
        return true;
      });
    }
    const order = JSON.stringify(
      this.store.orders()?.map(({ categories }) => categories.map((category) => category.id)),
    );
    for (const [noteId, row] of rows) {
      const state = row + order;
      if (!full && this.seen.get(noteId) === state) {
        continue;
      }
      if (await this.attempt(() => this.items.load(noteId))) {
        this.seen.set(noteId, state);
      } else {
        this.seen.delete(noteId);
        complete = false;
      }
    }
    if (full) {
      this.fullAt = Date.now();
      this.fullAnswered = asked;
    }
    if (complete) {
      this.store.confirm(Date.now());
    }
  }

  /** One request of a round: a failure of its own leaves the rest of the round, anything wider ends it. */
  private async attempt(request: () => Promise<boolean>): Promise<boolean> {
    try {
      return await request();
    } catch (error) {
      if (stops(error)) {
        throw error;
      }
      // A list that is gone is no gap: `ItemsService.load` has forgotten it.
      return error instanceof HttpErrorResponse && error.status === 404;
    }
  }
}

/** Whether the next request would fail the same way: no connection, a session that ended, or too many requests. */
function stops(error: unknown): boolean {
  return (
    isOffline(error) ||
    (error instanceof HttpErrorResponse && (error.status === 401 || error.status === 429))
  );
}
