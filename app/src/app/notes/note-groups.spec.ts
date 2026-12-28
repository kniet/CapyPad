import { Item, NoteItems } from './items.service';
import {
  allItems,
  avatarsOf,
  categoryColor,
  changedIds,
  groupsOf,
  partnerOf,
  subtitleOf,
  withDone,
  withUnsent,
} from './note-groups';

const kuba = { name: 'Kuba Nowak', avatar: 'capy' as const, viewer: true, owner: true };
const edytka = { name: 'Edytka', avatar: 'fox' as const, viewer: false, owner: false };

function item(id: number, content: string, category: string, done = false): Item {
  return { id, content, category, done, author: kuba, edited: false };
}

function list(overrides: Partial<NoteItems> = {}): NoteItems {
  return {
    note: { id: 1, name: 'Weekend', type: 'SHOPPING', shared: true, owned: true },
    version: '1-a',
    people: [kuba, edytka],
    categories: [
      { id: 'DAIRY', name: 'Nabiał', hue: 235 },
      { id: 'BAKERY', name: 'Pieczywo', hue: 75 },
      { id: 'OTHER', name: 'Inne', hue: null },
    ],
    groups: [
      { category: 'DAIRY', items: [item(1, 'Mleko', 'DAIRY'), item(2, 'Masło', 'DAIRY', true)] },
      { category: 'BAKERY', items: [item(3, 'Chleb', 'BAKERY', true)] },
    ],
    ...overrides,
  };
}

describe('note groups', () => {
  it('should colour categories like the design', () => {
    expect(categoryColor({ hue: 235 })).toBe('oklch(0.76 0.12 235)');
    expect(categoryColor({ hue: null })).toBe('oklch(0.68 0 0)');
  });

  it('should move ticked items to the basket group', () => {
    const groups = groupsOf(list(), true);

    expect(groups.map((group) => [group.name, group.items.map((i) => i.content)])).toEqual([
      ['Nabiał', ['Mleko']],
      ['W koszyku', ['Masło', 'Chleb']],
    ]);
    expect(groups[0].dot).toBe('oklch(0.76 0.12 235)');
    expect(groups[1].dot).toBe('var(--sub2)');
  });

  it('should call the basket "Spakowane" on a packing list', () => {
    const packing = list({ note: { ...list().note, type: 'PACKING' } });

    expect(groupsOf(packing, true).at(-1)?.name).toBe('Spakowane');
  });

  it('should keep ticked items in their groups when they stay in place', () => {
    expect(groupsOf(list(), false).map((group) => group.items.length)).toEqual([2, 1]);
  });

  it('should count what is left and name the partner', () => {
    expect(subtitleOf(list())).toBe('1 z 3 do kupienia · wspólna z partnerem');
    expect(subtitleOf(list({ note: { ...list().note, shared: false } }))).toBe('1 z 3 do kupienia');
    expect(subtitleOf(list({ note: { ...list().note, type: 'PACKING' }, groups: [] }))).toBe(
      '0 z 0 do spakowania · wspólna z partnerem',
    );
  });

  it('should find the partner and the avatars of the share button', () => {
    expect(partnerOf(list())).toEqual(edytka);
    expect(partnerOf(list({ people: [kuba] }))).toBeNull();
    expect(avatarsOf(list())).toEqual([kuba, edytka]);
    expect(avatarsOf(list({ note: { ...list().note, shared: false } }))).toEqual([kuba]);
  });

  it('should find new and changed items', () => {
    const next = list({
      groups: [
        {
          category: 'DAIRY',
          items: [item(1, 'Mleko', 'DAIRY', true), item(2, 'Masło', 'DAIRY', true)],
        },
        {
          category: 'BAKERY',
          items: [item(3, 'Chleb razowy', 'BAKERY', true), item(4, 'Bułki', 'BAKERY')],
        },
      ],
    });

    expect([...changedIds(list(), next)]).toEqual([1, 3, 4]);
  });

  it('should lay the unsent ticks over the list and leave it alone when there are none on it', () => {
    const shown = list();
    const tick = (itemId: number, done: boolean) => ({ noteId: 4, itemId, done });

    const ticked = withUnsent(shown, new Map([[1, tick(1, true)]]));

    expect(allItems(ticked).map((i) => i.done)).toEqual([true, true, true]);
    expect(allItems(shown)[0].done).toBe(false);
    expect(withUnsent(shown, new Map([[99, tick(99, true)]]))).toBe(shown);
    expect(withUnsent(shown, new Map([[2, tick(2, true)]]))).toBe(shown);
  });

  it('should tick one item without touching the others', () => {
    const ticked = withDone(list(), 1, true);

    expect(ticked.groups[0].items.map((i) => i.done)).toEqual([true, true]);
    expect(list().groups[0].items[0].done).toBe(false);
  });
});
