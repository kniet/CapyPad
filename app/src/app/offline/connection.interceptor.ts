import { HttpErrorResponse, HttpInterceptorFn, HttpResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, tap, throwError, timeout } from 'rxjs';
import { environment } from '../../environments/environment';
import { ConnectionService } from './connection.service';

/** How long a call may hang, as it does in a shop with poor signal, before it counts as no connection. */
export const REQUEST_TIMEOUT_MS = 10_000;

const LOGIN_PATH = '/api/auth/google';

/**
 * Tells `ConnectionService` after every call to the backend whether it was reached. A call that got no answer, hung, or
 * was answered by something in between (a gateway error of Cloudflare or nginx, the page of a hotel Wi-Fi) fails with
 * status 0, so the rest of the app has one kind of "no connection" to look at.
 */
export const connectionInterceptor: HttpInterceptorFn = (request, next) => {
  if (!request.url.startsWith(`${environment.apiUrl}/api/`)) {
    return next(request);
  }
  const connection = inject(ConnectionService);
  const sentAt = Date.now();
  const answer = next(request);
  // The login waits for Google's keys on the server, and the person watches it.
  const limited = request.url.endsWith(LOGIN_PATH)
    ? answer
    : answer.pipe(timeout({ each: REQUEST_TIMEOUT_MS }));
  return limited.pipe(
    tap((event) => {
      if (event instanceof HttpResponse) {
        connection.reached();
      }
    }),
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse && fromBackend(error)) {
        connection.reached();
        if (error.status === 429) {
          connection.rest(error.headers.get('Retry-After'));
        }
        return throwError(() => error);
      }
      connection.lost(sentAt);
      return throwError(
        () => new HttpErrorResponse({ status: 0, statusText: 'Unreachable', url: request.url }),
      );
    }),
  );
};

/** Whether the backend itself wrote the error; its errors are JSON, those of a proxy or a captive portal are not. */
function fromBackend(error: HttpErrorResponse): boolean {
  const { status } = error;
  const gateway = (status >= 502 && status <= 504) || (status >= 520 && status <= 530);
  // A 2xx here is an answer that is not the JSON asked for.
  if (status === 0 || (status >= 200 && status < 300) || gateway) {
    return false;
  }
  if (status === 413 || status === 429) {
    return true;
  }
  const type = error.headers.get('Content-Type') ?? '';
  return status >= 500 ? type.includes('json') : !type.includes('html');
}
