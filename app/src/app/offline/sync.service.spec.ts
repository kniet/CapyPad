import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { ItemsService, NoteItems } from '../notes/items.service';
import { NotesService } from '../notes/notes.service';
import { CategoryOrder, CategoryOrdersService } from '../settings/category-orders.service';
import { AppResumeService } from '../ui/app-resume.service';
import { ToastService } from '../ui/toast.service';
import { ConnectionService } from './connection.service';
import { OfflineStore } from './offline-store';
import {
  FULL_REFRESH_MS,
  HEARTBEAT_MS,
  MAX_RETRY_MS,
  REFRESH_MS,
  RETRY_MS,
  SyncService,
} from './sync.service';

vi.mock('@capacitor/preferences', () => ({
  Preferences: {
    get: () => Promise.resolve({ value: null }),
    set: () => Promise.resolve(),
    remove: () => Promise.resolve(),
  },
}));

const failure = (status: number) => new HttpErrorResponse({ status });

describe('SyncService', () => {
  const setDone = vi.fn<(noteId: number, itemId: number, done: boolean) => Promise<NoteItems>>();
  const loadList = vi.fn<(noteId: number) => Promise<boolean>>();
  const loadNotes = vi.fn<() => Promise<ReadonlyMap<number, string> | null>>();
  const loadOrders = vi.fn<() => Promise<void>>();
  const show = vi.fn();
  let sync: SyncService;
  let store: OfflineStore;
  let connection: ConnectionService;
  let paused: () => void;
  let resumed: () => void;

  /** Like the interceptor and the network behind it: nothing gets through. */
  const cut = () => {
    const fail = () => {
      connection.lost(Date.now());
      return Promise.reject(failure(0));
    };
    [setDone, loadList, loadNotes, loadOrders].forEach((call) => call.mockImplementation(fail));
  };
  const restoreNetwork = () => {
    const pass = <T>(value: T) => {
      connection.reached();
      return Promise.resolve(value);
    };
    setDone.mockImplementation(() => pass({} as NoteItems));
    loadList.mockImplementation(() => pass(true));
    loadNotes.mockImplementation(() =>
      pass(
        new Map([
          [4, 'a'],
          [5, 'b'],
        ]),
      ),
    );
    loadOrders.mockImplementation(() => pass(undefined));
  };
  const sent = () => setDone.mock.calls.map(([, itemId, done]) => [itemId, done]);
  const settle = async () => {
    await vi.advanceTimersByTimeAsync(0);
    TestBed.tick();
    await vi.advanceTimersByTimeAsync(0);
  };

  beforeEach(async () => {
    vi.resetAllMocks();
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      providers: [
        { provide: ItemsService, useValue: { setDone, load: loadList } },
        { provide: NotesService, useValue: { load: loadNotes } },
        { provide: CategoryOrdersService, useValue: { load: loadOrders } },
        { provide: ToastService, useValue: { show } },
        {
          provide: AppResumeService,
          useValue: {
            onPause: (listener: () => void) => (paused = listener),
            onResume: (listener: () => void) => (resumed = listener),
          },
        },
      ],
    });
    connection = TestBed.inject(ConnectionService);
    store = TestBed.inject(OfflineStore);
    await store.open('ola');
    restoreNetwork();
    sync = TestBed.inject(SyncService);
  });

  afterEach(() => vi.useRealTimers());

  describe('asked for every list', () => {
    it('should load them all, though no row on the home screen changed', async () => {
      await sync.sync();
      await sync.sync();
      expect(loadList).toHaveBeenCalledTimes(2);

      await sync.refreshAll();

      expect(loadList).toHaveBeenCalledTimes(4);
      await sync.sync();
      expect(loadList).toHaveBeenCalledTimes(4);
    });

    it('should not be content with a round that started before', async () => {
      await sync.sync();
      let answer!: () => void;
      loadNotes.mockImplementationOnce(
        () => new Promise((resolve) => (answer = () => resolve(new Map([[4, 'a']])))),
      );
      const earlier = sync.sync();
      await settle();
      loadList.mockClear();

      const refreshed = sync.refreshAll();
      answer();
      await Promise.all([earlier, refreshed]);

      expect(loadList.mock.calls).toEqual([[4], [5]]);
    });

    it('should load them once the network is back when it is gone now', async () => {
      await sync.sync();
      loadList.mockClear();
      cut();
      await expect(sync.refreshAll()).resolves.toBeUndefined();
      restoreNetwork();
      loadList.mockClear();

      await sync.sync();

      expect(loadList).toHaveBeenCalledTimes(2);
    });
  });

  describe('sending', () => {
    it('should send a tick at once and forget it', async () => {
      sync.tick(4, 1, true);
      expect(store.unsent().size).toBe(1);
      expect(sync.waiting()).toBe(false);
      await settle();

      expect(setDone).toHaveBeenCalledExactlyOnceWith(4, 1, true);
      expect(store.unsent().size).toBe(0);
    });

    it('should keep ticks without network and send only the last state of each item', async () => {
      cut();
      sync.tick(4, 1, true);
      sync.tick(4, 2, true);
      sync.tick(4, 1, false);
      await settle();
      expect(store.unsent().size).toBe(2);
      expect(sync.waiting()).toBe(true);

      restoreNetwork();
      setDone.mockClear();
      await sync.flush();

      expect(sent()).toEqual([
        [1, false],
        [2, true],
      ]);
      expect(sync.waiting()).toBe(false);
      expect(show).not.toHaveBeenCalled();
    });

    it('should stop at the first call that does not get through', async () => {
      cut();
      sync.tick(4, 1, true);
      sync.tick(4, 2, true);

      expect(await sync.flush()).toBe(false);

      expect(setDone).toHaveBeenCalledOnce();
    });

    it('should send a tick made while others are being sent', async () => {
      let answer!: () => void;
      setDone.mockImplementationOnce(
        () => new Promise((resolve) => (answer = () => resolve({} as NoteItems))),
      );
      sync.tick(4, 1, true);
      sync.tick(4, 2, true);
      await settle();
      // The same item again: what is on its way is no longer the last state.
      sync.tick(4, 1, false);
      answer();
      await settle();

      expect(sent()).toEqual([
        [1, true],
        [1, false],
        [2, true],
      ]);
      expect(store.unsent().size).toBe(0);
    });

    it('should skip an item or a list that is gone without a word', async () => {
      setDone.mockRejectedValueOnce(failure(404));
      sync.tick(4, 1, true);
      sync.tick(4, 2, true);
      await settle();

      expect(sent()).toEqual([
        [1, true],
        [2, true],
      ]);
      expect(store.unsent().size).toBe(0);
      expect(show).not.toHaveBeenCalled();
    });

    it.each([400, 403, 413])('should forget a tick refused with %i and say so', async (status) => {
      setDone.mockRejectedValueOnce(failure(status));
      sync.tick(4, 1, true);
      await settle();

      expect(store.unsent().size).toBe(0);
      expect(show).toHaveBeenCalledExactlyOnceWith('Nie udało się zapisać zmiany.');
    });

    it('should keep a tick the backend failed on, send the others and try again more and more rarely', async () => {
      setDone.mockImplementation((_, itemId) =>
        itemId === 1 ? Promise.reject(failure(500)) : Promise.resolve({} as NoteItems),
      );
      sync.tick(4, 1, true);
      sync.tick(4, 2, true);
      await settle();
      expect([...store.unsent().keys()]).toEqual([1]);
      expect(sync.waiting()).toBe(true);
      expect(show).not.toHaveBeenCalled();

      setDone.mockClear();
      await sync.flush();
      expect(setDone).not.toHaveBeenCalled();
      await vi.advanceTimersByTimeAsync(RETRY_MS);
      await sync.flush();
      expect(setDone).toHaveBeenCalledTimes(1);
      await vi.advanceTimersByTimeAsync(RETRY_MS);
      await sync.flush();
      expect(setDone).toHaveBeenCalledTimes(1);
      await vi.advanceTimersByTimeAsync(RETRY_MS);
      await sync.flush();
      expect(setDone).toHaveBeenCalledTimes(2);

      for (let round = 0; round < 10; round++) {
        await vi.advanceTimersByTimeAsync(MAX_RETRY_MS);
        await sync.flush();
      }
      expect(setDone).toHaveBeenCalledTimes(12);
      expect(store.unsent().size).toBe(1);
    });

    it('should try a failed tick again at once when forced, as before signing out', async () => {
      setDone.mockRejectedValueOnce(failure(500));
      sync.tick(4, 1, true);
      const forced = sync.flush(true);
      await settle();

      expect(await forced).toBe(true);
      expect(store.unsent().size).toBe(0);
    });

    it('should keep the ticks and leave the backend alone after a 429', async () => {
      setDone.mockImplementationOnce(() => {
        connection.rest('20');
        return Promise.reject(failure(429));
      });
      sync.tick(4, 1, true);
      sync.tick(4, 2, true);
      await settle();
      expect(store.unsent().size).toBe(2);
      expect(sync.waiting()).toBe(true);

      sync.tick(4, 3, true);
      await sync.sync();
      expect(setDone).toHaveBeenCalledOnce();
      expect(loadNotes).not.toHaveBeenCalled();

      await vi.advanceTimersByTimeAsync(20_000);
      await sync.flush();
      expect(store.unsent().size).toBe(0);
    });

    it('should send the ticks on its own once the wait the backend asked for is over', async () => {
      sync.start();
      setDone.mockImplementationOnce(() => {
        connection.rest('60');
        return Promise.reject(failure(429));
      });
      sync.tick(4, 1, true);

      await vi.advanceTimersByTimeAsync(59_000);
      expect(setDone).toHaveBeenCalledOnce();
      expect(loadNotes).not.toHaveBeenCalled();
      expect(store.unsent().size).toBe(1);

      await vi.advanceTimersByTimeAsync(1000 + HEARTBEAT_MS);
      expect(setDone).toHaveBeenCalledTimes(2);
      expect(store.unsent().size).toBe(0);
    });

    it('should send nothing more once the session ended', async () => {
      setDone.mockImplementationOnce(async () => {
        await store.erase();
        throw failure(401);
      });
      sync.tick(4, 1, true);
      sync.tick(4, 2, true);
      await settle();

      expect(setDone).toHaveBeenCalledOnce();
      expect(store.unsent().size).toBe(0);
      expect(show).not.toHaveBeenCalled();
    });
  });

  describe('refreshing', () => {
    it('should send the ticks before it loads anything', async () => {
      cut();
      sync.tick(4, 1, true);
      await settle();
      restoreNetwork();
      const calls: string[] = [];
      setDone.mockImplementation(() => {
        calls.push('send');
        return Promise.resolve({} as NoteItems);
      });
      loadNotes.mockImplementation(() => {
        calls.push('load');
        return Promise.resolve(new Map());
      });

      await sync.sync();

      expect(calls).toEqual(['send', 'load']);
    });

    it('should load every list first, then only those whose row changed', async () => {
      await sync.sync();
      expect(loadList.mock.calls).toEqual([[4], [5]]);
      expect(loadOrders).toHaveBeenCalledOnce();
      expect(store.savedAt()).toBe(Date.now());

      loadList.mockClear();
      await vi.advanceTimersByTimeAsync(1000);
      await sync.sync();
      expect(loadList).not.toHaveBeenCalled();

      loadNotes.mockResolvedValue(
        new Map([
          [4, 'a'],
          [5, 'changed'],
        ]),
      );
      await sync.sync();
      expect(loadList.mock.calls).toEqual([[5]]);
      expect(loadOrders).toHaveBeenCalledOnce();
    });

    it('should load every list again after a while, for what the rows do not show', async () => {
      await sync.sync();
      loadList.mockClear();

      await vi.advanceTimersByTimeAsync(FULL_REFRESH_MS);
      await sync.sync();

      expect(loadList).toHaveBeenCalledTimes(2);
    });

    it('should load every list again once the category order changed', async () => {
      const order = (...ids: string[]): CategoryOrder[] => [
        { type: 'SHOPPING', categories: ids.map((id) => ({ id, name: id, hue: 1 })), counts: {} },
      ];
      store.putOrders(order('A', 'B'));
      await sync.sync();
      loadList.mockClear();

      store.putOrders(order('B', 'A'));
      await sync.sync();

      expect(loadList).toHaveBeenCalledTimes(2);
    });

    it('should ask again for a list it could not load and not call the state confirmed', async () => {
      loadList.mockImplementation((noteId) =>
        noteId === 4 ? Promise.reject(failure(500)) : Promise.resolve(true),
      );
      await sync.sync();
      expect(loadList).toHaveBeenCalledTimes(2);
      expect(store.savedAt()).toBeNull();

      loadList.mockReset();
      loadList.mockResolvedValue(true);
      await sync.sync();
      expect(loadList.mock.calls).toEqual([[4]]);
      expect(store.savedAt()).not.toBeNull();
    });

    it('should end a round at the first call that does not get through', async () => {
      loadList.mockImplementation(() => {
        connection.lost(Date.now());
        return Promise.reject(failure(0));
      });

      await expect(sync.sync()).rejects.toMatchObject({ status: 0 });

      expect(loadList).toHaveBeenCalledOnce();
      expect(store.savedAt()).toBeNull();
    });

    it('should load everything for the next person on the phone', async () => {
      await sync.sync();
      loadList.mockClear();

      await store.erase();
      await store.open('jan');
      await sync.sync();

      expect(loadList).toHaveBeenCalledTimes(2);
    });
  });

  describe('on its own', () => {
    beforeEach(() => sync.start());

    it('should try again every few seconds without network and catch up once it is back', async () => {
      cut();
      sync.tick(4, 1, true);
      await settle();
      const attempts = setDone.mock.calls.length;
      await vi.advanceTimersByTimeAsync(HEARTBEAT_MS * 3);
      expect(setDone.mock.calls.length).toBeLessThanOrEqual(attempts + 3);
      expect(connection.offline()).toBe(true);

      restoreNetwork();
      await vi.advanceTimersByTimeAsync(HEARTBEAT_MS);
      await settle();

      expect(connection.offline()).toBe(false);
      expect(store.unsent().size).toBe(0);
      expect(loadList).toHaveBeenCalledWith(4);
      expect(loadList).toHaveBeenCalledWith(5);
    });

    it('should catch up when the call of a screen finds the network back', async () => {
      await sync.sync();
      loadList.mockClear();
      await vi.advanceTimersByTimeAsync(1000);
      connection.lost(Date.now());
      TestBed.tick();

      connection.reached();
      await settle();

      expect(loadList).toHaveBeenCalledTimes(2);
    });

    it('should refresh in the foreground only', async () => {
      await sync.sync();
      loadNotes.mockClear();

      paused();
      await vi.advanceTimersByTimeAsync(REFRESH_MS * 2);
      expect(loadNotes).not.toHaveBeenCalled();

      resumed();
      await settle();
      expect(loadNotes).toHaveBeenCalledOnce();
      await vi.advanceTimersByTimeAsync(REFRESH_MS + HEARTBEAT_MS);
      expect(loadNotes).toHaveBeenCalledTimes(2);
    });

    it('should look at once when the phone says the network changed', async () => {
      window.dispatchEvent(new Event('offline'));
      await settle();
      expect(loadNotes).toHaveBeenCalledOnce();
      // The request got through, so the hint was wrong.
      expect(connection.offline()).toBe(false);
    });

    it('should ask for nothing while signed out', async () => {
      await store.erase();
      setDone.mockClear();

      await vi.advanceTimersByTimeAsync(REFRESH_MS * 2);
      window.dispatchEvent(new Event('online'));
      await settle();

      expect(loadNotes).not.toHaveBeenCalled();
    });
  });
});
