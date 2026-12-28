import {
  addToast,
  hintOf,
  previewKey,
  withAdded,
  withoutAdded,
  withoutItem,
  withRestored,
} from './add-feedback';
import { Item, NoteItems } from './items.service';

const kuba = { name: 'Kuba', avatar: 'capy' as const, viewer: true, owner: true };

function item(id: number, content: string, category = 'DAIRY', done = false): Item {
  return { id, content, category, done, author: kuba, edited: false };
}

function list(groups: NoteItems['groups']): NoteItems {
  return {
    note: { id: 4, name: 'Weekend', type: 'SHOPPING', shared: false, owned: true },
    version: '1-a',
    people: [kuba],
    categories: [
      { id: 'BAKERY', name: 'Pieczywo', hue: 75 },
      { id: 'DAIRY', name: 'Nabiał', hue: 235 },
      { id: 'OTHER', name: 'Inne', hue: null },
    ],
    groups,
  };
}

const on = { merge: true, autoCategories: true };

describe('addToast', () => {
  const items = list([
    { category: 'BAKERY', items: [item(1, 'Chleb', 'BAKERY'), item(2, 'Bułki', 'BAKERY')] },
    { category: 'DAIRY', items: [item(3, 'Mleko')] },
  ]);

  it('should name the one item merged into and say it is back', () => {
    expect(
      addToast({ items, added: [], merged: [{ id: 3, content: 'Mleko', restored: true }] }),
    ).toBe('Scalono z „Mleko” · wraca na listę');
    expect(
      addToast({ items, added: [1], merged: [{ id: 3, content: 'Mleko', restored: false }] }),
    ).toBe('Scalono z „Mleko”');
  });

  it('should count several merges and the items added', () => {
    const merged = [
      { id: 3, content: 'Mleko', restored: false },
      { id: 1, content: 'Chleb', restored: false },
    ];
    expect(addToast({ items, added: [2], merged })).toBe('Scalono 2 duplikaty, dodano 1');
    expect(addToast({ items, added: [], merged })).toBe('Scalono 2 duplikaty');
  });

  it('should count the items and their categories', () => {
    expect(addToast({ items, added: [1, 2, 3], merged: [] })).toBe(
      'Dodano 3 pozycje do 2 kategorii',
    );
    expect(addToast({ items, added: [3], merged: [] })).toBe('Dodano do: Nabiał');
  });

  it('should decline the count of items and merges in Polish', () => {
    const many = (count: number) => Array.from({ length: count }, () => 3);
    expect(addToast({ items, added: many(5), merged: [] })).toBe('Dodano 5 pozycji do 1 kategorii');
    expect(addToast({ items, added: many(12), merged: [] })).toBe(
      'Dodano 12 pozycji do 1 kategorii',
    );
    expect(addToast({ items, added: many(22), merged: [] })).toBe(
      'Dodano 22 pozycje do 1 kategorii',
    );
    const merged = many(5).map((id) => ({ id, content: 'Mleko', restored: false }));
    expect(addToast({ items, added: [], merged })).toBe('Scalono 5 duplikatów');
  });
});

describe('hintOf', () => {
  const items = list([]);

  it('should announce a merge, and a comeback of a ticked item', () => {
    const preview = { category: 'DAIRY', duplicate: { id: 3, content: 'Jajka', done: true } };
    expect(hintOf(items, preview, on)).toEqual({
      dot: 'var(--accent)',
      label: 'Duplikat',
      text: 'scalę z „Jajka” i przywrócę',
    });
  });

  it('should name the category the rule picks', () => {
    expect(hintOf(items, { category: 'DAIRY', duplicate: null }, on)).toEqual({
      dot: 'oklch(0.76 0.12 235)',
      label: '→ Nabiał',
      text: 'automatycznie',
    });
  });

  it('should send everything to Inne and only mention the duplicate when the switches are off', () => {
    const preview = { category: 'DAIRY', duplicate: { id: 3, content: 'Jajka', done: false } };
    expect(hintOf(items, preview, { merge: false, autoCategories: false })).toEqual({
      dot: 'oklch(0.68 0 0)',
      label: '→ Inne',
      text: '· duplikat „Jajka”',
    });
  });
});

describe('withAdded', () => {
  it('should put known lines in their category, merge duplicates and park the rest in Inne', () => {
    const before = list([{ category: 'DAIRY', items: [item(3, 'Jajka', 'DAIRY', true)] }]);
    const previews = new Map([
      [previewKey('Chleb'), { category: 'BAKERY', duplicate: null }],
      [
        previewKey('Jajko'),
        { category: 'DAIRY', duplicate: { id: 3, content: 'Jajka', done: true } },
      ],
    ]);

    const { list: after, flash } = withAdded(
      before,
      ['Chleb', 'Jajko', 'Kapusta'],
      previews,
      on,
      -1,
    );

    expect(
      after.groups.map((group) => [group.category, group.items.map((i) => i.content)]),
    ).toEqual([
      ['BAKERY', ['Chleb']],
      ['DAIRY', ['Jajka']],
      ['OTHER', ['Kapusta']],
    ]);
    expect(after.groups[1].items[0].done).toBe(false);
    expect([...flash]).toEqual([-1, 3, -2]);
  });

  it('should add a repeat as a new row when merging is off', () => {
    const before = list([{ category: 'DAIRY', items: [item(3, 'Jajka')] }]);
    const previews = new Map([
      [
        previewKey('jajko'),
        { category: 'DAIRY', duplicate: { id: 3, content: 'Jajka', done: false } },
      ],
    ]);

    const { list: after } = withAdded(before, ['Jajko'], previews, { ...on, merge: false }, -1);

    expect(after.groups[0].items.map((i) => i.content)).toEqual(['Jajka', 'Jajko']);
  });
});

describe('withoutItem', () => {
  it('should drop the item and its emptied group', () => {
    const before = list([
      { category: 'BAKERY', items: [item(1, 'Chleb', 'BAKERY')] },
      { category: 'DAIRY', items: [item(3, 'Mleko')] },
    ]);

    expect(withoutItem(before, 1).groups.map((group) => group.category)).toEqual(['DAIRY']);
  });
});

describe('withRestored', () => {
  it('should put the item back in its place, its emptied group too', () => {
    const before = list([
      { category: 'BAKERY', items: [item(1, 'Chleb', 'BAKERY')] },
      { category: 'DAIRY', items: [item(3, 'Mleko'), item(4, 'Ser'), item(5, 'Kefir')] },
    ]);
    const now = withoutItem(withoutItem(before, 1), 4);

    const withSer = withRestored(now, before, item(4, 'Ser'));
    expect(withSer.groups[0].items.map((row) => row.id)).toEqual([3, 4, 5]);
    const withChleb = withRestored(withSer, before, item(1, 'Chleb', 'BAKERY'));
    expect(withChleb.groups.map((group) => group.category)).toEqual(['BAKERY', 'DAIRY']);
    expect(withRestored(withChleb, before, item(1, 'Chleb', 'BAKERY'))).toBe(withChleb);
  });
});

describe('withoutAdded', () => {
  it('should drop the rows of the add and tick merged duplicates back as they were', () => {
    const before = list([{ category: 'DAIRY', items: [item(3, 'Mleko', 'DAIRY', true)] }]);
    const optimistic = withAdded(
      before,
      ['Mleko', 'Chleb'],
      new Map([
        ['mleko', { category: 'DAIRY', duplicate: { id: 3, content: 'Mleko', done: true } }],
      ]),
      on,
      -1,
    );

    const back = withoutAdded(optimistic.list, before, optimistic.flash);

    expect(back.groups).toEqual(before.groups);
  });
});
