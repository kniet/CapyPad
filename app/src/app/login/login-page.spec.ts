import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { AuthService } from '../auth/auth.service';
import { AppResumeService } from '../ui/app-resume.service';
import { GOOGLE_GRACE_MS, LoginPage } from './login-page';

describe('LoginPage', () => {
  const signInWithGoogle = vi.fn<() => Promise<void>>();
  const navigateByUrl = vi.fn(() => Promise.resolve(true));
  const askingGoogle = signal(false);
  let paused: () => void;
  let resumed: () => void;

  beforeEach(() => {
    signInWithGoogle.mockReset();
    navigateByUrl.mockClear();
    askingGoogle.set(false);
    TestBed.configureTestingModule({
      imports: [LoginPage],
      providers: [
        { provide: AuthService, useValue: { signInWithGoogle, askingGoogle } },
        {
          provide: AppResumeService,
          useValue: {
            onPause: (listener: () => void) => ((paused = listener), () => undefined),
            onResume: (listener: () => void) => ((resumed = listener), () => undefined),
          },
        },
        { provide: Router, useValue: { navigateByUrl } },
      ],
    });
  });

  const render = async () => {
    const fixture = TestBed.createComponent(LoginPage);
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    const button = () => page.querySelector('button') as HTMLButtonElement;
    const alert = () => page.querySelector('[role="alert"]')?.textContent?.trim();
    return { fixture, page, button, alert };
  };

  it('should offer the Google login', async () => {
    const { page, button } = await render();

    expect(page.querySelector('h1')?.textContent).toContain('Capypad');
    expect(button().textContent?.trim()).toBe('Zaloguj przez Google');
  });

  it('should go to the notes when the login succeeds', async () => {
    signInWithGoogle.mockResolvedValue();
    const { fixture, button } = await render();

    button().click();
    await fixture.whenStable();

    expect(signInWithGoogle).toHaveBeenCalledOnce();
    expect(navigateByUrl).toHaveBeenCalledWith('/', { replaceUrl: true });
  });

  it('should ignore a second tap while logging in', async () => {
    signInWithGoogle.mockReturnValue(new Promise(() => undefined));
    const { fixture, button } = await render();

    button().click();
    fixture.detectChanges();
    button().click();
    fixture.detectChanges();

    expect(signInWithGoogle).toHaveBeenCalledOnce();
    expect(button().disabled).toBe(true);
    expect(button().textContent?.trim()).toBe('Logowanie…');
  });

  describe('back in the app without an answer from Google', () => {
    let answer: { resolve: () => void; reject: (error: Error) => void };

    beforeEach(() => {
      signInWithGoogle.mockImplementation(
        () => new Promise<void>((resolve, reject) => (answer = { resolve, reject })),
      );
    });
    afterEach(() => vi.useRealTimers());

    const start = async () => {
      const page = await render();
      vi.useFakeTimers();
      const wait = async (ms: number) => {
        await vi.advanceTimersByTimeAsync(ms);
        page.fixture.detectChanges();
      };
      page.button().click();
      askingGoogle.set(true);
      paused();
      await wait(60_000);
      expect(page.button().disabled).toBe(true);
      return { ...page, wait };
    };

    it('should offer the login again after a moment, and take a second try', async () => {
      const { button, alert, wait } = await start();

      resumed();
      await wait(GOOGLE_GRACE_MS - 1);
      expect(button().disabled).toBe(true);
      await wait(1);
      expect(button().disabled).toBe(false);
      expect(button().textContent?.trim()).toBe('Zaloguj przez Google');
      expect(alert()).toBeUndefined();

      button().click();
      await wait(0);
      expect(signInWithGoogle).toHaveBeenCalledTimes(2);
      expect(button().disabled).toBe(true);
    });

    it('should still go to the lists when the answer comes late', async () => {
      const { wait } = await start();
      resumed();
      await wait(GOOGLE_GRACE_MS);

      answer.resolve();
      await wait(0);

      expect(navigateByUrl).toHaveBeenCalledExactlyOnceWith('/', { replaceUrl: true });
    });

    it('should not let a late failure disturb the second try', async () => {
      const { button, alert, wait } = await start();
      const first = answer;
      resumed();
      await wait(GOOGLE_GRACE_MS);
      button().click();

      first.reject(new Error('cancelled'));
      await wait(0);

      expect(alert()).toBeUndefined();
      expect(button().disabled).toBe(true);
    });

    it('should leave a login alone that only waits for the backend', async () => {
      const { button, wait } = await start();
      resumed();
      askingGoogle.set(false);
      await wait(GOOGLE_GRACE_MS * 3);

      expect(button().disabled).toBe(true);
    });

    it('should wait on while the person is away again', async () => {
      const { button, wait } = await start();
      resumed();
      await wait(GOOGLE_GRACE_MS - 1);
      paused();
      await wait(GOOGLE_GRACE_MS);

      expect(button().disabled).toBe(true);
    });
  });

  it('should show the backend detail when the account is refused', async () => {
    signInWithGoogle.mockRejectedValue(
      new HttpErrorResponse({ status: 403, error: { detail: 'Brak dostępu.' } }),
    );
    const { fixture, button, alert } = await render();

    button().click();
    await fixture.whenStable();

    expect(alert()).toBe('Brak dostępu.');
  });

  it('should show a generic message and enable the button when cancelled', async () => {
    signInWithGoogle.mockRejectedValue(new Error('cancelled'));
    const { fixture, button, alert } = await render();

    button().click();
    await fixture.whenStable();

    expect(alert()).toBe('Nie udało się zalogować. Spróbuj ponownie.');
    expect(button().disabled).toBe(false);
  });
});
