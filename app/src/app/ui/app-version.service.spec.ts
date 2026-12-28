import { TestBed } from '@angular/core/testing';
import { App } from '@capacitor/app';
import { Capacitor } from '@capacitor/core';
import { PUBLIC_API_URL } from '../../environments/environment';
import { AppVersionService, versionLabel } from './app-version.service';

vi.mock('@capacitor/app', () => ({ App: { getInfo: vi.fn() } }));

describe('AppVersionService', () => {
  afterEach(() => vi.restoreAllMocks());

  it('should show the version of the native build', async () => {
    vi.spyOn(Capacitor, 'isNativePlatform').mockReturnValue(true);
    vi.mocked(App.getInfo).mockResolvedValue({
      version: '1.2.3',
      build: '10203',
      name: '',
      id: '',
    });

    const { label } = TestBed.inject(AppVersionService);
    await vi.waitFor(() => expect(label()).toBe('Capypad 1.2.3'));
  });

  it('should show the name alone in the browser, which has no version', () => {
    expect(TestBed.inject(AppVersionService).label()).toBe('Capypad');
  });

  it('should tell a build with the local backend from one with the public backend', () => {
    expect(versionLabel('1.2.3', PUBLIC_API_URL)).toBe('Capypad 1.2.3');
    expect(versionLabel('1.2.3', 'http://localhost:8080')).toBe('Capypad 1.2.3 · lokalny backend');
    expect(versionLabel(null, '')).toBe('Capypad · lokalny backend');
  });
});
