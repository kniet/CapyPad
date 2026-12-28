import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { SocialLogin } from '@capgo/capacitor-social-login';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { OfflineStore } from '../offline/offline-store';
import { clearSession, readSession, writeSession } from '../storage/session-storage';

/** The app's own bearer token, as `POST /api/auth/google` issues it. */
export interface Session {
  token: string;
  expiresAt: string;
}

/** How long the end of the Google session may take before it counts as failed: the plugin might never answer. */
export const GOOGLE_LOGOUT_MS = 3000;

/** The Google `sub` the token was issued to, or `null` when it cannot be read; the backend checks it, not the app. */
export function personOf(token: string): string | null {
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    const { sub } = JSON.parse(atob(payload)) as { sub?: unknown };
    return typeof sub === 'string' ? sub : null;
  } catch {
    return null;
  }
}

/**
 * Holds the session: signs in with native Google Sign-In, trades the Google ID token for the app's token and keeps it
 * on the phone across restarts (`session-storage`). What `OfflineStore` keeps lives and ends with the session.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly store = inject(OfflineStore);
  private readonly session = signal<Session | null>(null);
  private googleReady: Promise<void> | null = null;
  /** Settles with whether the Google session of the last sign-out is over; never rejects. */
  private googleEnd: Promise<boolean> = Promise.resolve(true);

  readonly token = computed(() => this.session()?.token ?? null);
  readonly signedIn = computed(() => this.token() !== null);

  private readonly asking = signal(false);
  /** Google has the word: its account chooser is open, or was closed without telling the app. */
  readonly askingGoogle = this.asking.asReadonly();

  /** Reads the stored session, dropping it when it has expired. Runs once, before the first route. */
  async restore(): Promise<void> {
    const value = await readSession();
    if (!value) {
      return;
    }
    const stored = JSON.parse(value) as Session;
    if (Date.parse(stored.expiresAt) > Date.now()) {
      await this.start(stored);
    } else {
      await this.signOut();
    }
  }

  /**
   * Signs in with Google and stores the app's token; rejects when the person cancels or the backend refuses. It may also
   * never settle: opening the app from its icon destroys the account chooser of Android, and Google then calls back with
   * nothing. The caller may try again meanwhile.
   */
  async signInWithGoogle(): Promise<void> {
    const idToken = await this.askGoogle();
    const session = await firstValueFrom(
      this.http.post<Session>(`${environment.apiUrl}/api/auth/google`, { idToken }),
    );
    await writeSession(JSON.stringify(session));
    await this.start(session);
  }

  /**
   * Forgets the token and everything stored for the person; the next call to the API needs a new login. The Google
   * session ends too, or the next person on the phone would get in with the account of this one. That runs aside: what
   * the plugin does must not hold up the erasing, and only the next login waits for it.
   */
  async signOut(): Promise<void> {
    this.session.set(null);
    this.googleEnd = this.endGoogle();
    await Promise.all([clearSession(), this.store.erase()]);
  }

  /**
   * Opens the stored data of the person before the first screen may read it. A late login may find someone else signed
   * in: their session ends first, or `authInterceptor` would let an answer to them into the data of the new person.
   */
  private async start(session: Session): Promise<void> {
    const person = personOf(session.token);
    if (person !== this.store.owner()) {
      this.session.set(null);
    }
    if (person !== null) {
      await this.store.open(person);
    }
    this.session.set(session);
  }

  private async askGoogle(): Promise<string> {
    this.asking.set(true);
    try {
      const ended = await this.googleEnd;
      await this.initGoogle();
      const login = await SocialLogin.login({
        provider: 'google',
        // The iOS plugin signs in whoever Google still remembers, without asking, unless told to.
        options: ended ? {} : { forcePrompt: true },
      });
      const idToken =
        login.provider === 'google' && 'idToken' in login.result ? login.result.idToken : null;
      if (!idToken) {
        throw new Error('Google did not return an ID token');
      }
      return idToken;
    } finally {
      this.asking.set(false);
    }
  }

  private async endGoogle(): Promise<boolean> {
    let timer: ReturnType<typeof setTimeout> | undefined;
    const late = new Promise<boolean>((resolve) => {
      timer = setTimeout(() => resolve(false), GOOGLE_LOGOUT_MS);
    });
    const logout = async () => {
      await this.initGoogle();
      await SocialLogin.logout({ provider: 'google' });
      return true;
    };
    try {
      return await Promise.race([logout(), late]);
    } catch {
      return false;
    } finally {
      clearTimeout(timer);
    }
  }

  private initGoogle(): Promise<void> {
    this.googleReady ??= SocialLogin.initialize({
      google: {
        webClientId: environment.googleWebClientId,
        iOSClientId: environment.googleIosClientId,
        // Google then issues the ID token on iOS for the web client too, as on Android.
        iOSServerClientId: environment.googleWebClientId,
        // Only the ID token is needed: skip the extra authorization step, which stock BridgeActivity cannot route.
        skipAuthOnlyAuthorizationAfterSignIn: true,
      },
    }).catch((error: unknown) => {
      this.googleReady = null; // The next login tries again.
      throw error;
    });
    return this.googleReady;
  }
}
