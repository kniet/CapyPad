import { Category, Item, ListPerson, NoteItems } from './items.service';
import { noteTypeInfo } from './note-types';
import { NotePerson, NoteSummary } from './notes.service';
import type { UnsentTick } from '../offline/offline-store';

/** The category that holds whatever the rule does not recognise, and every item with automatic categories off. */
export const OTHER = 'OTHER';

/** A group as the list screen draws it: a dot, an uppercase name, a count and the items. */
export interface ViewGroup {
  key: string;
  /** Empty for the items of a list without categories, which need no heading. */
  name: string;
  /** A CSS colour. */
  dot: string;
  items: Item[];
}

/** The dot of a category, as `catColor` in the design: a pastel of its hue, grey for "Inne". */
export function categoryColor(category: Pick<Category, 'hue'>): string {
  return category.hue === null ? 'oklch(0.68 0 0)' : `oklch(0.76 0.12 ${category.hue})`;
}

/** Whether the items of the list have categories; the types without them keep everything in "Inne". */
export function hasCategories(list: Pick<NoteItems, 'categories'>): boolean {
  return list.categories.some((category) => category.id !== OTHER);
}

/**
 * The groups in the pair's category order with their items in list order. With `doneBottom` the ticked items leave
 * their groups for one last group, such as "W koszyku" on a shopping list; a group left empty disappears.
 */
export function groupsOf(list: NoteItems, doneBottom: boolean): ViewGroup[] {
  const byId = new Map(list.categories.map((category) => [category.id, category]));
  const groups: ViewGroup[] = [];
  for (const group of list.groups) {
    const items = doneBottom ? group.items.filter((item) => !item.done) : group.items;
    const category = byId.get(group.category);
    if (items.length > 0) {
      groups.push({
        key: group.category,
        name: hasCategories(list) ? (category?.name ?? group.category) : '',
        dot: categoryColor(category ?? { hue: null }),
        items,
      });
    }
  }
  const done = allItems(list).filter((item) => item.done);
  if (doneBottom && done.length > 0) {
    groups.push({
      key: 'done',
      name: noteTypeInfo(list.note.type).done,
      dot: 'var(--sub2)',
      items: done,
    });
  }
  return groups;
}

export function allItems(list: NoteItems): Item[] {
  return list.groups.flatMap((group) => group.items);
}

/** The other person of the pair, or `null` when the owner has no partner. */
export function partnerOf(list: NoteItems): ListPerson | null {
  return list.people.find((person) => !person.viewer) ?? null;
}

/**
 * "3 z 5 do kupienia · wspólna z partnerem", as `listSub` in the design; "partnerem" stands in for the name, which
 * would need the instrumental case.
 */
export function subtitleOf(list: NoteItems): string {
  const items = allItems(list);
  const open = items.filter((item) => !item.done).length;
  const shared = list.note.shared && partnerOf(list) ? ' · wspólna z partnerem' : '';
  return `${open} z ${items.length} ${noteTypeInfo(list.note.type).open}${shared}`;
}

/** The avatars on the share button: the pair on a shared list, only the person looking otherwise. */
export function avatarsOf(list: NoteItems): NotePerson[] {
  return list.note.shared ? list.people : list.people.filter((person) => person.viewer);
}

/** The items of `next` that are new or differ from `previous` in content, category or state. */
export function changedIds(previous: NoteItems, next: NoteItems): Set<number> {
  const before = new Map(allItems(previous).map((item) => [item.id, item]));
  const changed = new Set<number>();
  for (const item of allItems(next)) {
    const old = before.get(item.id);
    if (
      !old ||
      old.content !== item.content ||
      old.category !== item.category ||
      old.done !== item.done
    ) {
      changed.add(item.id);
    }
  }
  return changed;
}

/** The list with one item ticked off or back on, for showing a tick before the backend answers. */
export function withDone(list: NoteItems, itemId: number, done: boolean): NoteItems {
  return {
    ...list,
    groups: list.groups.map((group) => ({
      ...group,
      items: group.items.map((item) => (item.id === itemId ? { ...item, done } : item)),
    })),
  };
}

/** The list with the ticks the backend does not know yet; the same object when none of them is on it. */
export function withUnsent(list: NoteItems, unsent: ReadonlyMap<number, UnsentTick>): NoteItems {
  return allItems(list).reduce((current, item) => {
    const tick = unsent.get(item.id);
    return tick && tick.done !== item.done ? withDone(current, item.id, tick.done) : current;
  }, list);
}

/** How many open items the row of the home screen previews, as the backend does. */
const PREVIEW_SIZE = 3;

/** The row of the home screen brought up to the list: its name, sharing, counts and contents. */
export function withDigest(summary: NoteSummary, list: NoteItems): NoteSummary {
  // Ids grow with time, which is the order the backend previews in.
  const items = [...allItems(list)].sort((a, b) => a.id - b.id);
  const open = items.filter((item) => !item.done);
  return {
    ...summary,
    ...list.note,
    itemCount: items.length,
    openCount: open.length,
    preview: open.slice(0, PREVIEW_SIZE).map((item) => item.content),
    contents: items.map((item) => item.content),
  };
}
