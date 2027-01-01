import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { avatarOf } from '../account/account.service';
import { OfflineStore } from '../offline/offline-store';
import { AvatarKind } from '../ui/avatar';
import { withDigest, withUnsent } from './note-groups';

/** Shopping or packing, as the backend spells it. */
export type NoteType = 'SHOPPING' | 'PACKING' | 'TRAVEL' | 'ENTERTAINMENT' | 'OTHER';

/** A list as the person sees it. */
export interface Note {
  id: number;
  name: string;
  type: NoteType;
  shared: boolean;
  /** Whether the person is the owner, the only one who may delete it. */
  owned: boolean;
}

/** Someone next to a list: the owner, and the partner while it is shared. */
export interface NotePerson {
  name: string;
  avatar: AvatarKind;
  viewer: boolean;
}

/** A row of the home screen. */
export interface NoteSummary extends Note {
  /** Whether the partner changed an item since the person last opened the list. */
  changed: boolean;
  people: NotePerson[];
  itemCount: number;
  openCount: number;
  /** The first three open items. */
  preview: string[];
  /** Every item, for the search. */
  contents: string[];
}

type ApiSummary = Omit<NoteSummary, 'people'> & {
  people: { name: string; avatar: string; viewer: boolean }[];
};

/** The lists of the logged-in person behind `/api/notes`. */
@Injectable({ providedIn: 'root' })
export class NotesService {
  private readonly http = inject(HttpClient);
  private readonly url = `${environment.apiUrl}/api/notes`;
  private readonly store = inject(OfflineStore);

  /** The summaries as last loaded, with the ticks not sent yet counted in; `null` before the first load. */
  readonly summaries = computed(() => {
    const summaries = this.store.summaries();
    const unsent = this.store.unsent();
    if (!summaries || unsent.size === 0) {
      return summaries;
    }
    const ticked = new Set([...unsent.values()].map((tick) => tick.noteId));
    return summaries.map((summary) => {
      const list = ticked.has(summary.id) ? this.store.lists().get(summary.id) : undefined;
      return list ? withDigest(summary, withUnsent(list, unsent)) : summary;
    });
  });

  /**
   * Loads the summaries. Answers with each one as text by list id, to tell whether a list changed since, or `null`
   * when the answer was dropped, because the lists were changed here while it was on its way.
   */
  async load(): Promise<ReadonlyMap<number, string> | null> {
    const generation = this.store.notesGeneration;
    const summaries = await firstValueFrom(this.http.get<ApiSummary[]>(this.url));
    const stored = this.store.putSummaries(
      summaries.map((summary) => ({
        ...summary,
        people: summary.people.map((person) => ({ ...person, avatar: avatarOf(person.avatar) })),
      })),
      generation,
    );
    return stored
      ? new Map(summaries.map((summary) => [summary.id, JSON.stringify(summary)]))
      : null;
  }

  /** Creates a list; without a name the backend gives it "Nowe zakupy" or "Nowy wyjazd". */
  async create(type: NoteType, name: string): Promise<Note> {
    const note = await firstValueFrom(this.http.post<Note>(this.url, { type, name: name.trim() }));
    this.store.putNote(note);
    return note;
  }

  /** Gives the list a new name, trimmed; the backend says why when it refuses. */
  rename(noteId: number, name: string): Promise<Note> {
    return this.store.change(noteId, async () => {
      const note = await firstValueFrom(
        this.http.patch<Note>(`${this.url}/${noteId}`, { name: name.trim() }),
      );
      this.store.putNote(note);
      return note;
    });
  }

  /** Deletes the list for both people; only the owner may. */
  async remove(noteId: number): Promise<void> {
    await firstValueFrom(this.http.delete<void>(`${this.url}/${noteId}`));
    this.store.removeList(noteId);
  }

  /** Records that the person has seen the list, which clears its change badge. */
  async visit(noteId: number): Promise<void> {
    await firstValueFrom(this.http.post<void>(`${this.url}/${noteId}/visits`, null));
    this.store.markSeen(noteId);
  }
}
