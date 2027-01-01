import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ListSettingsService } from '../settings/list-settings.service';
import { CategoryOrdersService } from '../settings/category-orders.service';
import { ConnectionService } from '../offline/connection.service';
import { OfflineStore } from '../offline/offline-store';
import { AppResumeService } from '../ui/app-resume.service';
import { Toast, ToastAction, ToastService } from '../ui/toast.service';
import { UpNavigation } from '../ui/up-navigation';
import { Item, ItemsService, ListPerson, NoteItems } from './items.service';
import {
  CATEGORIZING_WATCH_MS,
  NotePage,
  POLL_MS,
  PREVIEW_DEBOUNCE_MS,
  UNDO_MS,
} from './note-page';
import { Note, NotesService } from './notes.service';

vi.mock('@capacitor/preferences', () => ({
  Preferences: {
    get: () => Promise.resolve({ value: null }),
    set: () => Promise.resolve(),
    remove: () => Promise.resolve(),
  },
}));

const kuba = { name: 'Kuba', avatar: 'capy' as const, viewer: true, owner: true };
const edytka = { name: 'Edytka', avatar: 'fox' as const, viewer: false, owner: false };

function item(id: number, content: string, done = false, author: ListPerson = kuba): Item {
  return { id, content, category: 'DAIRY', done, author, edited: false };
}

function list(items: Item[], overrides: Partial<NoteItems> = {}): NoteItems {
  return {
    note: { id: 4, name: 'Weekend', type: 'SHOPPING', shared: true, owned: true },
    version: '1-a',
    people: [kuba, edytka],
    categories: [{ id: 'DAIRY', name: 'Nabiał', hue: 235 }],
    groups: items.length ? [{ category: 'DAIRY', items }] : [],
    ...overrides,
  };
}

describe('NotePage', () => {
  const load = vi.fn<(id: number, version?: string) => Promise<NoteItems | null>>();
  const setDone = vi.fn<(id: number, itemId: number, done: boolean) => Promise<NoteItems>>();
  const share = vi.fn();
  const add = vi.fn();
  const preview = vi.fn();
  const remove = vi.fn();
  const restore = vi.fn();
  const edit = vi.fn();
  const clear = vi.fn();
  const rename = vi.fn();
  const removeNote = vi.fn();
  const loadNotes = vi.fn(() => Promise.resolve(new Map<number, string>()));
  const visit = vi.fn(() => Promise.resolve());
  const up = vi.fn();
  const shown = signal<Toast | null>(null);
  const show =
    vi.fn<(message: string, options?: { action?: ToastAction; durationMs?: number }) => void>();
  const dismiss = vi.fn(() => shown.set(null));
  const doneBottom = signal(true);
  const merge = signal(true);
  const autoCategories = signal(true);
  let resumed: () => void;
  let paused: () => void;
  let store: OfflineStore;
  let connection: ConnectionService;

  // Like the real services: what the backend answers goes to the store, where the page reads it.
  const answered =
    <A extends unknown[], T>(
      call: (...args: A) => Promise<T>,
      keep: (answer: T, ...args: A) => void,
    ) =>
    (...args: A) =>
      store.change(Number(args[0]), async () => {
        const answer = await call(...args);
        keep(answer, ...args);
        return answer;
      });
  const putList = (answer: NoteItems) => store.putAnswer(answer);
  const itemsService = {
    load: async (id: number) => {
      const version = store.lists().get(id)?.version;
      const generation = store.generation(id);
      const next = await (version ? load(id, version) : load(id));
      return !next || store.putLoaded(next, generation);
    },
    setDone: answered(setDone, putList),
    add: answered(add, (answer: { items: NoteItems }) => putList(answer.items)),
    preview,
    remove: answered(remove, putList),
    clear: answered(clear, putList),
    restore: answered(restore, putList),
    edit: answered(edit, putList),
    share: answered(share, (note: Note) => store.putNote(note)),
  };

  beforeEach(async () => {
    vi.clearAllMocks();
    shown.set(null);
    // Like the real one: the newest toast replaces the shown one, which hides after its time.
    let hide: ReturnType<typeof setTimeout> | undefined;
    show.mockImplementation((message, options = {}) => {
      clearTimeout(hide);
      shown.set({ message, action: options.action ?? null });
      hide = setTimeout(() => shown.set(null), options.durationMs ?? 2600);
    });
    vi.useFakeTimers();
    doneBottom.set(true);
    document.documentElement.dataset['platform'] = 'android';
    TestBed.configureTestingModule({
      imports: [NotePage],
      providers: [
        {
          provide: ItemsService,
          useValue: itemsService,
        },
        {
          provide: NotesService,
          useValue: {
            load: loadNotes,
            visit,
            rename: answered(rename, (note: Note) => store.putNote(note)),
            remove: answered(removeNote, (_: unknown, id: number) => store.removeList(id)),
          },
        },
        { provide: CategoryOrdersService, useValue: { load: () => Promise.resolve() } },
        {
          provide: ListSettingsService,
          useValue: {
            doneBottom,
            merge,
            autoCategories,
            loaded: signal(true),
            load: () => Promise.resolve(),
          },
        },
        {
          provide: AppResumeService,
          useValue: {
            onResume: (listener: () => void) => ((resumed = listener), () => undefined),
            onPause: (listener: () => void) => ((paused = listener), () => undefined),
          },
        },
        { provide: UpNavigation, useValue: { up } },
        { provide: ToastService, useValue: { show, current: shown, dismiss } },
      ],
    });
    connection = TestBed.inject(ConnectionService);
    store = TestBed.inject(OfflineStore);
    await store.open('kuba');
  });

  afterEach(() => vi.useRealTimers());

  const settle = async (fixture: ComponentFixture<NotePage>) => {
    for (let round = 0; round < 3; round++) {
      await vi.advanceTimersByTimeAsync(0);
      fixture.detectChanges();
    }
  };

  const render = async () => {
    const fixture = TestBed.createComponent(NotePage);
    fixture.componentRef.setInput('noteId', '4');
    fixture.detectChanges();
    await settle(fixture);
    return { fixture, page: fixture.nativeElement as HTMLElement };
  };

  const texts = (page: HTMLElement, selector: string) =>
    [...page.querySelectorAll(selector)].map((element) => element.textContent?.trim());

  it('should show the list with its groups and record the visit', async () => {
    load.mockResolvedValue(
      list([item(1, 'Mleko'), item(2, 'Masło', true), item(3, 'Ser', false, edytka)]),
    );

    const { page } = await render();

    expect(load).toHaveBeenCalledWith(4);
    expect(visit).toHaveBeenCalledWith(4);
    expect(page.querySelector('h1')?.textContent?.trim()).toBe('Weekend');
    expect(page.textContent).toContain('2 z 3 do kupienia · wspólna z partnerem');
    expect(texts(page, '.items-title .name')).toEqual(['Nabiał', 'W koszyku']);
    expect(texts(page, '.items-title .count')).toEqual(['2', '1']);
    expect(page.querySelector('.share')?.textContent).toContain('Wspólna');
    // Only the partner's item carries an author.
    expect(page.querySelectorAll('app-item-row app-avatar').length).toBe(1);
  });

  it('should keep ticked items in place when the person turned that off', async () => {
    doneBottom.set(false);
    load.mockResolvedValue(list([item(1, 'Mleko'), item(2, 'Masło', true)]));

    const { page } = await render();

    expect(texts(page, '.items-title .name')).toEqual(['Nabiał']);
  });

  it('should show the empty state of the design', async () => {
    load.mockResolvedValue(list([], { note: { ...list([]).note, shared: false } }));

    const { page } = await render();

    expect(page.querySelector('.empty')?.textContent).toContain('Lista jest pusta.');
    expect(page.querySelector('.share')?.textContent).toContain('Udostępnij');
  });

  it('should tick an item at once and keep the answer', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko')]));
    let answer!: (value: NoteItems) => void;
    setDone.mockReturnValue(new Promise((resolve) => (answer = resolve)));
    const { fixture, page } = await render();

    page.querySelector<HTMLButtonElement>('.check')!.click();
    fixture.detectChanges();

    expect(setDone).toHaveBeenCalledWith(4, 1, true);
    expect(texts(page, '.items-title .name')).toEqual(['W koszyku']);
    answer(list([item(1, 'Mleko', true)], { version: '2-a' }));
    await settle(fixture);
    expect(page.querySelector('.check')?.getAttribute('aria-checked')).toBe('true');
  });

  it('should send ticks one after another and show the last state throughout', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko'), item(2, 'Ser')]));
    const answers: ((value: NoteItems) => void)[] = [];
    setDone.mockImplementation(() => new Promise((resolve) => answers.push(resolve)));
    const { fixture, page } = await render();
    const checks = () => [...page.querySelectorAll('.check')];

    (checks()[0] as HTMLButtonElement).click();
    fixture.detectChanges();
    (checks()[0] as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(setDone).toHaveBeenCalledExactlyOnceWith(4, 1, true);
    answers[0](list([item(1, 'Mleko', true), item(2, 'Ser')], { version: '2-a' }));
    await settle(fixture);

    expect(checks().map((check) => check.getAttribute('aria-checked'))).toEqual(['true', 'true']);
    expect(setDone).toHaveBeenLastCalledWith(4, 2, true);
    answers[1](list([item(1, 'Mleko', true), item(2, 'Ser', true)], { version: '3-a' }));
    await settle(fixture);
    expect(checks().map((check) => check.getAttribute('aria-checked'))).toEqual(['true', 'true']);
    expect(store.unsent().size).toBe(0);
  });

  it('should undo the tick and say why when the backend refuses', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko')]));
    setDone.mockRejectedValue(new HttpErrorResponse({ status: 400 }));
    const { fixture, page } = await render();

    page.querySelector<HTMLButtonElement>('.check')!.click();
    await settle(fixture);

    expect(page.querySelector('.check')?.getAttribute('aria-checked')).toBe('false');
    expect(show).toHaveBeenCalledWith('Nie udało się zapisać zmiany.');
  });

  describe('without network', () => {
    const unreachable = new HttpErrorResponse({ status: 0 });
    /** Like the interceptor: a call that gets no answer says so to the connection. */
    const cut = () => {
      const fail = () => {
        connection.lost(Date.now());
        return Promise.reject(unreachable);
      };
      load.mockImplementation(fail);
      setDone.mockImplementation(fail);
      connection.lost(Date.now());
    };
    const check = (page: HTMLElement) => page.querySelector<HTMLButtonElement>('.check')!;

    it('should show the stored list at once, without asking for it', async () => {
      store.putAnswer(list([item(1, 'Mleko')]));
      cut();

      const { page } = await render();

      expect(texts(page, '.content')).toEqual(['Mleko']);
      expect(page.querySelector('app-offline-bar')?.textContent).toContain('Brak połączenia');
      expect(load).not.toHaveBeenCalled();
      expect(show).not.toHaveBeenCalled();
    });

    it('should keep the stored list when loading it fails', async () => {
      store.putAnswer(list([item(1, 'Mleko')]));
      load.mockRejectedValue(new HttpErrorResponse({ status: 500 }));

      const { page } = await render();

      expect(texts(page, '.content')).toEqual(['Mleko']);
      expect(up).not.toHaveBeenCalled();
    });

    it('should go back when the list was never stored', async () => {
      cut();

      await render();

      expect(show).toHaveBeenCalledExactlyOnceWith('Tej listy nie ma jeszcze w telefonie');
      expect(up).toHaveBeenCalledExactlyOnceWith('/');
    });

    it('should lock everything but the checkboxes', async () => {
      load.mockResolvedValue(list([item(1, 'Mleko')]));
      const { fixture, page } = await render();
      cut();
      await settle(fixture);

      const disabled = (selector: string) =>
        page.querySelector<HTMLButtonElement | HTMLInputElement>(selector)!.disabled;
      expect(disabled('.share')).toBe(true);
      expect(disabled('.menu')).toBe(true);
      expect(disabled('app-composer input')).toBe(true);
      expect(disabled('app-composer .add')).toBe(true);
      expect(disabled('app-item-row .content')).toBe(true);
      expect(disabled('app-item-row .check')).toBe(false);
    });

    it('should keep and mark a tick, then send it before loading the list', async () => {
      load.mockResolvedValue(list([item(1, 'Mleko')]));
      const { fixture, page } = await render();
      cut();
      await settle(fixture);

      check(page).click();
      await settle(fixture);
      expect(check(page).getAttribute('aria-checked')).toBe('true');
      expect(page.querySelector('.unsent')).not.toBeNull();
      expect(show).not.toHaveBeenCalled();

      const calls: string[] = [];
      setDone.mockImplementation(() => {
        calls.push('send');
        return Promise.resolve(list([item(1, 'Mleko', true)], { version: '2-a' }));
      });
      load.mockImplementation(() => {
        calls.push('load');
        return Promise.resolve(null);
      });
      connection.reached();
      await settle(fixture);
      await settle(fixture);

      expect(calls[0]).toBe('send');
      expect(calls).toContain('load');
      expect(setDone).toHaveBeenLastCalledWith(4, 1, true);
      expect(check(page).getAttribute('aria-checked')).toBe('true');
      expect(page.querySelector('.unsent')).toBeNull();
      expect(page.querySelector<HTMLButtonElement>('.share')!.disabled).toBe(false);
    });

    it('should not let a loaded list overwrite a tick that is not sent yet', async () => {
      load.mockResolvedValue(list([item(1, 'Mleko')]));
      const { fixture, page } = await render();
      setDone.mockRejectedValue(new HttpErrorResponse({ status: 500 }));

      check(page).click();
      await settle(fixture);
      load.mockResolvedValue(
        list([item(1, 'Mleko'), item(2, 'Ser', false, edytka)], { version: '3-a' }),
      );
      await vi.advanceTimersByTimeAsync(POLL_MS);
      await settle(fixture);

      const milk = [...page.querySelectorAll('app-item-row')].find((row) =>
        row.textContent?.includes('Mleko'),
      )!;
      expect(texts(page, '.content')).toContain('Ser');
      expect(milk.querySelector('.check')?.getAttribute('aria-checked')).toBe('true');
      expect(milk.querySelector('.unsent')).not.toBeNull();
    });

    it('should take Cofnij away, which could not bring the item back', async () => {
      load.mockResolvedValue(list([item(1, 'Mleko'), item(2, 'Ser')]));
      remove.mockResolvedValue(list([item(2, 'Ser')], { version: '2-a' }));
      const { fixture } = await render();
      fixture.debugElement
        .query((element) => element.name === 'app-item-row')
        .triggerEventHandler('removed');
      await settle(fixture);
      expect(shown()?.action?.label).toBe('Cofnij');

      cut();
      await settle(fixture);

      expect(shown()).toBeNull();
    });
  });

  it('should leave once when a round finds that the open list is gone', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko')]));
    const { fixture } = await render();

    store.removeList(4);
    await settle(fixture);
    await vi.advanceTimersByTimeAsync(POLL_MS * 2);

    expect(show).toHaveBeenCalledExactlyOnceWith('Lista nie jest już dostępna');
    expect(up).toHaveBeenCalledOnce();
  });

  it('should not complain about the list when signing out empties the store', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko')]));
    const { fixture } = await render();

    await store.erase();
    await settle(fixture);

    expect(show).not.toHaveBeenCalled();
  });

  it('should poll a shared list with its version and tint what the partner changed', async () => {
    load.mockResolvedValueOnce(list([item(1, 'Mleko')]));
    const { fixture, page } = await render();

    load.mockResolvedValueOnce(null);
    await vi.advanceTimersByTimeAsync(POLL_MS);
    expect(load).toHaveBeenLastCalledWith(4, '1-a');

    load.mockResolvedValueOnce(
      list([item(1, 'Mleko'), item(5, 'Jogurt', false, edytka)], { version: '2-a' }),
    );
    await vi.advanceTimersByTimeAsync(POLL_MS);
    await settle(fixture);

    expect(texts(page, '.content')).toEqual(['Mleko', 'Jogurt']);
    expect(page.querySelectorAll('app-item-row.flash').length).toBe(1);
    await vi.advanceTimersByTimeAsync(1600);
    fixture.detectChanges();
    expect(page.querySelectorAll('app-item-row.flash').length).toBe(0);
  });

  it('should not poll a list that is not shared or while the app is in the background', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko')], { note: { ...list([]).note, shared: false } }));
    const { fixture } = await render();
    await vi.advanceTimersByTimeAsync(POLL_MS * 2);
    expect(load).toHaveBeenCalledOnce();
    fixture.destroy();

    load.mockReset();
    load.mockResolvedValue(list([item(1, 'Mleko')]));
    await render();
    paused();
    await vi.advanceTimersByTimeAsync(POLL_MS * 2);
    expect(load).toHaveBeenCalledTimes(1);

    load.mockResolvedValue(null);
    resumed();
    await vi.advanceTimersByTimeAsync(0);
    expect(load).toHaveBeenCalledTimes(2);
  });

  it('should watch a list that is not shared for a while after an add left something in Inne', async () => {
    const alone = { note: { ...list([]).note, shared: false } };
    const withOther = (version: string) =>
      list([], {
        ...alone,
        version,
        groups: [{ category: 'OTHER', items: [{ ...item(5, 'Kalarepa'), category: 'OTHER' }] }],
      });
    load.mockResolvedValueOnce(list([item(1, 'Mleko')], alone));
    add.mockResolvedValue({ items: withOther('2-a'), added: [5], merged: [] });
    const { fixture, page } = await render();

    type(fixture, page, 'kalarepa');
    page.querySelector<HTMLButtonElement>('app-composer .add')!.click();
    await settle(fixture);
    load.mockResolvedValue(null);
    await vi.advanceTimersByTimeAsync(POLL_MS);

    expect(load).toHaveBeenLastCalledWith(4, '2-a');
    await vi.advanceTimersByTimeAsync(CATEGORIZING_WATCH_MS);
    const calls = load.mock.calls.length;
    await vi.advanceTimersByTimeAsync(POLL_MS * 3);
    expect(load).toHaveBeenCalledTimes(calls);
  });

  it('should not watch a list that is not shared after an add that found every category', async () => {
    const alone = { note: { ...list([]).note, shared: false } };
    load.mockResolvedValueOnce(list([item(1, 'Mleko')], alone));
    add.mockResolvedValue({
      items: list([item(1, 'Mleko'), item(5, 'Ser')], { ...alone, version: '2-a' }),
      added: [5],
      merged: [],
    });
    const { fixture, page } = await render();

    type(fixture, page, 'ser');
    page.querySelector<HTMLButtonElement>('app-composer .add')!.click();
    await settle(fixture);
    await vi.advanceTimersByTimeAsync(POLL_MS * 2);

    expect(load).toHaveBeenCalledOnce();
  });

  it('should leave when the shared list is gone', async () => {
    load.mockResolvedValueOnce(list([item(1, 'Mleko')]));
    await render();

    load.mockRejectedValueOnce(new HttpErrorResponse({ status: 404 }));
    await vi.advanceTimersByTimeAsync(POLL_MS);

    expect(show).toHaveBeenCalledWith('Lista nie jest już dostępna');
    expect(up).toHaveBeenCalledWith('/');
  });

  it('should go back to the lists when the list cannot be opened', async () => {
    load.mockRejectedValue(new HttpErrorResponse({ status: 404 }));

    await render();

    expect(show).toHaveBeenCalledWith('Nie udało się otworzyć listy.');
    expect(up).toHaveBeenCalledWith('/');
  });

  it('should switch sharing from the share sheet', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko')], { note: { ...list([]).note, shared: false } }));
    share.mockResolvedValue({ ...list([]).note, shared: true });
    const { fixture, page } = await render();

    page.querySelector<HTMLButtonElement>('.share')!.click();
    fixture.detectChanges();
    const sheet = page.querySelector('app-share-sheet')!;
    expect(sheet.textContent).toContain('Udostępnij listę');
    expect(sheet.textContent).toContain('Współdziel z partnerem');
    expect(sheet.textContent).toContain('Lista jest tylko Twoja');
    expect(sheet.textContent).toContain('Kuba (Ty)');
    expect(sheet.textContent).toContain('Brak dostępu');

    sheet.querySelector<HTMLButtonElement>('[role="switch"]')!.click();
    await settle(fixture);

    expect(share).toHaveBeenCalledWith(4, true);
    expect(sheet.textContent).toContain('Oboje widzicie i edytujecie');
    expect(sheet.textContent).toContain('Może edytować');
  });

  it('should ask who the partner is when the share sheet opens, as they may have linked just now', async () => {
    const mine = { note: { ...list([]).note, shared: false } };
    load.mockResolvedValue(list([item(1, 'Mleko')], { ...mine, people: [kuba] }));
    const { fixture, page } = await render();
    load.mockResolvedValue(list([item(1, 'Mleko')], { ...mine, version: '1-b' }));

    page.querySelector<HTMLButtonElement>('.share')!.click();
    await settle(fixture);

    expect(load).toHaveBeenLastCalledWith(4, '1-a');
    expect(page.querySelector('app-share-sheet')?.textContent).toContain('Współdziel z partnerem');
  });

  it('should point to the settings when there is no partner', async () => {
    load.mockResolvedValue(
      list([item(1, 'Mleko')], { note: { ...list([]).note, shared: false }, people: [kuba] }),
    );
    const { fixture, page } = await render();

    page.querySelector<HTMLButtonElement>('.share')!.click();
    fixture.detectChanges();

    const sheet = page.querySelector('app-share-sheet')!;
    expect(sheet.textContent).toContain('Połącz się z partnerem w Ustawieniach');
    expect(sheet.querySelector('[role="switch"]')).toBeNull();
    expect(sheet.textContent).toContain('Właściciel');
  });

  const type = (fixture: ComponentFixture<NotePage>, page: HTMLElement, text: string) => {
    const input = page.querySelector<HTMLInputElement>('app-composer input')!;
    input.value = text;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    return input;
  };

  it('should ask for the hint once typing pauses and show it above the field', async () => {
    load.mockResolvedValue(list([item(1, 'Jajka', true)]));
    preview.mockResolvedValue({
      category: 'DAIRY',
      duplicate: { id: 1, content: 'Jajka', done: true },
    });
    const { fixture, page } = await render();

    expect(page.querySelector<HTMLInputElement>('app-composer input')?.placeholder).toBe(
      'Dodaj produkt, np. mleko, chleb',
    );
    type(fixture, page, 'chleb, j');
    await vi.advanceTimersByTimeAsync(PREVIEW_DEBOUNCE_MS);
    expect(preview).not.toHaveBeenCalled();
    type(fixture, page, 'chleb, jajko');
    await vi.advanceTimersByTimeAsync(PREVIEW_DEBOUNCE_MS);
    await settle(fixture);

    expect(preview).toHaveBeenCalledExactlyOnceWith(4, 'jajko', undefined);
    expect(page.querySelector('.hint')?.textContent).toContain('Duplikat');
    expect(page.querySelector('.hint')?.textContent).toContain('scalę z „Jajka” i przywrócę');
  });

  it('should ask for the hint again once the list changed', async () => {
    load.mockResolvedValueOnce(list([item(1, 'Mleko')]));
    preview.mockResolvedValue({ category: 'DAIRY', duplicate: null });
    add.mockResolvedValue({
      items: list([item(1, 'Mleko'), item(5, 'Ser')], { version: '2-a' }),
      added: [5],
      merged: [],
    });
    const { fixture, page } = await render();
    const ask = async (text: string) => {
      type(fixture, page, '');
      type(fixture, page, text);
      await vi.advanceTimersByTimeAsync(PREVIEW_DEBOUNCE_MS);
      await settle(fixture);
    };

    await ask('jajko');
    await ask('jajko');
    expect(preview).toHaveBeenCalledTimes(1);

    type(fixture, page, 'ser');
    page.querySelector<HTMLButtonElement>('app-composer .add')!.click();
    await settle(fixture);
    await ask('jajko');
    expect(preview).toHaveBeenCalledTimes(2);

    load.mockResolvedValueOnce(list([item(1, 'Mleko'), item(5, 'Ser')], { version: '3-a' }));
    await vi.advanceTimersByTimeAsync(POLL_MS);
    await settle(fixture);
    await ask('jajko');
    expect(preview).toHaveBeenCalledTimes(3);
  });

  it('should show added items at once, then the answer, a flash and the toast of the design', async () => {
    load.mockResolvedValue(
      list([item(1, 'Mleko')], { note: { ...list([]).note, type: 'PACKING' } }),
    );
    let answer!: (value: unknown) => void;
    add.mockReturnValue(new Promise((resolve) => (answer = resolve)));
    const { fixture, page } = await render();

    expect(page.querySelector<HTMLInputElement>('app-composer input')?.placeholder).toBe(
      'Dodaj rzecz, np. ładowarka',
    );
    type(fixture, page, 'ser, kefir 3,2%');
    page.querySelector<HTMLButtonElement>('app-composer .add')!.click();
    fixture.detectChanges();

    expect(add).toHaveBeenCalledWith(4, ['Ser', 'Kefir 3,2%'], {
      merge: true,
      autoCategories: true,
    });
    expect(page.querySelector<HTMLInputElement>('app-composer input')?.value).toBe('');
    expect(page.textContent).toContain('Kefir 3,2%');
    expect(page.querySelectorAll('app-item-row.flash').length).toBe(2);

    answer({
      items: list([item(1, 'Mleko'), item(5, 'Ser'), item(6, 'Kefir 3,2%')]),
      added: [5, 6],
      merged: [],
    });
    await settle(fixture);

    expect(show).toHaveBeenCalledWith('Dodano 2 pozycje do 1 kategorii');
    expect(page.querySelectorAll('app-item-row').length).toBe(3);
    expect(page.querySelectorAll('app-item-row.flash').length).toBe(2);
  });

  describe('the added item off screen', () => {
    const scrolled = vi.fn<(this: Element, options?: ScrollIntoViewOptions) => void>();

    beforeEach(() => {
      scrolled.mockReset();
      Element.prototype.scrollIntoView = scrolled;
    });

    afterEach(() => {
      Reflect.deleteProperty(Element.prototype, 'scrollIntoView');
      Reflect.deleteProperty(window, 'matchMedia');
    });

    const addCheese = async () => {
      load.mockResolvedValue(list([item(1, 'Mleko')]));
      add.mockReturnValue(new Promise(() => undefined));
      const { fixture, page } = await render();
      type(fixture, page, 'ser');
      page.querySelector<HTMLButtonElement>('app-composer .add')!.click();
      fixture.detectChanges();
      await settle(fixture);
      return page;
    };

    it('should scroll the first added row into view, smoothly', async () => {
      const page = await addCheese();

      expect(scrolled).toHaveBeenCalledWith({ block: 'nearest', behavior: 'smooth' });
      const row = scrolled.mock.contexts[0] as Element;
      expect(row.matches('app-item-row.flash')).toBe(true);
      expect(row.textContent).toContain('Ser');
      expect(page.contains(row)).toBe(true);
    });

    it('should jump without animation when the system asks for less motion', async () => {
      Object.defineProperty(window, 'matchMedia', {
        configurable: true,
        value: (query: string) => ({ matches: query.includes('reduce') }),
      });

      await addCheese();

      expect(scrolled).toHaveBeenCalledWith({ block: 'nearest', behavior: 'auto' });
    });
  });

  it('should take the add back and keep the text when the backend refuses', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko')]));
    add.mockRejectedValue(new HttpErrorResponse({ status: 0 }));
    merge.set(false);
    const { fixture, page } = await render();

    type(fixture, page, 'ser');
    page.querySelector<HTMLButtonElement>('app-composer .add')!.click();
    await settle(fixture);
    merge.set(true);

    expect(add).toHaveBeenCalledWith(4, ['Ser'], { merge: false, autoCategories: true });
    expect(page.querySelectorAll('app-item-row').length).toBe(1);
    expect(page.querySelector<HTMLInputElement>('app-composer input')?.value).toBe('ser');
    expect(show).toHaveBeenCalledWith('Brak połączenia');
  });

  const full = new HttpErrorResponse({
    status: 409,
    error: { detail: 'Na liście może być najwyżej 1000 pozycji.' },
  });

  it('should say why a full list takes no more, take the rows back and keep all that was typed', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko')]));
    let refuse!: (error: unknown) => void;
    add.mockReturnValue(new Promise((_, reject) => (refuse = reject)));
    const { fixture, page } = await render();

    type(fixture, page, 'ser, masło');
    page.querySelector<HTMLButtonElement>('app-composer .add')!.click();
    fixture.detectChanges();
    expect(page.querySelectorAll('app-item-row').length).toBe(3);
    type(fixture, page, 'chl');
    refuse(full);
    await settle(fixture);

    expect(texts(page, '.content')).toEqual(['Mleko']);
    expect(show).toHaveBeenCalledWith('Na liście może być najwyżej 1000 pozycji.');
    expect(page.querySelector<HTMLInputElement>('app-composer input')?.value).toBe(
      'ser, masło, chl',
    );
  });

  it('should keep offering Cofnij for what a full list did not take back', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko'), item(2, 'Ser')]));
    remove
      .mockResolvedValueOnce(list([item(2, 'Ser')], { version: '2-a' }))
      .mockResolvedValueOnce(list([], { version: '3-a' }));
    restore
      .mockResolvedValueOnce(list([item(7, 'Mleko')], { version: '4-a' }))
      .mockRejectedValueOnce(full)
      .mockResolvedValueOnce(list([item(7, 'Mleko'), item(8, 'Ser')], { version: '5-a' }));
    const { fixture, page } = await render();
    for (let deleted = 0; deleted < 2; deleted++) {
      fixture.debugElement
        .query((element) => element.name === 'app-item-row')
        .triggerEventHandler('removed');
      await settle(fixture);
    }

    show.mock.calls.at(-1)![1]!.action!.run();
    await settle(fixture);

    expect(texts(page, '.content')).toEqual(['Mleko']);
    const [message, options] = show.mock.calls.at(-1)!;
    expect(message).toBe('Na liście może być najwyżej 1000 pozycji.');
    expect(options?.action?.label).toBe('Cofnij');

    options!.action!.run();
    await settle(fixture);

    expect(restore).toHaveBeenCalledTimes(3);
    expect(texts(page, '.content')).toEqual(['Mleko', 'Ser']);
  });

  it('should take back only its own rows when an add fails, keeping a tick made meanwhile', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko')]));
    let refuse!: (error: unknown) => void;
    add.mockReturnValue(new Promise((_, reject) => (refuse = reject)));
    setDone.mockReturnValue(new Promise(() => undefined));
    const { fixture, page } = await render();

    type(fixture, page, 'ser');
    page.querySelector<HTMLButtonElement>('app-composer .add')!.click();
    fixture.detectChanges();
    page.querySelector<HTMLButtonElement>('.check')!.click();
    fixture.detectChanges();
    refuse(new HttpErrorResponse({ status: 0 }));
    await settle(fixture);

    expect(texts(page, '.content')).toEqual(['Mleko']);
    expect(page.querySelector('.check')?.getAttribute('aria-checked')).toBe('true');
  });

  it('should bring back only the deleted item when a delete fails, keeping a tick made meanwhile', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko'), item(2, 'Ser')]));
    let refuse!: (error: unknown) => void;
    remove.mockReturnValue(new Promise((_, reject) => (refuse = reject)));
    setDone.mockReturnValue(new Promise(() => undefined));
    const { fixture, page } = await render();

    fixture.debugElement
      .queryAll((element) => element.name === 'app-item-row')
      .find((element) => (element.nativeElement as HTMLElement).textContent?.includes('Mleko'))!
      .triggerEventHandler('removed');
    fixture.detectChanges();
    page.querySelector<HTMLButtonElement>('.check')!.click();
    fixture.detectChanges();
    refuse(new HttpErrorResponse({ status: 0 }));
    await settle(fixture);

    expect(texts(page, '.content')).toEqual(['Mleko', 'Ser']);
    const ser = [...page.querySelectorAll('app-item-row')].find((row) =>
      row.textContent?.includes('Ser'),
    )!;
    expect(ser.querySelector('.check')?.getAttribute('aria-checked')).toBe('true');
    expect(show).toHaveBeenLastCalledWith('Brak połączenia');
  });

  it('should delete at once and bring the item back with Cofnij', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko', true), item(2, 'Ser')]));
    remove.mockResolvedValue(list([item(2, 'Ser')]));
    restore.mockResolvedValue(list([item(2, 'Ser'), item(7, 'Mleko', true)]));
    const { fixture, page } = await render();

    const host = fixture.debugElement
      .queryAll((element) => element.name === 'app-item-row')
      .find((element) => (element.nativeElement as HTMLElement).textContent?.includes('Mleko'))!;
    host.triggerEventHandler('removed');
    fixture.detectChanges();

    expect(remove).toHaveBeenCalledWith(4, 1);
    expect(page.textContent).not.toContain('Mleko');
    const [message, options] = show.mock.calls.at(-1)!;
    expect(message).toBe('Usunięto „Mleko”');
    expect(options?.durationMs).toBe(UNDO_MS);
    expect(options?.action?.label).toBe('Cofnij');

    options!.action!.run();
    await settle(fixture);

    expect(restore).toHaveBeenCalledWith(4, { content: 'Mleko', category: 'DAIRY', done: true });
    expect(page.textContent).toContain('Mleko');
    expect(page.querySelectorAll('app-item-row.flash').length).toBe(1);
  });
  it('should gather deletes while Cofnij is offered into one toast that brings them all back', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko'), item(2, 'Ser'), item(3, 'Kefir')]));
    remove
      .mockResolvedValueOnce(list([item(2, 'Ser'), item(3, 'Kefir')], { version: '2-a' }))
      .mockResolvedValueOnce(list([item(3, 'Kefir')], { version: '3-a' }));
    restore
      .mockResolvedValueOnce(list([item(3, 'Kefir'), item(7, 'Mleko')], { version: '4-a' }))
      .mockResolvedValueOnce(
        list([item(3, 'Kefir'), item(7, 'Mleko'), item(8, 'Ser')], { version: '5-a' }),
      );
    const { fixture, page } = await render();
    const swipeAway = (content: string) =>
      fixture.debugElement
        .queryAll((element) => element.name === 'app-item-row')
        .find((element) => (element.nativeElement as HTMLElement).textContent?.includes(content))!
        .triggerEventHandler('removed');

    swipeAway('Mleko');
    await settle(fixture);
    swipeAway('Ser');
    await settle(fixture);

    const [message, options] = show.mock.calls.at(-1)!;
    expect(message).toBe('Usunięto 2 pozycje');
    expect(options?.action?.label).toBe('Cofnij');
    options!.action!.run();
    await settle(fixture);

    expect(restore).toHaveBeenCalledWith(4, { content: 'Mleko', category: 'DAIRY', done: false });
    expect(restore).toHaveBeenCalledWith(4, { content: 'Ser', category: 'DAIRY', done: false });
    expect(texts(page, '.content')).toEqual(['Kefir', 'Mleko', 'Ser']);
  });

  it('should start a new toast for a delete once Cofnij of the last one is gone', async () => {
    // Not shared, so no poll brings the deleted row back while the time passes.
    const alone = { note: { ...list([]).note, shared: false } };
    load.mockResolvedValue(list([item(1, 'Mleko'), item(2, 'Ser')], alone));
    remove
      .mockResolvedValueOnce(list([item(2, 'Ser')], { ...alone, version: '2-a' }))
      .mockResolvedValueOnce(list([], { ...alone, version: '3-a' }));
    const { fixture } = await render();
    const swipeFirst = () =>
      fixture.debugElement
        .query((element) => element.name === 'app-item-row')
        .triggerEventHandler('removed');

    swipeFirst();
    await vi.advanceTimersByTimeAsync(UNDO_MS);
    await settle(fixture);
    swipeFirst();

    expect(show).toHaveBeenLastCalledWith('Usunięto „Ser”', expect.anything());
  });

  const twoCategories = {
    categories: [
      { id: 'DAIRY', name: 'Nabiał', hue: 235 },
      { id: 'DRINKS', name: 'Napoje', hue: 200 },
    ],
  };

  const openItem = (fixture: ComponentFixture<NotePage>, page: HTMLElement) => {
    page.querySelector<HTMLButtonElement>('app-item-row .content')!.click();
    fixture.detectChanges();
    return page.querySelector('app-item-sheet');
  };

  it('should move an item from its sheet, remember it and tint the row', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko')], twoCategories));
    edit.mockResolvedValue(
      list([{ ...item(1, 'Mleko'), category: 'DRINKS' }], {
        ...twoCategories,
        groups: [{ category: 'DRINKS', items: [{ ...item(1, 'Mleko'), category: 'DRINKS' }] }],
      }),
    );
    const { fixture, page } = await render();

    const sheet = openItem(fixture, page)!;
    expect(sheet.querySelector('h2')?.textContent?.trim()).toBe('Mleko');
    [...sheet.querySelectorAll<HTMLButtonElement>('.pick')]
      .find((row) => row.textContent?.includes('Napoje'))!
      .click();
    await settle(fixture);

    expect(edit).toHaveBeenCalledWith(4, 1, 'Mleko', 'DRINKS');
    expect(show).toHaveBeenCalledWith('Przeniesiono do „Napoje” · zapamiętam');
    expect(page.querySelector('app-item-sheet')).toBeNull();
    expect(texts(page, '.items-title .name')).toEqual(['Napoje']);
    expect(page.querySelectorAll('app-item-row.flash').length).toBe(1);
  });

  it('should keep the item sheet open and say why when the backend refuses the content', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko')], twoCategories));
    edit.mockRejectedValue(
      new HttpErrorResponse({ status: 400, error: { detail: 'Pozycja jest za długa.' } }),
    );
    const { fixture, page } = await render();

    const sheet = openItem(fixture, page)!;
    const field = sheet.querySelector<HTMLInputElement>('input')!;
    field.value = 'x'.repeat(120);
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    sheet.querySelector<HTMLButtonElement>('.save')!.click();
    await settle(fixture);

    expect(edit).toHaveBeenCalledWith(4, 1, 'x'.repeat(120), 'DAIRY');
    expect(show).toHaveBeenCalledWith('Pozycja jest za długa.');
    expect(page.querySelector('app-item-sheet')).not.toBeNull();
  });

  it('should close the sheet of an item the partner deleted meanwhile', async () => {
    load.mockResolvedValueOnce(list([item(1, 'Mleko'), item(2, 'Ser')], twoCategories));
    const { fixture, page } = await render();
    openItem(fixture, page);

    load.mockResolvedValueOnce(list([item(2, 'Ser')], { ...twoCategories, version: '2-a' }));
    await vi.advanceTimersByTimeAsync(POLL_MS);
    await settle(fixture);

    expect(page.querySelector('app-item-sheet')).toBeNull();
    expect(show).toHaveBeenCalledWith('Pozycja została usunięta');
  });

  it('should close the sheet and drop the item when saving finds it deleted', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko'), item(2, 'Ser')], twoCategories));
    edit.mockRejectedValue(new HttpErrorResponse({ status: 404 }));
    const { fixture, page } = await render();

    const sheet = openItem(fixture, page)!;
    [...sheet.querySelectorAll<HTMLButtonElement>('.pick')]
      .find((row) => row.textContent?.includes('Napoje'))!
      .click();
    await settle(fixture);

    expect(page.querySelector('app-item-sheet')).toBeNull();
    expect(show).toHaveBeenLastCalledWith('Pozycja została usunięta');
    expect(texts(page, '.content')).toEqual(['Ser']);
  });

  const openMenu = (fixture: ComponentFixture<NotePage>, page: HTMLElement) => {
    page.querySelector<HTMLButtonElement>('.menu')!.click();
    fixture.detectChanges();
    const sheet = page.querySelector('app-note-menu-sheet')!;
    const button = (label: string) =>
      [...sheet.querySelectorAll<HTMLButtonElement>('button')].find(
        (b) => b.textContent?.trim() === label,
      );
    return { sheet, button };
  };

  it('should rename the list from the menu', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko')]));
    rename.mockResolvedValue({ ...list([]).note, name: 'Majówka' });
    const { fixture, page } = await render();

    const { sheet, button } = openMenu(fixture, page);
    button('Zmień nazwę')!.click();
    fixture.detectChanges();
    const field = sheet.querySelector<HTMLInputElement>('input')!;
    field.value = 'Majówka';
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    button('Zapisz')!.click();
    await settle(fixture);

    expect(rename).toHaveBeenCalledWith(4, 'Majówka');
    expect(page.querySelector('h1')?.textContent?.trim()).toBe('Majówka');
    expect(page.querySelector('app-note-menu-sheet')).toBeNull();
  });

  it('should delete the list after the confirmation and go back to the lists', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko')]));
    removeNote.mockResolvedValue(undefined);
    const { fixture, page } = await render();

    const { button } = openMenu(fixture, page);
    button('Usuń listę')!.click();
    fixture.detectChanges();
    expect(removeNote).not.toHaveBeenCalled();
    button('Usuń listę')!.click();
    await settle(fixture);

    expect(removeNote).toHaveBeenCalledWith(4);
    expect(show).toHaveBeenCalledWith('Usunięto „Weekend”');
    expect(up).toHaveBeenCalledWith('/');
  });

  it('should not offer the partner to delete the list', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko')], { note: { ...list([]).note, owned: false } }));
    const { fixture, page } = await render();

    const { button } = openMenu(fixture, page);

    expect(button('Zmień nazwę')).toBeTruthy();
    expect(button('Usuń listę')).toBeUndefined();
  });

  it('should clear the list after the confirmation and stay on it', async () => {
    load.mockResolvedValue(list([item(1, 'Mleko'), item(2, 'Ser', true)]));
    clear.mockResolvedValue(list([], { version: '2-a' }));
    const { fixture, page } = await render();

    const { button } = openMenu(fixture, page);
    button('Wyczyść listę')!.click();
    fixture.detectChanges();
    expect(clear).not.toHaveBeenCalled();
    button('Wyczyść listę')!.click();
    await settle(fixture);

    expect(clear).toHaveBeenCalledWith(4);
    expect(page.querySelectorAll('app-item-row').length).toBe(0);
    expect(page.textContent).toContain('Lista jest pusta.');
    expect(page.querySelector('app-note-menu-sheet')).toBeNull();
    expect(up).not.toHaveBeenCalled();
  });

  describe('of a type where nothing guesses', () => {
    const other = { id: 'OTHER', name: 'Inne', hue: null };
    const movies = { id: 'MOVIES', name: 'Filmy', hue: 20 };
    const films = (items: Item[]) =>
      list(
        items.map((each) => ({ ...each, category: 'MOVIES' })),
        {
          note: { ...list([]).note, type: 'ENTERTAINMENT', shared: false },
          categories: [movies, other],
          groups: items.length ? [{ category: 'MOVIES', items }] : [],
        },
      );

    it('should add to the category picked above the field and not wait for the AI', async () => {
      load.mockResolvedValue(films([]));
      preview.mockResolvedValue({ category: 'MOVIES', duplicate: null });
      add.mockResolvedValue({ items: films([item(5, 'Diuna')]), added: [5], merged: [] });
      const { fixture, page } = await render();

      const kinds = [...page.querySelectorAll<HTMLButtonElement>('.kind')];
      expect(kinds.map((kind) => kind.textContent?.trim())).toEqual(['Filmy']);
      type(fixture, page, 'diuna');
      kinds[0].click();
      await vi.advanceTimersByTimeAsync(PREVIEW_DEBOUNCE_MS);
      await settle(fixture);
      expect(preview).toHaveBeenCalledExactlyOnceWith(4, 'diuna', 'MOVIES');
      page.querySelector<HTMLButtonElement>('app-composer .add')!.click();
      await settle(fixture);

      expect(add).toHaveBeenCalledWith(4, ['Diuna'], {
        merge: true,
        autoCategories: true,
        category: 'MOVIES',
      });
      expect(page.querySelector('.kind')?.getAttribute('aria-pressed')).toBe('true');
      const asked = load.mock.calls.length;
      await vi.advanceTimersByTimeAsync(POLL_MS * 2);
      expect(load.mock.calls.length).toBe(asked);
    });

    it('should show no heading, no kinds and no category in the toast without categories', async () => {
      const places = (items: Item[]) =>
        list([], {
          note: { ...list([]).note, type: 'TRAVEL', shared: false },
          categories: [other],
          groups: items.length ? [{ category: 'OTHER', items }] : [],
        });
      load.mockResolvedValue(places([item(1, 'Rzym'), item(2, 'Praga', true)]));
      add.mockResolvedValue({
        items: places([item(1, 'Rzym'), item(2, 'Praga', true), item(5, 'Lizbona')]),
        added: [5],
        merged: [],
      });
      const { fixture, page } = await render();

      expect(page.textContent).toContain('1 z 2 do odwiedzenia');
      expect(texts(page, '.items-title .name')).toEqual(['Odwiedzone']);
      expect(page.querySelector('.kind')).toBeNull();
      type(fixture, page, 'lizbona');
      page.querySelector<HTMLButtonElement>('app-composer .add')!.click();
      await settle(fixture);

      expect(show).toHaveBeenLastCalledWith('Dodano „Lizbona”');
    });
  });
});
