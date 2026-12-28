import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../environments/environment';
import { AuthService } from '../auth/auth.service';
import { AccountService } from './account.service';

describe('AccountService', () => {
  const url = `${environment.apiUrl}/api/account`;
  const alone = { name: 'Kuba', email: 'kuba@example.com', avatar: 'CAPY', partner: null };
  const paired = {
    ...alone,
    partner: { name: 'Edytka', email: 'edytka@example.com', avatar: 'FOX' },
  };
  let accounts: AccountService;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    accounts = TestBed.inject(AccountService);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it('should load the account with the animals in the app spelling', async () => {
    const loading = accounts.load();
    backend.expectOne(url).flush(paired);
    await loading;

    expect(accounts.account()).toEqual({
      name: 'Kuba',
      email: 'kuba@example.com',
      avatar: 'capy',
      partner: { name: 'Edytka', email: 'edytka@example.com', avatar: 'fox' },
    });
  });

  it('should not show the account of one session in the next', async () => {
    const token = signal('ola');
    TestBed.resetTestingModule().configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { token } },
      ],
    });
    accounts = TestBed.inject(AccountService);
    backend = TestBed.inject(HttpTestingController);
    const loading = accounts.load();
    backend.expectOne(url).flush(paired);
    await loading;
    expect(accounts.account()).not.toBeNull();

    token.set('jan');

    expect(accounts.account()).toBeNull();
  });

  it('should send the chosen avatar in the backend spelling', async () => {
    const saving = accounts.setAvatar('fox');
    const request = backend.expectOne(url);
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({ avatar: 'FOX' });
    request.flush({ ...alone, avatar: 'FOX' });
    await saving;

    expect(accounts.account()?.avatar).toBe('fox');
  });

  it('should link by the typed address and keep the partner', async () => {
    const linking = accounts.link(' edytka@example.com ');
    const request = backend.expectOne(`${url}/partner`);
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ email: 'edytka@example.com' });
    request.flush(paired);
    await linking;

    expect(accounts.account()?.partner?.name).toBe('Edytka');
  });

  it('should reject when the backend refuses the link and keep the account', async () => {
    const linking = accounts.link('obcy@example.com');
    backend
      .expectOne(`${url}/partner`)
      .flush({ detail: 'Ten adres nie ma dostępu do CapyPad.' }, { status: 422, statusText: 'x' });

    await expect(linking).rejects.toMatchObject({ status: 422 });
    expect(accounts.account()).toBeNull();
  });

  it('should forget the partner after unlinking', async () => {
    const loading = accounts.load();
    backend.expectOne(url).flush(paired);
    await loading;

    const unlinking = accounts.unlink();
    const request = backend.expectOne(`${url}/partner`);
    expect(request.request.method).toBe('DELETE');
    request.flush(null, { status: 204, statusText: 'No Content' });
    await unlinking;

    expect(accounts.account()?.partner).toBeNull();
  });
});
