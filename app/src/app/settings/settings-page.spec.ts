import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { UpNavigation } from '../ui/up-navigation';
import { Account, AccountService } from '../account/account.service';
import { AuthService } from '../auth/auth.service';
import { NoteSummary, NotesService } from '../notes/notes.service';
import { ConnectionService } from '../offline/connection.service';
import { OfflineStore, UnsentTick } from '../offline/offline-store';
import { SyncService } from '../offline/sync.service';
import { AppVersionService } from '../ui/app-version.service';
import { ThemeName, ThemeService } from '../ui/theme.service';
import { ToastService } from '../ui/toast.service';
import { ListSettingsService } from './list-settings.service';
import { lostChanges, SettingsPage } from './settings-page';

describe('SettingsPage', () => {
  const alone: Account = { name: 'Kuba', email: 'kuba@example.com', avatar: 'capy', partner: null };
  const paired: Account = {
    ...alone,
    partner: { name: 'Edytka', email: 'edytka@example.com', avatar: 'fox' },
  };
  const account = signal<Account | null>(null);
  const accounts = {
    account,
    load: vi.fn(() => Promise.resolve()),
    setAvatar: vi.fn<(kind: string) => Promise<void>>(),
    link: vi.fn<(email: string) => Promise<void>>(),
    unlink: vi.fn<() => Promise<void>>(),
  };
  const signOut = vi.fn(() => Promise.resolve());
  const navigateByUrl = vi.fn(() => Promise.resolve(true));
  const up = vi.fn();
  const show = vi.fn();
  const listSettings = {
    autoCategories: signal(true),
    merge: signal(false),
    doneBottom: signal(true),
    load: vi.fn(() => Promise.resolve()),
    setAutoCategories: vi.fn(() => Promise.resolve()),
    setMerge: vi.fn(() => Promise.resolve()),
    setDoneBottom: vi.fn(() => Promise.resolve()),
  };
  const theme = signal<ThemeName>('capy');
  const themes = { theme, set: vi.fn(() => Promise.resolve()) };
  const summaries = signal<Partial<NoteSummary>[] | null>(null);
  const notes = { summaries, load: vi.fn(() => Promise.resolve()) };

  const unsent = signal<ReadonlyMap<number, UnsentTick>>(new Map());
  const tick = { noteId: 4, itemId: 1, done: true };
  const signedIn = signal(true);
  const flush = vi.fn<(force?: boolean) => Promise<boolean>>();
  const refreshAll = vi.fn(() => Promise.resolve());

  beforeEach(() => {
    vi.clearAllMocks();
    unsent.set(new Map());
    signedIn.set(true);
    flush.mockResolvedValue(true);
    account.set(alone);
    summaries.set(null);
    document.documentElement.dataset['platform'] = 'android';
    TestBed.configureTestingModule({
      imports: [SettingsPage],
      providers: [
        { provide: ListSettingsService, useValue: listSettings },
        { provide: ThemeService, useValue: themes },
        { provide: NotesService, useValue: notes },
        { provide: AccountService, useValue: accounts },
        { provide: AuthService, useValue: { signOut, signedIn } },
        { provide: SyncService, useValue: { flush, refreshAll } },
        { provide: OfflineStore, useValue: { unsent, savedAt: signal(null) } },
        { provide: Router, useValue: { navigateByUrl } },
        { provide: UpNavigation, useValue: { up } },
        { provide: ToastService, useValue: { show } },
        { provide: AppVersionService, useValue: { label: signal('Capypad 1.2.3') } },
      ],
    });
  });

  const render = async () => {
    const fixture = TestBed.createComponent(SettingsPage);
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    const text = () => page.textContent?.replace(/\s+/g, ' ') ?? '';
    const button = (label: string) =>
      [...page.querySelectorAll('button')].find(
        (b) => b.textContent?.trim() === label || b.getAttribute('aria-label') === label,
      ) as HTMLButtonElement | undefined;
    const settle = async () => {
      fixture.detectChanges();
      await fixture.whenStable();
    };
    return { fixture, page, text, button, settle };
  };

  it('should load the account when opened', async () => {
    await render();

    expect(accounts.load).toHaveBeenCalledOnce();
  });

  it('should draw the Android header with an arrow back to the lists', async () => {
    const { page, button, settle } = await render();

    expect(page.querySelector('h1')?.textContent?.trim()).toBe('Ustawienia');
    button('Wstecz')?.click();
    await settle();

    expect(up).toHaveBeenCalledWith('/');
  });

  it('should draw the iOS header with the back label', async () => {
    document.documentElement.dataset['platform'] = 'ios';
    const { button } = await render();

    expect(button('Wstecz')?.textContent).toContain('Listy');
  });

  it('should offer linking when there is no partner', async () => {
    const { page, text, button } = await render();

    expect(text()).toContain('Współdzielenie');
    expect(page.querySelector('input')?.getAttribute('placeholder')).toBe('E-mail partnera');
    expect(button('Połącz')?.disabled).toBe(true);
  });

  it('should link once by the typed address and say so', async () => {
    accounts.link.mockImplementation(() => {
      account.set(paired);
      return Promise.resolve();
    });
    const { page, button, settle } = await render();
    const input = page.querySelector('input') as HTMLInputElement;
    input.value = 'edytka@example.com';
    input.dispatchEvent(new Event('input'));
    await settle();

    button('Połącz')?.click();
    button('Połącz')?.click();
    await settle();

    expect(accounts.link).toHaveBeenCalledOnce();
    expect(accounts.link).toHaveBeenCalledWith('edytka@example.com');
    expect(show).toHaveBeenCalledWith('Połączono z: Edytka');
    // The stored lists name the people, so all of them are loaded again.
    expect(refreshAll).toHaveBeenCalledOnce();
  });

  it('should show the backend message when linking is refused', async () => {
    accounts.link.mockRejectedValue(
      new HttpErrorResponse({
        status: 409,
        error: { detail: 'Ta osoba jest już połączona z kimś innym.' },
      }),
    );
    const { page, button, settle } = await render();
    const input = page.querySelector('input') as HTMLInputElement;
    input.value = 'zajeta@example.com';
    input.dispatchEvent(new Event('input'));
    await settle();

    button('Połącz')?.click();
    await settle();
    await settle();

    expect(show).toHaveBeenCalledWith('Ta osoba jest już połączona z kimś innym.');
    expect(refreshAll).not.toHaveBeenCalled();
    expect(button('Połącz')?.disabled).toBe(false);
  });

  it('should show the partner as connected', async () => {
    account.set(paired);
    const { text } = await render();

    expect(text()).toContain('Edytka');
    expect(text()).toContain('edytka@example.com');
    expect(text()).toContain('Połączono');
  });

  it('should unlink only after confirming', async () => {
    account.set(paired);
    accounts.unlink.mockImplementation(() => {
      account.set(alone);
      return Promise.resolve();
    });
    const { text, button, settle } = await render();

    button('Rozłącz')?.click();
    await settle();
    expect(accounts.unlink).not.toHaveBeenCalled();
    expect(text()).toContain('Wspólne listy wrócą do właścicieli.');

    button('Rozłącz')?.click();
    await settle();

    expect(accounts.unlink).toHaveBeenCalledOnce();
    expect(show).toHaveBeenCalledWith('Rozłączono');
    expect(refreshAll).toHaveBeenCalledOnce();
  });

  it('should keep the pair when the confirmation is cancelled', async () => {
    account.set(paired);
    const { text, button, settle } = await render();

    button('Rozłącz')?.click();
    await settle();
    button('Anuluj')?.click();
    await settle();

    expect(accounts.unlink).not.toHaveBeenCalled();
    expect(text()).not.toContain('Wspólne listy wrócą do właścicieli.');
  });

  it('should mark the current animal and save another one', async () => {
    accounts.setAvatar.mockResolvedValue();
    const { page, button, settle } = await render();

    const checked = page.querySelector('[aria-label="Awatar"] [aria-checked="true"]');
    expect(checked?.textContent).toContain('Kapibara');
    button('Lis')?.click();
    await settle();

    expect(accounts.setAvatar).toHaveBeenCalledWith('fox');
    expect(refreshAll).toHaveBeenCalledOnce();
  });

  it('should lay the sections out in the order of the design', async () => {
    const { page, text } = await render();

    expect([...page.querySelectorAll('.group-title')].map((t) => t.textContent?.trim())).toEqual([
      'Listy',
      'Organizacja',
      'Współdzielenie',
      'Awatar',
      'Wygląd',
      'Konto',
    ]);
    expect(text()).toContain('Capypad 1.2.3');
  });

  it('should show the three list switches from the stored settings', async () => {
    const { page, text } = await render();

    expect(listSettings.load).toHaveBeenCalledOnce();
    const switches = [...page.querySelectorAll('[role="switch"]')];
    expect(switches.map((s) => s.getAttribute('aria-label'))).toEqual([
      'Automatyczne kategorie',
      'Scalaj duplikaty',
      'Odhaczone na dół',
    ]);
    expect(switches.map((s) => s.getAttribute('aria-checked'))).toEqual(['true', 'false', 'true']);
    expect(text()).toContain('Mleko samo trafi do Nabiału');
    expect(text()).toContain('„jajko” i „jajka” to jedna pozycja');
    expect(text()).toContain('Zebrane w osobnej grupie');
    expect(text()).not.toContain('Powiadomienia');
  });

  it('should store a flipped switch', async () => {
    const { button, settle } = await render();

    button('Automatyczne kategorie')?.click();
    button('Scalaj duplikaty')?.click();
    button('Odhaczone na dół')?.click();
    await settle();

    expect(listSettings.setAutoCategories).toHaveBeenCalledWith(false);
    expect(listSettings.setMerge).toHaveBeenCalledWith(true);
    expect(listSettings.setDoneBottom).toHaveBeenCalledWith(false);
  });

  it('should open the categories from the organisation row', async () => {
    const { text, button, settle } = await render();

    expect(text()).toContain('Ułóż jak alejki w swoim sklepie');
    button('Kategorie i kolejność')?.click();
    await settle();

    expect(navigateByUrl).toHaveBeenCalledWith('/settings/categories');
  });

  it('should count the shared lists under the partner', async () => {
    account.set(paired);
    summaries.set([{ shared: true }, { shared: false }, { shared: true }]);
    const { text } = await render();

    expect(notes.load).toHaveBeenCalledOnce();
    expect(text()).toContain('edytka@example.com · 2 wspólne listy');
  });

  it('should inflect the count of shared lists', async () => {
    account.set(paired);
    summaries.set([{ shared: true }]);
    const { text, settle } = await render();
    expect(text()).toContain('1 wspólna lista');

    summaries.set(Array.from({ length: 5 }, () => ({ shared: true })));
    await settle();
    expect(text()).toContain('5 wspólnych list');

    summaries.set([]);
    await settle();
    expect(text()).toContain('0 wspólnych list');
  });

  it('should offer the three themes and apply the chosen one', async () => {
    const { page, text, button, settle } = await render();

    expect(text()).toContain('brąz i pomarańcz');
    expect(text()).toContain('granat i mięta');
    expect(text()).toContain('czerń i bursztyn');
    const checked = page.querySelector('[aria-label="Motyw"] [aria-checked="true"]');
    expect(checked?.textContent).toContain('Kapibara');
    button('Motyw Noc')?.click();
    await settle();

    expect(themes.set).toHaveBeenCalledWith('noc');
  });

  it('should sign out and go to the login screen', async () => {
    const { button, settle } = await render();

    button('Wyloguj')?.click();
    await settle();

    expect(signOut).toHaveBeenCalledOnce();
    expect(navigateByUrl).toHaveBeenCalledWith('/login', { replaceUrl: true });
    expect(flush).not.toHaveBeenCalled();
  });

  it('should send the unsent ticks before signing out', async () => {
    unsent.set(new Map([[1, tick]]));
    let sent!: () => void;
    flush.mockReturnValue(new Promise((resolve) => (sent = () => resolve(true))));
    const { button, settle } = await render();

    button('Wyloguj')?.click();
    await settle();
    expect(flush).toHaveBeenCalledExactlyOnceWith(true);
    expect(button('Wysyłanie zmian…')?.disabled).toBe(true);
    expect(signOut).not.toHaveBeenCalled();

    unsent.set(new Map());
    sent();
    await settle();
    await settle();

    expect(signOut).toHaveBeenCalledOnce();
  });

  it('should ask before signing out would lose ticks that cannot be sent', async () => {
    unsent.set(new Map([[1, tick]]));
    flush.mockResolvedValue(false);
    const { text, button, settle } = await render();

    button('Wyloguj')?.click();
    await settle();
    await settle();
    expect(text()).toContain('Wylogować mimo to?');
    expect(text()).toContain('1 niewysłana zmiana przepadnie.');
    expect(signOut).not.toHaveBeenCalled();

    button('Anuluj')?.click();
    await settle();
    expect(text()).not.toContain('Wylogować mimo to?');

    button('Wyloguj')?.click();
    await settle();
    await settle();
    button('Wyloguj')?.click();
    await settle();
    expect(signOut).toHaveBeenCalledOnce();
  });

  it('should drop the question once the ticks are sent after all', async () => {
    unsent.set(new Map([[1, tick]]));
    flush.mockResolvedValue(false);
    const { text, button, settle } = await render();
    button('Wyloguj')?.click();
    await settle();
    await settle();

    unsent.set(new Map());
    await settle();

    expect(text()).not.toContain('Wylogować mimo to?');
    expect(signOut).not.toHaveBeenCalled();
  });

  it('should not sign out twice when the session ends while the ticks are sent', async () => {
    unsent.set(new Map([[1, tick]]));
    flush.mockImplementation(() => {
      signedIn.set(false);
      unsent.set(new Map());
      return Promise.resolve(false);
    });
    const { button, settle } = await render();

    button('Wyloguj')?.click();
    await settle();
    await settle();

    expect(signOut).not.toHaveBeenCalled();
  });

  it('should count the changes in Polish', () => {
    expect(lostChanges(3)).toBe('3 niewysłane zmiany przepadną.');
    expect(lostChanges(5)).toBe('5 niewysłanych zmian przepadnie.');
  });

  it('should lock the partner and the avatar without network and load them once it is back', async () => {
    const connection = TestBed.inject(ConnectionService);
    connection.lost(Date.now());
    account.set(paired);
    const { page, button, settle } = await render();

    expect(accounts.load).not.toHaveBeenCalled();
    expect(button('Rozłącz')?.disabled).toBe(true);
    expect(button('Lis')?.disabled).toBe(true);
    expect(button('Motyw Noc')?.disabled).toBe(false);
    expect(button('Wyloguj')?.disabled).toBe(false);

    account.set(null);
    await settle();
    expect(page.textContent).toContain('Widoczne po połączeniu z internetem');

    connection.reached();
    await settle();
    expect(accounts.load).toHaveBeenCalledOnce();
  });
});
