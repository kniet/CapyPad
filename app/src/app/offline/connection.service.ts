import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, signal } from '@angular/core';

/** How long to rest after a 429 that does not say, such as one of a proxy in front of the backend. */
export const DEFAULT_REST_MS = 15_000;
/** The longest rest a `Retry-After` can ask for. */
export const MAX_REST_MS = 5 * 60_000;

/** How long an answer proves that the backend can be reached, against a request that failed after it. */
const RECENT_MS = 5000;

/** Whether a call failed because the backend was not reached, as `connectionInterceptor` marks it. */
export function isOffline(error: unknown): boolean {
  return error instanceof HttpErrorResponse && error.status === 0;
}

/**
 * Whether the backend can be reached, judged by what happened to the last request (`connectionInterceptor` reports each
 * one). `navigator.onLine` is only the first guess: a phone in a shop has a network that carries nothing, and the
 * network may be fine while the server is down.
 */
@Injectable({ providedIn: 'root' })
export class ConnectionService {
  private readonly unreachable = signal(!navigator.onLine);
  private reachedAt = 0;
  private failedAt = 0;
  private restUntil = 0;

  readonly offline = this.unreachable.asReadonly();

  /** When a request last failed to reach the backend; what was loaded before may have changed since. */
  get lostAt(): number {
    return this.failedAt;
  }

  /** The backend answered, whatever it said. */
  reached(): void {
    this.reachedAt = Date.now();
    this.unreachable.set(false);
  }

  /**
   * A request sent at `sentAt` got no answer. It says nothing when another one was answered meanwhile, just now: a
   * request may hang for seconds before it is given up.
   */
  lost(sentAt: number): void {
    if (sentAt < this.reachedAt && Date.now() - this.reachedAt < RECENT_MS) {
      return;
    }
    this.failedAt = Date.now();
    this.unreachable.set(true);
  }

  /** The backend asked for fewer requests: `retryAfter` holds seconds or a date, or `null` when it cannot be read. */
  rest(retryAfter: string | null): void {
    const wanted =
      retryAfter === null
        ? NaN
        : /^\d+$/.test(retryAfter.trim())
          ? Number(retryAfter) * 1000
          : Date.parse(retryAfter) - Date.now();
    const wait = Number.isNaN(wanted)
      ? DEFAULT_REST_MS
      : Math.min(Math.max(wanted, 1000), MAX_REST_MS);
    this.restUntil = Date.now() + wait;
  }

  /** Whether the backend still wants to be left alone. */
  resting(): boolean {
    return Date.now() < this.restUntil;
  }
}
