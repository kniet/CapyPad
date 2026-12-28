import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { AuthService } from '../auth/auth.service';
import { AppResumeService } from '../ui/app-resume.service';
import { Avatar } from '../ui/avatar';
import { Ripple } from '../ui/ripple';

/** How long after coming back to the app an answer of Google may take before the button works again. */
export const GOOGLE_GRACE_MS = 4000;

/**
 * The login screen in the design's look: the capybara and the fox, the name, and the Google button.
 *
 * Google may never answer (see `AuthService.signInWithGoogle`), so a moment after the person is back in the app without
 * an answer the button works again. The login is not cut off by that: an answer that comes late still signs in.
 */
@Component({
  selector: 'app-login-page',
  imports: [Avatar, Ripple],
  template: `
    <main class="login">
      <div class="pair" aria-hidden="true">
        <app-avatar kind="capy" [size]="88" />
        <app-avatar class="fox" kind="fox" [size]="88" ring="var(--bg)" />
      </div>
      <h1>Capypad</h1>
      <p class="tagline">Listy zakupów i pakowania we dwoje</p>
      <button type="button" appRipple (click)="signIn()" [disabled]="busy()">
        {{ busy() ? 'Logowanie…' : 'Zaloguj przez Google' }}
      </button>
      @if (error(); as message) {
        <p class="error" role="alert">{{ message }}</p>
      }
    </main>
  `,
  styles: `
    .login {
      height: 100dvh;
      overflow-y: auto;
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: safe center;
      gap: 14px;
      padding: calc(env(safe-area-inset-top) + 24px) 24px calc(env(safe-area-inset-bottom) + 24px);
      text-align: center;
    }
    .pair {
      display: flex;
      margin-bottom: 10px;
    }
    .fox {
      margin-left: -16px;
    }
    h1 {
      margin: 0;
      font-size: 40px;
      font-weight: 800;
      letter-spacing: -0.02em;
    }
    .tagline {
      margin: 0 0 18px;
      font-size: 16px;
      color: var(--sub);
    }
    button {
      width: 100%;
      max-width: 360px;
      height: 52px;
      border: none;
      border-radius: var(--input-r);
      background: var(--accent);
      color: var(--accent-ink);
      font-size: 16px;
      font-weight: 700;
      cursor: pointer;
    }
    button:disabled {
      opacity: var(--disabled-opacity);
      cursor: default;
    }
    .error {
      margin: 0;
      max-width: 360px;
      font-size: 14px;
      color: var(--danger);
      text-wrap: pretty;
    }
  `,
})
export class LoginPage {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  /** Moves with every login begun or given up, so what an older one ends with changes nothing on the screen. */
  private attempt = 0;
  private grace: ReturnType<typeof setTimeout> | undefined;

  constructor() {
    const resume = inject(AppResumeService);
    const stopResume = resume.onResume(() => {
      clearTimeout(this.grace);
      this.grace = setTimeout(() => this.giveUp(), GOOGLE_GRACE_MS);
    });
    const stopPause = resume.onPause(() => clearTimeout(this.grace));
    inject(DestroyRef).onDestroy(() => {
      stopResume();
      stopPause();
      clearTimeout(this.grace);
    });
  }

  private giveUp(): void {
    if (this.busy() && this.auth.askingGoogle()) {
      this.attempt++;
      this.busy.set(false);
    }
  }

  protected async signIn(): Promise<void> {
    if (this.busy()) {
      return;
    }
    const attempt = ++this.attempt;
    this.busy.set(true);
    this.error.set(null);
    try {
      await this.auth.signInWithGoogle();
      // Replacing the login screen: back from the lists must not return to it.
      await this.router.navigateByUrl('/', { replaceUrl: true });
    } catch (error) {
      // Stringified: the Android console prints objects as [object Object].
      console.error(
        'Login failed',
        error instanceof HttpErrorResponse ? error.message : String(error),
      );
      if (attempt === this.attempt) {
        this.error.set(messageOf(error));
      }
    } finally {
      if (attempt === this.attempt) {
        this.busy.set(false);
      }
    }
  }
}

/** The backend's Polish `detail` when it refused the login, a generic message otherwise. */
export function messageOf(error: unknown): string {
  if (error instanceof HttpErrorResponse && typeof error.error?.detail === 'string') {
    return error.error.detail;
  }
  return 'Nie udało się zalogować. Spróbuj ponownie.';
}
