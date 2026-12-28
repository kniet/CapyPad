import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  provideRouter,
  Router,
  RouterStateSnapshot,
  UrlTree,
} from '@angular/router';
import { signedInGuard, signedOutGuard } from './auth.guard';
import { AuthService } from './auth.service';

describe('auth guards', () => {
  const signedIn = signal(false);

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: AuthService, useValue: { signedIn } }],
    });
  });

  const run = (guard: typeof signedInGuard) =>
    TestBed.runInInjectionContext(() =>
      guard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot),
    );
  const url = (result: unknown) => TestBed.inject(Router).serializeUrl(result as UrlTree);

  it('should let a signed-in person in', () => {
    signedIn.set(true);
    expect(run(signedInGuard)).toBe(true);
  });

  it('should send a signed-out person to login', () => {
    signedIn.set(false);
    expect(url(run(signedInGuard))).toBe('/login');
  });

  it('should let a signed-out person see login', () => {
    signedIn.set(false);
    expect(run(signedOutGuard)).toBe(true);
  });

  it('should send a signed-in person from login to the notes', () => {
    signedIn.set(true);
    expect(url(run(signedOutGuard))).toBe('/');
  });
});
