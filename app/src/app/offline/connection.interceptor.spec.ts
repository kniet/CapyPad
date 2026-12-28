import {
  HttpClient,
  HttpErrorResponse,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom, Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { connectionInterceptor, REQUEST_TIMEOUT_MS } from './connection.interceptor';
import { ConnectionService, DEFAULT_REST_MS, isOffline, MAX_REST_MS } from './connection.service';

describe('connectionInterceptor', () => {
  const url = `${environment.apiUrl}/api/notes`;
  let http: HttpClient;
  let backend: HttpTestingController;
  let connection: ConnectionService;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([connectionInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
    connection = TestBed.inject(ConnectionService);
  });

  afterEach(() => {
    backend.verify();
    vi.useRealTimers();
  });

  /** The error of a call answered with the status and the content type. */
  const failed = async (status: number, type?: string, headers: Record<string, string> = {}) => {
    const answer = firstValueFrom(http.get(url)).catch((error: unknown) => error);
    backend.expectOne(url).flush(type?.includes('html') ? '<html></html>' : null, {
      status,
      statusText: 'x',
      headers: type ? { 'Content-Type': type, ...headers } : headers,
    });
    return (await answer) as HttpErrorResponse;
  };

  it('should be offline after a call that got no answer and online after the next that did', async () => {
    const answer = firstValueFrom(http.get(url)).catch((error: unknown) => error);
    backend.expectOne(url).error(new ProgressEvent('error'));
    expect(isOffline(await answer)).toBe(true);
    expect(connection.offline()).toBe(true);

    http.get(url).subscribe();
    backend.expectOne(url).flush([]);
    expect(connection.offline()).toBe(false);
  });

  it('should give up a call that hangs', async () => {
    const answer = firstValueFrom(http.get(url)).catch((error: unknown) => error);
    const request = backend.expectOne(url);

    await vi.advanceTimersByTimeAsync(REQUEST_TIMEOUT_MS);

    expect(isOffline(await answer)).toBe(true);
    expect(request.cancelled).toBe(true);
    expect(connection.offline()).toBe(true);
  });

  it('should treat the preview, a POST that changes nothing, like any other call', async () => {
    const preview = `${url}/4/items/preview`;
    const answer = firstValueFrom(http.post(preview, { content: 'jajko' })).catch(
      (error: unknown) => error,
    );
    const request = backend.expectOne({ method: 'POST', url: preview });

    await vi.advanceTimersByTimeAsync(REQUEST_TIMEOUT_MS);

    expect(isOffline(await answer)).toBe(true);
    expect(request.cancelled).toBe(true);
    http.post(preview, { content: 'jajko' }).subscribe();
    backend.expectOne(preview).flush({ category: 'DAIRY', duplicate: null });
    expect(connection.offline()).toBe(false);
  });

  it.each([
    [502, 'text/html'],
    [503, 'text/html'],
    [504, undefined],
    [521, 'text/html'],
    [526, 'text/html; charset=UTF-8'],
    [500, 'text/plain'],
    [403, 'text/html'],
    [404, 'text/html'],
  ])(
    'should take %i as %s, written by something in between, for no connection',
    async (status, type) => {
      expect((await failed(status, type)).status).toBe(0);
      expect(connection.offline()).toBe(true);
    },
  );

  it('should take the page of a captive portal for no connection', async () => {
    const parseError = new HttpErrorResponse({ status: 200, url, error: new SyntaxError('<') });
    const intercepted = TestBed.runInInjectionContext(() =>
      connectionInterceptor(
        { url } as never,
        () => new Observable((subscriber) => subscriber.error(parseError)),
      ),
    );

    const error = await firstValueFrom(intercepted).catch((caught: unknown) => caught);

    expect(isOffline(error)).toBe(true);
  });

  it.each([
    [400, 'application/problem+json'],
    [401, 'application/problem+json'],
    [404, 'application/problem+json'],
    [500, 'application/problem+json'],
    [413, 'text/html'],
    [304, undefined],
  ])('should leave %i as %s, an answer of the backend, alone', async (status, type) => {
    expect((await failed(status, type)).status).toBe(status);
    expect(connection.offline()).toBe(false);
  });

  it('should rest as long as a 429 says, by default when it does not and never for ever', async () => {
    await failed(429, undefined, { 'Retry-After': '40' });
    expect(connection.offline()).toBe(false);
    await vi.advanceTimersByTimeAsync(39_000);
    expect(connection.resting()).toBe(true);
    await vi.advanceTimersByTimeAsync(1000);
    expect(connection.resting()).toBe(false);

    await failed(429);
    await vi.advanceTimersByTimeAsync(DEFAULT_REST_MS - 1);
    expect(connection.resting()).toBe(true);
    await vi.advanceTimersByTimeAsync(1);
    expect(connection.resting()).toBe(false);

    await failed(429, undefined, { 'Retry-After': new Date(Date.now() + 60_000).toUTCString() });
    await vi.advanceTimersByTimeAsync(58_000);
    expect(connection.resting()).toBe(true);

    await failed(429, undefined, { 'Retry-After': '999999' });
    await vi.advanceTimersByTimeAsync(MAX_REST_MS);
    expect(connection.resting()).toBe(false);
  });

  it.each([
    [1000, true],
    [REQUEST_TIMEOUT_MS - 1000, false],
  ])(
    'should judge a call that hung while another got through after %i ms',
    async (after, offline) => {
      const hanging = firstValueFrom(http.get(url)).catch((error: unknown) => error);
      backend.expectOne(url);
      await vi.advanceTimersByTimeAsync(after);
      http.get(`${url}/4`).subscribe();
      backend.expectOne(`${url}/4`).flush({});

      await vi.advanceTimersByTimeAsync(REQUEST_TIMEOUT_MS - after);

      expect(isOffline(await hanging)).toBe(true);
      expect(connection.offline()).toBe(offline);
    },
  );

  it('should give the login all the time it needs', async () => {
    http.post(`${environment.apiUrl}/api/auth/google`, {}).subscribe();
    const request = backend.expectOne(`${environment.apiUrl}/api/auth/google`);

    await vi.advanceTimersByTimeAsync(REQUEST_TIMEOUT_MS * 2);

    expect(request.cancelled).toBe(false);
    request.flush({});
  });
});
