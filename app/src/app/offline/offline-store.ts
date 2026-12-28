import { Injectable, signal } from '@angular/core';
import { NoteItems } from '../notes/items.service';
import { withDigest } from '../notes/note-groups';
import { Note, NoteSummary } from '../notes/notes.service';
import { CategoryOrder } from '../settings/category-orders.service';
import { readData, removeData, writeData } from '../storage/data-storage';

/** The state an item was ticked to on this phone and the backend has not confirmed; only the last one per item. */
export interface UnsentTick {
  noteId: number;
  itemId: number;
  done: boolean;
}

/** Raised with every change of the stored shape; what an older app stored is then dropped, see {@link OfflineStore}. */
export const STORE_FORMAT = 1;
export const SNAPSHOT_KEY = 'capypad.offline.snapshot';
export const UNSENT_KEY = 'capypad.offline.unsent';
/** How far the stored time of the state may fall behind while nothing else is written: the bar shows minutes. */
const SAVED_AT_STEP_MS = 60_000;

interface Stored {
  format: number;
  /** The Google `sub` of the person it belongs to. */
  owner: string;
}

interface Snapshot extends Stored {
  savedAt: number | null;
  summaries: NoteSummary[] | null;
  lists: NoteItems[];
  orders: CategoryOrder[] | null;
}

interface Unsent extends Stored {
  ticks: UnsentTick[];
}

/**
 * What the phone knows without network: the lists of one person as the backend last sent them, the category orders and
 * the ticks still to be sent. Screens read the signals; every change is also written to the phone (`data-storage`),
 * so it survives closing the app. The optimistic rows of a screen never get here: apart from the ticks, it holds only answers of the
 * backend.
 *
 * It opens for one person and ignores what is stored for anyone else or in another format. Two keys, because they
 * differ in worth: the snapshot can be loaded again, the unsent ticks cannot.
 */
@Injectable({ providedIn: 'root' })
export class OfflineStore {
  private readonly person = signal<string | null>(null);
  private readonly storedSummaries = signal<NoteSummary[] | null>(null);
  private readonly storedLists = signal<ReadonlyMap<number, NoteItems>>(new Map());
  private readonly storedOrders = signal<CategoryOrder[] | null>(null);
  private readonly ticks = signal<ReadonlyMap<number, UnsentTick>>(new Map());
  private readonly confirmedAt = signal<number | null>(null);

  /** Whose data this is, `null` while signed out; nothing is kept then. */
  readonly owner = this.person.asReadonly();
  readonly summaries = this.storedSummaries.asReadonly();
  /** The lists with their items, by list id. */
  readonly lists = this.storedLists.asReadonly();
  readonly orders = this.storedOrders.asReadonly();
  /** The unsent ticks by item id, the oldest first. */
  readonly unsent = this.ticks.asReadonly();
  /** When everything here was last known to be what the backend has. */
  readonly savedAt = this.confirmedAt.asReadonly();

  /** Changes of mine on their way, by list id. */
  private readonly changing = new Map<number, number>();
  /** Moves with every change of a list and every state stored for it, by list id. */
  private readonly generations = new Map<number, number>();
  /** Moves whenever a list is created, renamed, shared or gone. */
  private noteGeneration = 0;

  private readonly dirty = new Set<string>();
  private writing: Promise<void> | null = null;
  /** The time of the state as last written. */
  private writtenSavedAt = 0;

  /** Reads what is stored for the person; what belongs to someone else, or cannot be read, is overwritten. */
  async open(owner: string): Promise<void> {
    await this.writing;
    const [snapshot, unsent] = await Promise.all([
      readStored<Snapshot>(SNAPSHOT_KEY, owner, isSnapshot),
      readStored<Unsent>(UNSENT_KEY, owner, isUnsent),
    ]);
    this.person.set(owner);
    this.storedSummaries.set(snapshot?.summaries ?? null);
    this.storedLists.set(new Map(snapshot?.lists.map((list) => [list.note.id, list])));
    this.storedOrders.set(snapshot?.orders ?? null);
    this.confirmedAt.set(snapshot?.savedAt ?? null);
    this.ticks.set(new Map(unsent?.ticks.map((tick) => [tick.itemId, tick])));
    if (!snapshot || !unsent) {
      await this.save(SNAPSHOT_KEY, UNSENT_KEY);
    }
  }

  /** Forgets everything, in memory at once and then on the phone. */
  async erase(): Promise<void> {
    this.person.set(null);
    this.storedSummaries.set(null);
    this.storedLists.set(new Map());
    this.storedOrders.set(null);
    this.confirmedAt.set(null);
    this.ticks.set(new Map());
    await this.save(SNAPSHOT_KEY, UNSENT_KEY);
  }

  /** Remembers the state the person ticked the item to, in place of an earlier one not sent yet. */
  tick(tick: UnsentTick): void {
    if (this.person() === null) {
      return;
    }
    this.ticks.update((ticks) => new Map(ticks).set(tick.itemId, tick));
    void this.save(UNSENT_KEY);
  }

  /** Forgets a tick that needs no more sending, unless the person ticked the item again meanwhile. */
  settle(tick: UnsentTick): void {
    if (this.ticks().get(tick.itemId) === tick) {
      this.keepTicks((other) => other !== tick);
    }
  }

  /** The state of the list a request about to be sent will be compared with, for {@link putLoaded}. */
  generation(noteId: number): number {
    return this.generations.get(noteId) ?? 0;
  }

  /** The same for the set of lists, for {@link putSummaries}. */
  get notesGeneration(): number {
    return this.noteGeneration;
  }

  /** Runs a request that changes the list; a list loaded while it is on its way may be older than the change. */
  async change<T>(noteId: number, request: () => Promise<T>): Promise<T> {
    this.touch(noteId);
    this.changing.set(noteId, (this.changing.get(noteId) ?? 0) + 1);
    try {
      return await request();
    } finally {
      this.changing.set(noteId, (this.changing.get(noteId) ?? 1) - 1);
      this.touch(noteId);
    }
  }

  /**
   * Stores a list that was asked for at `generation`; `false` when it was dropped, because the list was changed or
   * stored since and the answer may be older.
   */
  putLoaded(list: NoteItems, generation: number): boolean {
    const id = list.note.id;
    if (this.generation(id) !== generation || (this.changing.get(id) ?? 0) > 0) {
      return false;
    }
    this.store(list);
    return true;
  }

  /**
   * Stores the backend's answer to a change of mine, unless a newer one is stored: answers may come back in another
   * order than their requests went out.
   */
  putAnswer(list: NoteItems): void {
    const current = this.storedLists().get(list.note.id);
    if (!current || versionNumber(list.version) >= versionNumber(current.version)) {
      this.store(list);
    }
  }

  /**
   * Stores the rows of the home screen asked for at `generation` and forgets the lists that are not among them; `false`
   * when it was dropped, because a list was created, renamed, shared or deleted since.
   */
  putSummaries(summaries: NoteSummary[], generation: number): boolean {
    if (this.person() === null || generation !== this.noteGeneration) {
      return false;
    }
    const reachable = new Set(summaries.map((summary) => summary.id));
    const changed = JSON.stringify(summaries) !== JSON.stringify(this.storedSummaries());
    this.storedSummaries.set(summaries);
    for (const id of this.storedLists().keys()) {
      if (!reachable.has(id)) {
        this.drop(id);
      }
    }
    if (changed) {
      void this.save(SNAPSHOT_KEY);
    }
    return true;
  }

  /** Stores a new name or sharing of a list, or the fact that there is a new one. */
  putNote(note: Note): void {
    this.noteGeneration++;
    const list = this.storedLists().get(note.id);
    if (list) {
      this.store({ ...list, note });
    }
  }

  /** The person opened the list: the partner's changes are seen. */
  markSeen(noteId: number): void {
    if (this.storedSummaries()?.some((summary) => summary.id === noteId && summary.changed)) {
      this.updateSummary(noteId, (summary) => ({ ...summary, changed: false }));
      void this.save(SNAPSHOT_KEY);
    }
  }

  /** Forgets a list that was deleted or is no longer shared, with its unsent ticks. */
  removeList(noteId: number): void {
    this.noteGeneration++;
    this.storedSummaries.update(
      (summaries) => summaries?.filter((summary) => summary.id !== noteId) ?? null,
    );
    this.drop(noteId);
    void this.save(SNAPSHOT_KEY);
  }

  putOrders(orders: CategoryOrder[]): void {
    if (this.person() === null) {
      return;
    }
    this.storedOrders.set(orders);
    void this.save(SNAPSHOT_KEY);
  }

  /** Everything here is what the backend had at `now`. */
  confirm(now: number): void {
    if (this.person() === null) {
      return;
    }
    this.confirmedAt.set(now);
    if (now - this.writtenSavedAt >= SAVED_AT_STEP_MS) {
      void this.save(SNAPSHOT_KEY);
    }
  }

  private store(list: NoteItems): void {
    if (this.person() === null) {
      return;
    }
    this.touch(list.note.id);
    this.storedLists.update((lists) => new Map(lists).set(list.note.id, list));
    this.updateSummary(list.note.id, (summary) => withDigest(summary, list));
    void this.save(SNAPSHOT_KEY);
  }

  private updateSummary(noteId: number, change: (summary: NoteSummary) => NoteSummary): void {
    this.storedSummaries.update(
      (summaries) =>
        summaries?.map((summary) => (summary.id === noteId ? change(summary) : summary)) ?? null,
    );
  }

  private drop(noteId: number): void {
    this.touch(noteId);
    this.storedLists.update((lists) => new Map([...lists].filter(([id]) => id !== noteId)));
    if ([...this.ticks().values()].some((tick) => tick.noteId === noteId)) {
      this.keepTicks((tick) => tick.noteId !== noteId);
    }
  }

  private keepTicks(keep: (tick: UnsentTick) => boolean): void {
    this.ticks.update((ticks) => new Map([...ticks].filter(([, tick]) => keep(tick))));
    void this.save(UNSENT_KEY);
  }

  private touch(noteId: number): void {
    this.generations.set(noteId, this.generation(noteId) + 1);
  }

  /** Writes the keys one after another, each as it is by then, so a quick series of changes ends in one write. */
  private save(...keys: string[]): Promise<void> {
    keys.forEach((key) => this.dirty.add(key));
    this.writing ??= this.write();
    return this.writing;
  }

  private async write(): Promise<void> {
    // A key made dirty again meanwhile rejoins the set and this loop.
    for (const key of this.dirty) {
      this.dirty.delete(key);
      const value = this.valueOf(key);
      try {
        await (value ? writeData(key, value) : removeData(key));
      } catch {
        // A full phone: the app goes on from memory, and the next change tries again.
      }
    }
    this.writing = null;
  }

  private valueOf(key: string): string | null {
    const owner = this.person();
    if (owner === null) {
      return null;
    }
    const stored: Stored = { format: STORE_FORMAT, owner };
    if (key === UNSENT_KEY) {
      return JSON.stringify({ ...stored, ticks: [...this.ticks().values()] } satisfies Unsent);
    }
    this.writtenSavedAt = this.confirmedAt() ?? 0;
    return JSON.stringify({
      ...stored,
      savedAt: this.confirmedAt(),
      summaries: this.storedSummaries(),
      lists: [...this.storedLists().values()],
      orders: this.storedOrders(),
    } satisfies Snapshot);
  }
}

function isSnapshot({ lists, summaries, orders }: Snapshot): boolean {
  return (
    Array.isArray(lists) &&
    lists.every((list) => typeof list?.note?.id === 'number' && Array.isArray(list.groups)) &&
    (summaries === null || Array.isArray(summaries)) &&
    (orders === null || Array.isArray(orders))
  );
}

function isUnsent({ ticks }: Unsent): boolean {
  return (
    Array.isArray(ticks) &&
    ticks.every((tick) => typeof tick?.itemId === 'number' && typeof tick.noteId === 'number')
  );
}

/** The stored value, or `null` when it is missing, damaged, in another format or someone else's. */
async function readStored<T extends Stored>(
  key: string,
  owner: string,
  valid: (stored: T) => boolean,
): Promise<T | null> {
  try {
    const stored = JSON.parse((await readData(key)) ?? 'null') as T | null;
    return stored?.format === STORE_FORMAT && stored.owner === owner && valid(stored)
      ? stored
      : null;
  } catch {
    return null;
  }
}

/** The list's own version, ahead of the fingerprint of the category order in `1-a3f`. */
function versionNumber(version: string): number {
  return Number.parseInt(version, 10) || 0;
}
