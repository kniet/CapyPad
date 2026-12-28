import { TestBed } from '@angular/core/testing';
import { Preferences } from '@capacitor/preferences';
import { Item, NoteItems } from '../notes/items.service';
import { NoteSummary } from '../notes/notes.service';
import { OfflineStore, SNAPSHOT_KEY, STORE_FORMAT, UNSENT_KEY } from './offline-store';

const { disk } = vi.hoisted(() => ({ disk: new Map<string, string>() }));

vi.mock('@capacitor/preferences', () => ({
  Preferences: {
    get: vi.fn(({ key }: { key: string }) => Promise.resolve({ value: disk.get(key) ?? null })),
    set: vi.fn(({ key, value }: { key: string; value: string }) => {
      disk.set(key, value);
      return Promise.resolve();
    }),
    remove: vi.fn(({ key }: { key: string }) => {
      disk.delete(key);
      return Promise.resolve();
    }),
  },
}));

const item = (id: number, content: string, done = false): Item => ({
  id,
  content,
  category: 'DAIRY',
  done,
  author: null,
  edited: false,
});

const list = (id: number, version: string, items: Item[]): NoteItems => ({
  note: { id, name: `Lista ${id}`, type: 'SHOPPING', shared: true, owned: true },
  version,
  people: [],
  categories: [{ id: 'DAIRY', name: 'Nabiał', hue: 235 }],
  groups: [{ category: 'DAIRY', items }],
});

const summary = (id: number): NoteSummary => ({
  id,
  name: `Lista ${id}`,
  type: 'SHOPPING',
  shared: true,
  owned: true,
  changed: false,
  people: [],
  itemCount: 0,
  openCount: 0,
  preview: [],
  contents: [],
});

describe('OfflineStore', () => {
  const order = [
    {
      type: 'SHOPPING' as const,
      categories: [{ id: 'DAIRY', name: 'Nabiał', hue: 235 }],
      counts: {},
    },
  ];
  const tick = { noteId: 4, itemId: 1, done: true };

  beforeEach(() => {
    disk.clear();
    vi.clearAllMocks();
  });

  /** The app started again: a new store over what is on the phone. */
  const start = async (owner = 'ola') => {
    TestBed.resetTestingModule();
    const store = TestBed.inject(OfflineStore);
    await store.open(owner);
    return store;
  };
  const written = () => new Promise((resolve) => setTimeout(resolve));

  const filled = async () => {
    const store = await start();
    store.putSummaries([summary(4)], store.notesGeneration);
    store.putAnswer(list(4, '1-a', [item(1, 'Mleko')]));
    store.putOrders(order);
    store.confirm(1000);
    store.tick(tick);
    await written();
    return store;
  };

  it('should bring everything back after the app was closed', async () => {
    await filled();

    const store = await start();

    expect(store.lists().get(4)).toEqual(list(4, '1-a', [item(1, 'Mleko')]));
    expect(store.summaries()?.[0].contents).toEqual(['Mleko']);
    expect(store.orders()).toEqual(order);
    expect(store.unsent().get(1)).toEqual(tick);
    expect(store.savedAt()).toBe(1000);
  });

  it('should show nothing of one person to another and wipe it', async () => {
    await filled();

    const store = await start('jan');

    expect(store.lists().size).toBe(0);
    expect(store.summaries()).toBeNull();
    expect(store.unsent().size).toBe(0);
    expect([...disk.values()].join()).not.toContain('Mleko');
    expect((await start()).unsent().size).toBe(0);
  });

  it('should erase everything, in memory and on the phone, and keep nothing after that', async () => {
    const store = await filled();

    await store.erase();
    store.putAnswer(list(4, '9-a', []));
    store.tick(tick);
    store.putOrders(order);
    store.confirm(2000);
    await written();

    expect(disk.size).toBe(0);
    expect(store.owner()).toBeNull();
    expect(store.lists().size).toBe(0);
    expect(store.unsent().size).toBe(0);
  });

  it('should erase what a write on its way was about to store', async () => {
    const store = await filled();

    store.putAnswer(list(4, '2-a', [item(1, 'Ser')]));
    store.tick({ ...tick, done: false });
    await store.erase();

    expect(disk.size).toBe(0);
  });

  it.each([
    ['damaged', '{"format":1,"own'],
    ['of another format', JSON.stringify({ format: STORE_FORMAT + 1, owner: 'ola', lists: [] })],
    ['of another shape', JSON.stringify({ format: STORE_FORMAT, owner: 'ola', lists: [null] })],
    ['not an object', '7'],
  ])(
    'should start empty over a snapshot that is %s, and keep the unsent ticks',
    async (_, value) => {
      await filled();
      disk.set(SNAPSHOT_KEY, value);

      const store = await start();

      expect(store.lists().size).toBe(0);
      expect(store.summaries()).toBeNull();
      expect(store.unsent().get(1)).toEqual(tick);
      expect(JSON.parse(disk.get(SNAPSHOT_KEY)!)).toMatchObject({
        format: STORE_FORMAT,
        lists: [],
      });
    },
  );

  it('should drop unsent ticks that cannot be read and keep the lists', async () => {
    await filled();
    disk.set(UNSENT_KEY, JSON.stringify({ format: STORE_FORMAT, owner: 'ola', ticks: [{}] }));

    const store = await start();

    expect(store.unsent().size).toBe(0);
    expect(store.lists().size).toBe(1);
  });

  it('should go on from memory when the phone refuses to store', async () => {
    const store = await start();
    vi.mocked(Preferences.set).mockRejectedValueOnce(new Error('full'));

    store.tick(tick);
    await written();
    expect(store.unsent().size).toBe(1);

    store.tick({ ...tick, itemId: 2 });
    await written();
    expect((await start()).unsent().size).toBe(2);
  });

  it('should write a quick series of changes at most twice', async () => {
    const store = await start();
    vi.mocked(Preferences.set).mockClear();

    for (let version = 1; version <= 20; version++) {
      store.putAnswer(list(4, `${version}-a`, []));
    }
    await written();

    expect(vi.mocked(Preferences.set).mock.calls.length).toBeLessThanOrEqual(2);
    expect((await start()).lists().get(4)?.version).toBe('20-a');
  });

  it('should write the time of an unchanged state at first and then once a minute', async () => {
    const store = await filled();
    const now = Date.now();
    store.confirm(now);
    await written();
    expect((await start()).savedAt()).toBe(now);
    vi.mocked(Preferences.set).mockClear();

    store.confirm(now + 59_000);
    await written();
    expect(Preferences.set).not.toHaveBeenCalled();
    store.confirm(now + 60_000);
    await written();
    expect(Preferences.set).toHaveBeenCalledOnce();
  });

  it('should keep only the last state of an item', async () => {
    const store = await filled();
    const again = { ...tick, done: false };

    store.tick(again);

    expect([...store.unsent().values()]).toEqual([again]);
  });

  it('should not settle a tick the person changed while it was sent', async () => {
    const store = await filled();
    const sent = store.unsent().get(1)!;
    const again = { ...tick, done: false };

    store.tick(again);
    store.settle(sent);
    expect(store.unsent().get(1)).toBe(again);

    store.settle(again);
    expect(store.unsent().size).toBe(0);
  });

  it('should bring the row of the home screen up to a stored list', async () => {
    const store = await filled();

    store.putAnswer(list(4, '2-a', [item(3, 'Ser'), item(1, 'Mleko'), item(2, 'Masło', true)]));

    expect(store.summaries()?.[0]).toMatchObject({
      itemCount: 3,
      openCount: 2,
      preview: ['Mleko', 'Ser'],
      contents: ['Mleko', 'Masło', 'Ser'],
    });
  });

  it('should forget a removed list with its row and its ticks', async () => {
    const store = await filled();
    store.tick({ noteId: 5, itemId: 9, done: true });

    store.removeList(4);
    await written();

    const again = await start();
    expect(again.lists().size).toBe(0);
    expect(again.summaries()).toEqual([]);
    expect([...again.unsent().keys()]).toEqual([9]);
  });
});
