import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from './auth.service';

/** Lets a signed-in person through, sends everyone else to the login screen. */
export const signedInGuard: CanActivateFn = () =>
  inject(AuthService).signedIn() || inject(Router).parseUrl('/login');

/** Keeps a signed-in person off the login screen. */
export const signedOutGuard: CanActivateFn = () =>
  !inject(AuthService).signedIn() || inject(Router).parseUrl('/');
