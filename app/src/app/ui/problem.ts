import { HttpErrorResponse } from '@angular/common/http';

/** Shown when the request never reached the backend. */
export const OFFLINE_MESSAGE = 'Brak połączenia';

/**
 * What to tell the person about a failed call: the backend's Polish `detail` from its problem detail, "Brak połączenia"
 * when the backend was not reached at all, and `fallback` for anything else.
 */
export function problemMessage(error: unknown, fallback: string): string {
  if (error instanceof HttpErrorResponse) {
    if (typeof error.error?.detail === 'string') {
      return error.error.detail;
    }
    if (error.status === 0) {
      return OFFLINE_MESSAGE;
    }
  }
  return fallback;
}
