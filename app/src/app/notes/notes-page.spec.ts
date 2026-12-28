import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { ConnectionService } from '../offline/connection.service';
import { SyncService } from '../offline/sync.service';
import { AppResumeService } from '../ui/app-resume.service';
import { ToastService } from '../ui/toast.service';
import { NotesPage, POLL_MS } from './notes-page';
import { Note, NotesService, NoteSummary } from './notes.service';

vi.mock('@capacitor/app', () => ({ App: { addListener: vi.fn(), exitApp: vi.fn() } }));

const summary = (patch: Partial<NoteSummary>): NoteSummary => ({
  id: 1,
  name: 'Tydzień',
  type: 'SHOPPING',
  shared: false,
  owned: true,
  changed: false,
  people: [],
  itemCount: 0,
  openCount: 0,
  preview: [],
  contents: [],
  ...patch,
});

describe('NotesPage', () => {
  const summaries = signal<NoteSummary[] | null>(null);
  const load = vi.fn(() => Promise.resolve());
  const create = vi.fn<(type: string, name: string) => Promise<Note>>();
  const navigateByUrl = vi.fn(() => Promise.resolve(true));
  const show = vi.fn();
  let resume: (() => void) | null = null;
  let pause: (() => void) | null = null;
  const stopResume = vi.fn();

  const weekend = summary({
    id: 1,
    name: 'Weekend',
    shared: true,
    changed: true,
    people: [
      { name: 'Kuba', avatar: 'capy', viewer: true },
      { name: 'Edytka', avatar: 'fox', viewer: false },
    ],
    itemCount: 5,
    openCount: 4,
    preview: ['Mleko', 'Ser', 'Chleb'],
    contents: ['Mleko', 'Ser', 'Chleb', 'Żółty ser', 'Masło'],
  });
  const done = summary({ id: 2, name: 'Apteka', itemCount: 2, openCount: 0, contents: ['a', 'b'] });
  const trip = summary({ id: 3, name: 'Mazury', type: 'PACKING' });

  beforeEach(() => {
    vi.clearAllMocks();
    summaries.set([weekend, done, trip]);
    resume = null;
    pause = null;
    TestBed.configureTestingModule({
      imports: [NotesPage],
      providers: [
        { provide: NotesService, useValue: { summaries, create } },
        { provide: SyncService, useValue: { sync: load } },
        { provide: Router, useValue: { navigateByUrl } },
        { provide: ToastService, useValue: { show } },
        {
          provide: AppResumeService,
          useValue: {
            onResume: (listener: () => void) => {
              resume = listener;
              return stopResume;
            },
            onPause: (listener: () => void) => {
              pause = listener;
              return () => undefined;
            },
          },
        },
      ],
    });
  });

  const render = async (platform: 'ios' | 'android' = 'android') => {
    document.documentElement.dataset['platform'] = platform;
    const fixture = TestBed.createComponent(NotesPage);
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    const text = () => page.textContent?.replace(/\s+/g, ' ') ?? '';
    const button = (label: string) =>
      [...page.querySelectorAll('button')].find(
        (b) =>
          b.textContent?.replace(/\s+/g, ' ').trim() === label ||
          b.getAttribute('aria-label') === label,
      ) as HTMLButtonElement | undefined;
    const settle = async () => {
      fixture.detectChanges();
      await fixture.whenStable();
    };
    const search = async (query: string) => {
      const input = page.querySelector('input[type="search"]') as HTMLInputElement;
      input.value = query;
      input.dispatchEvent(new Event('input'));
      await settle();
    };
    return { fixture, page, text, button, settle, search };
  };

  it('should open the settings from the iOS ⋯ button under the large title', async () => {
    const { page, button } = await render('ios');

    expect(button('Ustawienia')?.textContent?.trim()).toBe('⋯');
    expect(page.querySelector('h1')?.textContent?.trim()).toBe('Listy');
    button('Ustawienia')?.click();

    expect(navigateByUrl).toHaveBeenCalledWith('/settings');
  });

  it('should open the settings from the Android ⋮ button next to the app name', async () => {
    const { page, button } = await render('android');

    expect(button('Ustawienia')?.textContent?.trim()).toBe('⋮');
    expect(page.querySelector('h1')?.textContent?.trim()).toBe('Capypad');
  });

  it('should ask for the lists every few seconds while in the foreground, keeping the search', async () => {
    // Only the polling interval: the rendering keeps its own timers.
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    try {
      const { search, text } = await render();
      await search('mleko');
      expect(load).toHaveBeenCalledOnce();

      await vi.advanceTimersByTimeAsync(POLL_MS);
      expect(load).toHaveBeenCalledTimes(2);
      expect((document.querySelector('input[type="search"]') as HTMLInputElement).value).toBe(
        'mleko',
      );
      expect(text()).toContain('Weekend');

      pause?.();
      await vi.advanceTimersByTimeAsync(POLL_MS * 2);
      expect(load).toHaveBeenCalledTimes(2);
      expect(show).not.toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });

  it('should not toast every few seconds when the lists cannot be read', async () => {
    // Only the polling interval: the rendering keeps its own timers.
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    try {
      await render();
      load.mockRejectedValue(new Error('offline'));

      await vi.advanceTimersByTimeAsync(POLL_MS * 2);

      expect(load).toHaveBeenCalledTimes(3);
      expect(show).not.toHaveBeenCalled();
    } finally {
      load.mockImplementation(() => Promise.resolve());
      vi.useRealTimers();
    }
  });

  it('should load the lists on entering and again on resume', async () => {
    const { fixture } = await render();
    expect(load).toHaveBeenCalledOnce();

    resume?.();
    expect(load).toHaveBeenCalledTimes(2);

    fixture.destroy();
    expect(stopResume).toHaveBeenCalledOnce();
  });

  it('should group the lists with counts, status and preview', async () => {
    const { page, text } = await render();

    const titles = [...page.querySelectorAll('.folder-title')].map((t) =>
      t.textContent?.replace(/\s+/g, ''),
    );
    expect(titles).toEqual(['Zakupy2', 'Wyjazdy1']);
    expect(page.querySelector('input')?.placeholder).toBe('Szukaj list i produktów');
    expect(text()).toContain('4 do kupienia · Mleko, Ser, Chleb');
    expect(text()).toContain('Wszystko gotowe');
    expect(text()).toContain('Pusta');
  });

  it('should show the pair and the change badge on a shared list only', async () => {
    const { page } = await render();
    const rows = [...page.querySelectorAll('app-note-row')];

    expect(rows[0].querySelectorAll('app-avatar').length).toBe(2);
    expect(rows[0].querySelector('[aria-label="Zmiany"]')).not.toBeNull();
    expect(rows[1].querySelectorAll('app-avatar').length).toBe(0);
    expect(rows[1].querySelector('[aria-label="Zmiany"]')).toBeNull();
  });

  it('should find lists by item content regardless of accents', async () => {
    const { page, text, search } = await render();

    await search('zolty');

    expect(page.querySelectorAll('app-note-row').length).toBe(1);
    expect(text()).toContain('Weekend');
    expect(text()).not.toContain('Wyjazdy');
  });

  it('should say nothing was found', async () => {
    const { text, search } = await render();

    await search('rower');

    expect(text()).toContain('Nic nie znaleziono');
  });

  it('should open a list from its row', async () => {
    const { page } = await render();

    (page.querySelector('app-note-row button') as HTMLButtonElement).click();

    expect(navigateByUrl).toHaveBeenCalledWith('/notes/1');
  });

  it('should count the lists on the iOS bar', async () => {
    const { button, text } = await render('ios');

    expect(text()).toContain('3 listy');
    expect(button('+ Nowa lista')).toBeDefined();
  });

  it('should create a list from the Android button and go to it', async () => {
    create.mockResolvedValue({
      id: 8,
      name: 'Nowe zakupy',
      type: 'SHOPPING',
      shared: false,
      owned: true,
    });
    const { page, button, settle } = await render('android');

    button('+Nowa lista')?.click();
    await settle();
    expect(page.querySelector('[role="dialog"]')?.getAttribute('aria-label')).toBe('Nowa lista');
    button('Utwórz listę')?.click();
    await settle();
    await settle();

    expect(create).toHaveBeenCalledWith('SHOPPING', '');
    expect(show).toHaveBeenCalledWith('Utworzono „Nowe zakupy”');
    expect(navigateByUrl).toHaveBeenCalledWith('/notes/8');
    expect(page.querySelector('[role="dialog"]')).toBeNull();
  });

  it('should tell when the refresh fails', async () => {
    load.mockRejectedValueOnce(new Error('offline'));

    await render();

    expect(show).toHaveBeenCalledWith('Nie udało się odświeżyć list.');
  });

  it('should show the stored lists without network and lock only a new list', async () => {
    const connection = TestBed.inject(ConnectionService);
    load.mockImplementationOnce(() => {
      connection.lost(Date.now());
      return Promise.reject(new HttpErrorResponse({ status: 0 }));
    });
    const { page, text, button, settle } = await render();

    expect(page.querySelector('app-offline-bar')?.textContent).toContain('Brak połączenia');
    expect(text()).toContain('Weekend');
    expect(button('+Nowa lista')?.disabled).toBe(true);
    // The bar says it all.
    expect(show).not.toHaveBeenCalled();

    connection.reached();
    await settle();

    expect(page.querySelector('app-offline-bar')?.textContent).toBe('');
    expect(button('+Nowa lista')?.disabled).toBe(false);
  });

  it('should say why there is nothing when no list was ever stored', async () => {
    TestBed.inject(ConnectionService).lost(Date.now());
    summaries.set(null);
    const { text } = await render();

    expect(text()).toContain('Listy pokażą się po połączeniu z internetem');
  });
});
