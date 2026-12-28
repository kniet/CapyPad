import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Preferences } from '@capacitor/preferences';
import { SocialLogin } from '@capgo/capacitor-social-login';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { OfflineStore } from '../offline/offline-store';
import { NoteSummary } from '../notes/notes.service';
import { authInterceptor } from './auth.interceptor';
import { AuthService, GOOGLE_LOGOUT_MS, personOf } from './auth.service';

vi.mock('@capacitor/preferences', () => {
  const store = new Map<string, string>();
  return {
    Preferences: {
      get: vi.fn(({ key }: { key: string }) => Promise.resolve({ value: store.get(key) ?? null })),
      set: vi.fn(({ key, value }: { key: string; value: string }) => {
        store.set(key, value);
        return Promise.resolve();
      }),
      remove: vi.fn(({ key }: { key: string }) => {
        store.delete(key);
        return Promise.resolve();
      }),
      clear: vi.fn(() => {
        store.clear();
        return Promise.resolve();
      }),
    },
  };
});

vi.mock('@capgo/capacitor-social-login', () => ({
  SocialLogin: {
    initialize: vi.fn(() => Promise.resolve()),
    login: vi.fn(),
    logout: vi.fn(() => Promise.resolve()),
  },
}));

describe('AuthService', () => {
  const future = new Date(Date.now() + 60_000).toISOString();
  const past = new Date(Date.now() - 60_000).toISOString();
  let auth: AuthService;
  let backend: HttpTestingController;

  beforeEach(async () => {
    await Preferences.clear();
    vi.mocked(SocialLogin.logout).mockReset().mockResolvedValue();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    auth = TestBed.inject(AuthService);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  /** A token as the backend issues it, for the person; the signature is not looked at. */
  const tokenOf = (sub: string) => {
    const part = (value: object) =>
      btoa(JSON.stringify(value)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=/g, '');
    return `${part({ alg: 'HS256' })}.${part({ iss: 'capypad', sub })}.signature`;
  };
  const storeSession = (token: string, expiresAt: string) =>
    Preferences.set({ key: 'capypad.session', value: JSON.stringify({ token, expiresAt }) });

  it('should read the person from the token and nothing from a broken one', () => {
    expect(personOf(tokenOf('ola>>??'))).toBe('ola>>??');
    expect(personOf('not-a-token')).toBeNull();
  });

  it('should open the stored lists for the person of the session', async () => {
    await storeSession(tokenOf('ola'), future);

    await auth.restore();

    expect(TestBed.inject(OfflineStore).owner()).toBe('ola');
  });

  it('should erase the stored lists with the session, signed out or expired', async () => {
    const store = TestBed.inject(OfflineStore);
    await storeSession(tokenOf('ola'), future);
    await auth.restore();
    store.tick({ noteId: 4, itemId: 1, done: true });

    await auth.signOut();
    expect(store.owner()).toBeNull();
    expect((await Preferences.get({ key: 'capypad.offline.unsent' })).value).toBeNull();

    await Preferences.set({ key: 'capypad.offline.snapshot', value: '{}' });
    await storeSession(tokenOf('ola'), past);
    await auth.restore();
    expect((await Preferences.get({ key: 'capypad.offline.snapshot' })).value).toBeNull();
  });

  it('should ask Google on iOS for a token the backend knows from Android', async () => {
    vi.mocked(SocialLogin.login).mockRejectedValueOnce(new Error('cancelled'));

    await expect(auth.signInWithGoogle()).rejects.toThrow('cancelled');

    expect(SocialLogin.initialize).toHaveBeenCalledWith({
      google: expect.objectContaining({
        webClientId: environment.googleWebClientId,
        iOSClientId: environment.googleIosClientId,
        iOSServerClientId: environment.googleWebClientId,
      }),
    });
  });

  it('should start signed out when nothing is stored', async () => {
    await auth.restore();

    expect(auth.signedIn()).toBe(false);
  });

  it('should restore a stored session that has not expired', async () => {
    await Preferences.set({
      key: 'capypad.session',
      value: JSON.stringify({ token: 't', expiresAt: future }),
    });

    await auth.restore();

    expect(auth.token()).toBe('t');
  });

  it('should drop a stored session that has expired', async () => {
    await Preferences.set({
      key: 'capypad.session',
      value: JSON.stringify({ token: 't', expiresAt: past }),
    });

    await auth.restore();

    expect(auth.signedIn()).toBe(false);
    expect((await Preferences.get({ key: 'capypad.session' })).value).toBeNull();
  });

  it('should trade the Google ID token for the app token and store it', async () => {
    vi.mocked(SocialLogin.login).mockResolvedValue({
      provider: 'google',
      result: { idToken: 'google-id-token' },
    } as Awaited<ReturnType<typeof SocialLogin.login>>);

    const signIn = auth.signInWithGoogle();
    const request = await vi.waitFor(() =>
      backend.expectOne(`${environment.apiUrl}/api/auth/google`),
    );
    expect(request.request.body).toEqual({ idToken: 'google-id-token' });
    request.flush({ token: 'app-token', expiresAt: future });
    await signIn;

    expect(auth.token()).toBe('app-token');
    expect((await Preferences.get({ key: 'capypad.session' })).value).toContain('app-token');
  });

  it('should tell while Google has not answered yet, which the backend call after it is not', async () => {
    let choose!: (login: Awaited<ReturnType<typeof SocialLogin.login>>) => void;
    vi.mocked(SocialLogin.login).mockReturnValueOnce(
      new Promise((resolve) => (choose = resolve)) as ReturnType<typeof SocialLogin.login>,
    );
    expect(auth.askingGoogle()).toBe(false);

    const signIn = auth.signInWithGoogle();
    expect(auth.askingGoogle()).toBe(true);
    choose({ provider: 'google', result: { idToken: 'google-id-token' } } as Awaited<
      ReturnType<typeof SocialLogin.login>
    >);
    const request = await vi.waitFor(() =>
      backend.expectOne(`${environment.apiUrl}/api/auth/google`),
    );
    expect(auth.askingGoogle()).toBe(false);

    request.flush({ token: 'app-token', expiresAt: future });
    await signIn;
  });

  it('should stay signed out when the backend refuses the Google account', async () => {
    vi.mocked(SocialLogin.login).mockResolvedValue({
      provider: 'google',
      result: { idToken: 'google-id-token' },
    } as Awaited<ReturnType<typeof SocialLogin.login>>);

    const signIn = auth.signInWithGoogle();
    const request = await vi.waitFor(() =>
      backend.expectOne(`${environment.apiUrl}/api/auth/google`),
    );
    request.flush({ code: 'ACCESS_DENIED' }, { status: 403, statusText: 'Forbidden' });

    await expect(signIn).rejects.toMatchObject({ status: 403 });
    expect(auth.signedIn()).toBe(false);
  });

  type Login = Awaited<ReturnType<typeof SocialLogin.login>>;

  /** Google answers and the backend trades the token for one of the person. */
  const signInAs = async (sub: string) => {
    vi.mocked(SocialLogin.login).mockResolvedValueOnce({
      provider: 'google',
      result: { idToken: 'google-id-token' },
    } as Login);
    const signIn = auth.signInWithGoogle();
    const request = await vi.waitFor(() =>
      backend.expectOne(`${environment.apiUrl}/api/auth/google`),
    );
    request.flush({ token: tokenOf(sub), expiresAt: future });
    return signIn;
  };

  it('should end the Google session with its own when signing out', async () => {
    await signInAs('ola');

    await auth.signOut();

    await vi.waitFor(() =>
      expect(SocialLogin.logout).toHaveBeenCalledExactlyOnceWith({ provider: 'google' }),
    );
    await signInAs('jan');
    expect(SocialLogin.login).toHaveBeenLastCalledWith({ provider: 'google', options: {} });
  });

  it.each([
    ['fails', () => Promise.reject(new Error('no provider'))],
    [
      'throws',
      () => {
        throw new Error('no plugin');
      },
    ],
    ['never answers', () => new Promise<void>(() => undefined)],
  ])(
    'should erase everything when the Google logout %s, and make the next login ask for the account',
    async (_, logout) => {
      await signInAs('ola');
      const store = TestBed.inject(OfflineStore);
      store.tick({ noteId: 4, itemId: 1, done: true });
      vi.mocked(SocialLogin.logout).mockImplementation(logout);
      vi.useFakeTimers();
      try {
        await auth.signOut();

        expect(auth.signedIn()).toBe(false);
        expect(store.owner()).toBeNull();
        for (const key of [
          'capypad.session',
          'capypad.offline.unsent',
          'capypad.offline.snapshot',
        ]) {
          expect((await Preferences.get({ key })).value).toBeNull();
        }
        await vi.advanceTimersByTimeAsync(GOOGLE_LOGOUT_MS);
      } finally {
        vi.useRealTimers();
      }

      await signInAs('jan');
      expect(SocialLogin.login).toHaveBeenLastCalledWith({
        provider: 'google',
        options: { forcePrompt: true },
      });
    },
  );

  it('should wait with the next login until the Google session is over', async () => {
    await signInAs('ola');
    let over!: () => void;
    vi.mocked(SocialLogin.logout).mockReturnValue(new Promise((resolve) => (over = resolve)));
    await auth.signOut();
    vi.mocked(SocialLogin.login).mockClear();

    const next = signInAs('jan');
    await new Promise((resolve) => setTimeout(resolve));
    expect(SocialLogin.login).not.toHaveBeenCalled();
    over();
    await next;

    expect(auth.token()).toBe(tokenOf('jan'));
  });

  it('should end the old session before a late login opens the data of someone else', async () => {
    await storeSession(tokenOf('ola'), future);
    await auth.restore();
    const store = TestBed.inject(OfflineStore);
    const http = TestBed.inject(HttpClient);
    const url = `${environment.apiUrl}/api/notes`;
    const answer = firstValueFrom(http.get<NoteSummary[]>(url)).then((summaries) =>
      store.putSummaries(summaries, store.notesGeneration),
    );
    const dropped = expect(answer).rejects.toMatchObject({ status: 0 });
    const asked = backend.expectOne(url);
    // The answer to Ola comes at the worst moment: the store is Jan's already, the session is not yet.
    const open = store.open.bind(store);
    vi.spyOn(store, 'open').mockImplementation(async (owner) => {
      expect(auth.signedIn()).toBe(false);
      await open(owner);
      expect(store.owner()).toBe('jan');
      asked.flush([{ id: 4, name: 'Lista Oli' }]);
      await dropped;
    });

    await signInAs('jan');

    expect(auth.token()).toBe(tokenOf('jan'));
    expect(store.summaries()).toBeNull();
    expect((await Preferences.get({ key: 'capypad.offline.snapshot' })).value).not.toContain('Oli');
  });

  it('should forget the session when signing out', async () => {
    await Preferences.set({
      key: 'capypad.session',
      value: JSON.stringify({ token: 't', expiresAt: future }),
    });
    await auth.restore();

    await auth.signOut();

    expect(auth.signedIn()).toBe(false);
    expect((await Preferences.get({ key: 'capypad.session' })).value).toBeNull();
  });
});
