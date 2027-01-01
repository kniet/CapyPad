import { HttpClient, HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom, Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { avatarOf } from '../account/account.service';
import { OfflineStore } from '../offline/offline-store';
import { Note, NotePerson } from './notes.service';

/** A category of the list's type, in the pair's order; `hue` is `null` for the grey "Inne". */
export interface Category {
  id: string;
  name: string;
  hue: number | null;
}

/** Someone who can reach the list: the owner, and the owner's partner. */
export interface ListPerson extends NotePerson {
  owner: boolean;
}

export interface Item {
  id: number;
  content: string;
  category: string;
  done: boolean;
  /** Whoever wrote the current content; `null` for a former partner. */
  author: NotePerson | null;
  edited: boolean;
}

export interface ItemGroup {
  category: string;
  items: Item[];
}

/** A list with its items as the backend groups them, in the pair's category order. */
export interface NoteItems {
  note: Note;
  /** What `If-None-Match` sends back to learn whether anything changed. */
  version: string;
  people: ListPerson[];
  groups: ItemGroup[];
  categories: Category[];
}

/** An item a line of an add was merged into; `restored` when the merge brought it back from the ticked ones. */
export interface MergedItem {
  id: number;
  content: string;
  restored: boolean;
}

/** What an add did: the list as it is now, the items it stored and the items lines were merged into. */
export interface AddResult {
  items: NoteItems;
  added: number[];
  merged: MergedItem[];
}

/** What adding one line would do: its category by the rule, and the item it would merge into. */
export interface ItemPreview {
  category: string;
  duplicate: { id: number; content: string; done: boolean } | null;
}

/** What an item held when it was deleted, to bring it back. */
export interface ItemSnapshot {
  content: string;
  category: string;
  done: boolean;
}

interface ApiPerson {
  name: string;
  avatar: string;
  viewer: boolean;
}

type ApiNoteItems = Omit<NoteItems, 'people' | 'groups'> & {
  people: (ApiPerson & { owner: boolean })[];
  groups: { category: string; items: (Omit<Item, 'author'> & { author: ApiPerson | null })[] }[];
};

function personOf<T extends ApiPerson>(person: T): T & NotePerson {
  return { ...person, avatar: avatarOf(person.avatar) };
}

function noteItemsOf(api: ApiNoteItems): NoteItems {
  return {
    ...api,
    people: api.people.map(personOf),
    groups: api.groups.map((group) => ({
      category: group.category,
      items: group.items.map((item) => ({
        ...item,
        author: item.author ? personOf(item.author) : null,
      })),
    })),
  };
}

/**
 * The items of one list behind `/api/notes/{noteId}/items`, and its sharing switch. Every state of a list the backend
 * answers with goes to `OfflineStore`, where the screens read it.
 */
@Injectable({ providedIn: 'root' })
export class ItemsService {
  private readonly http = inject(HttpClient);
  private readonly store = inject(OfflineStore);
  private readonly url = `${environment.apiUrl}/api/notes`;

  /**
   * Brings the stored list up to date. The backend gets the stored version and answers 304 while nothing changed,
   * which costs it no reading of the items. `false` when the answer was dropped, because the list was changed here
   * while it was on its way; a list that is gone (404) is forgotten before this rejects.
   */
  async load(noteId: number): Promise<boolean> {
    const version = this.store.lists().get(noteId)?.version;
    const headers = version ? new HttpHeaders({ 'If-None-Match': `"${version}"` }) : undefined;
    const generation = this.store.generation(noteId);
    try {
      const list = await firstValueFrom(
        this.http.get<ApiNoteItems>(this.itemsUrl(noteId), { headers }),
      );
      return this.store.putLoaded(noteItemsOf(list), generation);
    } catch (error) {
      if (error instanceof HttpErrorResponse && error.status === 304) {
        return true;
      }
      if (error instanceof HttpErrorResponse && error.status === 404) {
        this.store.removeList(noteId);
      }
      throw error;
    }
  }

  /** Ticks the item off or back on and answers with the whole list as it is now. */
  setDone(noteId: number, itemId: number, done: boolean): Promise<NoteItems> {
    return this.change(
      noteId,
      this.http.patch<ApiNoteItems>(`${this.itemsUrl(noteId)}/${itemId}`, { done }),
    );
  }

  /**
   * Adds one item per line; with `merge` a repeated item merges into the one on the list, and with `autoCategories`
   * the backend picks each category, otherwise new items go to "Inne". A `category` picked by the person goes before
   * both, and a line then merges only into an item of that category.
   */
  async add(
    noteId: number,
    lines: string[],
    options: { merge: boolean; autoCategories: boolean; category?: string },
  ): Promise<AddResult> {
    return this.store.change(noteId, async () => {
      const result = await firstValueFrom(
        this.http.post<Omit<AddResult, 'items'> & { items: ApiNoteItems }>(this.itemsUrl(noteId), {
          content: lines.join('\n'),
          ...options,
        }),
      );
      const items = noteItemsOf(result.items);
      this.store.putAnswer(items);
      return { ...result, items };
    });
  }

  /**
   * The category and the duplicate of one line, added to the picked `category` if there is one, for the hint above the field. It changes nothing; a POST, because
   * servers on the way write addresses into their logs, and what is typed must not get there.
   */
  preview(noteId: number, content: string, category?: string): Promise<ItemPreview> {
    return firstValueFrom(
      this.http.post<ItemPreview>(`${this.itemsUrl(noteId)}/preview`, { content, category }),
    );
  }

  /**
   * Stores the item's content and category; another category is remembered by the backend for the pair, so the next
   * item with that content goes there too.
   */
  edit(noteId: number, itemId: number, content: string, category: string): Promise<NoteItems> {
    return this.change(
      noteId,
      this.http.patch<ApiNoteItems>(`${this.itemsUrl(noteId)}/${itemId}`, { content, category }),
    );
  }

  /** Deletes the item and answers with the list as it is now. */
  remove(noteId: number, itemId: number): Promise<NoteItems> {
    return this.change(
      noteId,
      this.http.delete<ApiNoteItems>(`${this.itemsUrl(noteId)}/${itemId}`),
    );
  }

  /** Deletes every item of the list, for both people, and answers with the empty list. */
  clear(noteId: number): Promise<NoteItems> {
    return this.change(noteId, this.http.delete<ApiNoteItems>(this.itemsUrl(noteId)));
  }

  /** Brings a deleted item back with its content, category and state. */
  restore(noteId: number, item: ItemSnapshot): Promise<NoteItems> {
    return this.change(
      noteId,
      this.http.post<ApiNoteItems>(`${this.itemsUrl(noteId)}/restore`, item),
    );
  }

  /** Opens the list to the owner's partner or closes it; the backend says why when it refuses. */
  share(noteId: number, shared: boolean): Promise<Note> {
    return this.store.change(noteId, async () => {
      const note = await firstValueFrom(
        this.http.put<Note>(`${this.url}/${noteId}/sharing`, { shared }),
      );
      if (note.owned || note.shared) {
        this.store.putNote(note);
      } else {
        // The partner left the list: it is no longer theirs to see.
        this.store.removeList(noteId);
      }
      return note;
    });
  }

  /** Sends a change the backend answers with the whole list, and stores that. */
  private change(noteId: number, request: Observable<ApiNoteItems>): Promise<NoteItems> {
    return this.store.change(noteId, async () => {
      const list = noteItemsOf(await firstValueFrom(request));
      this.store.putAnswer(list);
      return list;
    });
  }

  private itemsUrl(noteId: number): string {
    return `${this.url}/${noteId}/items`;
  }
}
