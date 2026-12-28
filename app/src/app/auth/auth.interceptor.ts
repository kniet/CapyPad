import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, from, switchMap, tap, throwError } from 'rxjs';
import { environment } from '../../environments/environment';
import { AuthService } from './auth.service';

const LOGIN_PATH = '/api/auth/google';

/**
 * Carries the bearer token on every call to the backend, and on a 401 drops the session and goes to the login screen.
 * An answer that comes after its session ended belongs to someone who is no longer signed in, so it fails like a call
 * that got none: nothing of it may reach the next person on the phone.
 * The login call itself is left alone: its 401 means a refused Google token, which the login screen shows.
 */
export const authInterceptor: HttpInterceptorFn = (request, next) => {
  if (!request.url.startsWith(`${environment.apiUrl}/api/`) || request.url.endsWith(LOGIN_PATH)) {
    return next(request);
  }
  const auth = inject(AuthService);
  const router = inject(Router);
  const token = auth.token();
  const authorized = token
    ? request.clone({ setHeaders: { Authorization: `Bearer ${token}` } })
    : request;
  const ended = () =>
    new HttpErrorResponse({ status: 0, statusText: 'Session ended', url: request.url });
  return next(authorized).pipe(
    tap(() => {
      if (auth.token() !== token) {
        throw ended();
      }
    }),
    catchError((error: unknown) => {
      if (auth.token() !== token) {
        return throwError(ended);
      }
      if (error instanceof HttpErrorResponse && error.status === 401) {
        // Sent without a session there is none to end, and a login under way must not lose what it has just stored.
        return from(token === null ? Promise.resolve() : auth.signOut()).pipe(
          switchMap(() => from(router.navigateByUrl('/login'))),
          switchMap(() => throwError(() => error)),
        );
      }
      return throwError(() => error);
    }),
  );
};
