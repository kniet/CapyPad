import { plural } from '../ui/plural';
import { NoteSummary, NoteType } from './notes.service';

/** A group of the home screen: the shopping lists or the trips. */
export interface Folder {
  type: NoteType;
  name: string;
  notes: NoteSummary[];
}

const FOLDERS: readonly { type: NoteType; name: string }[] = [
  { type: 'SHOPPING', name: 'Zakupy' },
  { type: 'PACKING', name: 'Wyjazdy' },
];

const NOUN: Record<NoteType, string> = { SHOPPING: 'do kupienia', PACKING: 'do spakowania' };

/** Text as the search compares it, like `N` in the design: lower case, no accents, ł as l, single spaces. */
export function normalize(text: string): string {
  return text
    .toLowerCase()
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .replace(/ł/g, 'l')
    .trim()
    .replace(/\s+/g, ' ');
}

/** Whether the list's name or any of its items contains the query; an empty query matches everything. */
export function matches(note: NoteSummary, query: string): boolean {
  const q = normalize(query);
  return (
    !q ||
    normalize(note.name).includes(q) ||
    note.contents.some((content) => normalize(content).includes(q))
  );
}

/** The groups that have lists matching the query, shopping first; empty groups are left out. */
export function folders(notes: readonly NoteSummary[], query: string): Folder[] {
  const found = notes.filter((note) => matches(note, query));
  return FOLDERS.map(({ type, name }) => ({
    type,
    name,
    notes: found.filter((note) => note.type === type),
  })).filter((folder) => folder.notes.length > 0);
}

/** The status at the start of a row; `open` while something is left, which the design draws in the text colour. */
export function statusOf(note: NoteSummary): { text: string; open: boolean } {
  if (note.openCount > 0) {
    return { text: `${note.openCount} ${NOUN[note.type]}`, open: true };
  }
  return { text: note.itemCount > 0 ? 'Wszystko gotowe' : 'Pusta', open: false };
}

/** The first open items after the status, or nothing when none is left. */
export function previewOf(note: NoteSummary): string {
  return note.openCount > 0 && note.preview.length > 0 ? `· ${note.preview.join(', ')}` : '';
}

/** "1 lista", "3 listy", "5 list": the count on the iOS bottom bar. */
export function listCount(count: number): string {
  return `${count} ${plural(count, 'lista', 'listy', 'list')}`;
}
