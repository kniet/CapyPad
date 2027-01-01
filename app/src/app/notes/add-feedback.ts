import { AddResult, Category, Item, ItemPreview, NoteItems } from './items.service';
import { plural } from '../ui/plural';
import { allItems, categoryColor, hasCategories, OTHER } from './note-groups';
import { noteTypeInfo } from './note-types';

/** The line above the field (`hint` in the design): a dot, a bold label and a quieter text. */
export interface Hint {
  /** A CSS colour. */
  dot: string;
  label: string;
  text: string;
}

/** What shapes an add: the person's switches and the category picked above the field, if any. */
export interface AddOptions {
  merge: boolean;
  autoCategories: boolean;
  category?: string;
}

/** The toast after an add, worded as `add` in the design; a list without categories names none. */
export function addToast(result: AddResult): string {
  const { merged, added } = result;
  if (merged.length === 1) {
    const back = merged.some((item) => item.restored) ? ' · wraca na listę' : '';
    return `Scalono z „${merged[0].content}”${back}`;
  }
  if (merged.length > 1) {
    const duplicates = plural(merged.length, 'duplikat', 'duplikaty', 'duplikatów');
    return (
      `Scalono ${merged.length} ${duplicates}` + (added.length ? `, dodano ${added.length}` : '')
    );
  }
  const byId = new Map(allItems(result.items).map((item) => [item.id, item]));
  if (!hasCategories(result.items)) {
    return added.length === 1
      ? `Dodano „${byId.get(added[0])?.content ?? ''}”`
      : `Dodano ${added.length} ${plural(added.length, 'pozycję', 'pozycje', 'pozycji')}`;
  }
  const categories = added.map((id) => byId.get(id)?.category ?? OTHER);
  if (categories.length > 1) {
    const items = plural(categories.length, 'pozycję', 'pozycje', 'pozycji');
    // "kategorii" is the genitive of one and of many alike.
    return `Dodano ${categories.length} ${items} do ${new Set(categories).size} kategorii`;
  }
  return `Dodano do: ${categoryOf(result.items, categories[0] ?? OTHER).name}`;
}

/**
 * The hint for the fragment being typed, as in the design; the preview comes from the backend. `null` when there is
 * nothing to say: a list without categories tells only of duplicates.
 */
export function hintOf(list: NoteItems, preview: ItemPreview, options: AddOptions): Hint | null {
  const duplicate = preview.duplicate;
  if (duplicate && options.merge) {
    return {
      dot: 'var(--accent)',
      label: 'Duplikat',
      text: `scalę z „${duplicate.content}”${duplicate.done ? ' i przywrócę' : ''}`,
    };
  }
  if (!hasCategories(list)) {
    return duplicate
      ? { dot: 'var(--accent)', label: 'Duplikat', text: `„${duplicate.content}” już tu jest` }
      : null;
  }
  const category = categoryOf(list, plannedCategory(preview, options));
  // On a list where nothing guesses, "Inne" is no answer of a rule.
  const guessed =
    options.autoCategories &&
    !options.category &&
    (noteTypeInfo(list.note.type).guesses || category.id !== OTHER);
  return {
    dot: categoryColor(category),
    label: `→ ${category.name}`,
    text: duplicate ? `· duplikat „${duplicate.content}”` : guessed ? 'automatycznie' : '',
  };
}

/** Where a line goes: the picked category, or else what the preview says while categories are automatic. */
function plannedCategory(preview: ItemPreview | undefined, options: AddOptions): string {
  return options.category ?? (options.autoCategories && preview ? preview.category : OTHER);
}

/** A category of the list by id; an unknown one is drawn as the grey "Inne". */
export function categoryOf(list: NoteItems, id: string): Category {
  return list.categories.find((category) => category.id === id) ?? { id, name: 'Inne', hue: null };
}

/**
 * The list as the add will most likely leave it, shown before the backend answers. A line whose preview is known
 * goes where the preview says: merged into its duplicate, brought back if ticked, or into its category; any other
 * line goes to the picked category, or to "Inne" for the moment. New rows get the negative ids from `nextId` down, and `flash` holds every row
 * touched.
 */
export function withAdded(
  list: NoteItems,
  lines: string[],
  previews: ReadonlyMap<string, ItemPreview>,
  options: AddOptions,
  nextId: number,
): { list: NoteItems; flash: Set<number> } {
  const groups = list.groups.map((group) => ({ ...group, items: [...group.items] }));
  const flash = new Set<number>();
  let id = nextId;
  for (const line of lines) {
    const preview = previews.get(previewKey(line));
    const duplicate = options.merge ? preview?.duplicate : null;
    if (duplicate) {
      for (const group of groups) {
        group.items = group.items.map((item) =>
          item.id === duplicate.id ? { ...item, done: false } : item,
        );
      }
      flash.add(duplicate.id);
      continue;
    }
    const category = plannedCategory(preview, options);
    const item: Item = {
      id,
      content: line,
      category,
      done: false,
      author: list.people.find((person) => person.viewer) ?? null,
      edited: false,
    };
    flash.add(id--);
    const group = groups.find((candidate) => candidate.category === category);
    if (group) {
      group.items.push(item);
    } else {
      groups.push({ category, items: [item] });
    }
  }
  const order = list.categories.map((category) => category.id);
  groups.sort((a, b) => rank(order, a.category) - rank(order, b.category));
  return { list: { ...list, groups }, flash };
}

/** The list without one item, for showing a delete before the backend answers; an emptied group goes too. */
export function withoutItem(list: NoteItems, itemId: number): NoteItems {
  return {
    ...list,
    groups: list.groups
      .map((group) => ({ ...group, items: group.items.filter((item) => item.id !== itemId) }))
      .filter((group) => group.items.length > 0),
  };
}

/**
 * The list without what a failed add showed: its own new rows (the negative ids in `touched`) go, and the duplicates it
 * brought back are ticked again as they were in `before`. Anything else changed meanwhile stays.
 */
export function withoutAdded(
  current: NoteItems,
  before: NoteItems,
  touched: Set<number>,
): NoteItems {
  const doneBefore = new Map(allItems(before).map((item) => [item.id, item.done]));
  return {
    ...current,
    groups: current.groups
      .map((group) => ({
        ...group,
        items: group.items
          .filter((item) => item.id >= 0 || !touched.has(item.id))
          .map((item) =>
            touched.has(item.id) && doneBefore.has(item.id)
              ? { ...item, done: doneBefore.get(item.id)! }
              : item,
          ),
      }))
      .filter((group) => group.items.length > 0),
  };
}

/**
 * The list with an item whose delete failed put back where it stood in `before`, its emptied group too; anything else
 * changed meanwhile stays. A list that still has the item is returned as it is.
 */
export function withRestored(current: NoteItems, before: NoteItems, item: Item): NoteItems {
  if (allItems(current).some((candidate) => candidate.id === item.id)) {
    return current;
  }
  const place = before.groups.find((group) => group.category === item.category);
  const index = place ? place.items.findIndex((candidate) => candidate.id === item.id) : -1;
  const groups = current.groups.map((group) => ({ ...group, items: [...group.items] }));
  const group = groups.find((candidate) => candidate.category === item.category);
  if (group) {
    group.items.splice(index < 0 ? group.items.length : index, 0, item);
  } else {
    groups.push({ category: item.category, items: [item] });
    const order = current.categories.map((category) => category.id);
    groups.sort((a, b) => rank(order, a.category) - rank(order, b.category));
  }
  return { ...current, groups };
}

/** How previews are remembered: the same line in any case and spacing is the same preview. */
export function previewKey(line: string): string {
  return line.trim().toLocaleLowerCase('pl').replace(/\s+/g, ' ');
}

function rank(order: string[], category: string): number {
  const index = order.indexOf(category);
  return index < 0 ? order.length : index;
}
