import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';

describe('authInterceptor', () => {
  const token = signal<string | null>('app-token');
  const signOut = vi.fn(() => Promise.resolve());
  const navigateByUrl = vi.fn(() => Promise.resolve(true));
  let http: HttpClient;
  let backend: HttpTestingController;

  beforeEach(() => {
    token.set('app-token');
    signOut.mockClear();
    navigateByUrl.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { token, signOut } },
        { provide: Router, useValue: { navigateByUrl } },
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it('should send the bearer token when calling the API', () => {
    http.get(`${environment.apiUrl}/api/notes`).subscribe();

    const request = backend.expectOne(`${environment.apiUrl}/api/notes`);
    expect(request.request.headers.get('Authorization')).toBe('Bearer app-token');
    request.flush([]);
  });

  it('should send no header when signed out', () => {
    token.set(null);
    http.get(`${environment.apiUrl}/api/notes`).subscribe();

    const request = backend.expectOne(`${environment.apiUrl}/api/notes`);
    expect(request.request.headers.has('Authorization')).toBe(false);
    request.flush([]);
  });

  it('should send no token when calling the login route', () => {
    http.post(`${environment.apiUrl}/api/auth/google`, { idToken: 'google' }).subscribe();

    const request = backend.expectOne(`${environment.apiUrl}/api/auth/google`);
    expect(request.request.headers.has('Authorization')).toBe(false);
    request.flush({});
  });

  it('should send no token when calling another host', () => {
    http.get('https://example.com/api/notes').subscribe();

    const request = backend.expectOne('https://example.com/api/notes');
    expect(request.request.headers.has('Authorization')).toBe(false);
    request.flush({});
  });

  it('should sign out and go to login when the API answers 401', async () => {
    const response = firstValueFrom(http.get(`${environment.apiUrl}/api/notes`));

    backend
      .expectOne(`${environment.apiUrl}/api/notes`)
      .flush(null, { status: 401, statusText: 'Unauthorized' });

    await expect(response).rejects.toMatchObject({ status: 401 });
    expect(signOut).toHaveBeenCalledOnce();
    expect(navigateByUrl).toHaveBeenCalledWith('/login');
  });

  it('should drop an answer that comes after its session ended', async () => {
    const response = firstValueFrom(http.get(`${environment.apiUrl}/api/notes`));
    const request = backend.expectOne(`${environment.apiUrl}/api/notes`);

    token.set('token-of-someone-else');
    request.flush([{ name: 'Lista' }]);

    await expect(response).rejects.toMatchObject({ status: 0 });
  });

  it('should not sign the next person out for a 401 of the previous one', async () => {
    const response = firstValueFrom(http.get(`${environment.apiUrl}/api/notes`));
    const request = backend.expectOne(`${environment.apiUrl}/api/notes`);

    token.set('token-of-someone-else');
    request.flush(null, { status: 401, statusText: 'Unauthorized' });

    await expect(response).rejects.toMatchObject({ status: 0 });
    expect(signOut).not.toHaveBeenCalled();
    expect(navigateByUrl).not.toHaveBeenCalled();
  });

  it('should only go to login for a 401 of a call sent without a session', async () => {
    token.set(null);
    const response = firstValueFrom(http.get(`${environment.apiUrl}/api/notes`));

    backend
      .expectOne(`${environment.apiUrl}/api/notes`)
      .flush(null, { status: 401, statusText: 'Unauthorized' });

    await expect(response).rejects.toMatchObject({ status: 401 });
    expect(signOut).not.toHaveBeenCalled();
    expect(navigateByUrl).toHaveBeenCalledWith('/login');
  });

  it('should leave the session when the API answers another error', async () => {
    const response = firstValueFrom(http.get(`${environment.apiUrl}/api/notes`));

    backend
      .expectOne(`${environment.apiUrl}/api/notes`)
      .flush(null, { status: 403, statusText: 'Forbidden' });

    await expect(response).rejects.toMatchObject({ status: 403 });
    expect(signOut).not.toHaveBeenCalled();
  });

  it('should leave the session when the login route answers 401', async () => {
    const response = firstValueFrom(
      http.post(`${environment.apiUrl}/api/auth/google`, { idToken: 'bad' }),
    );

    backend
      .expectOne(`${environment.apiUrl}/api/auth/google`)
      .flush(null, { status: 401, statusText: 'Unauthorized' });

    await expect(response).rejects.toMatchObject({ status: 401 });
    expect(signOut).not.toHaveBeenCalled();
  });
});
