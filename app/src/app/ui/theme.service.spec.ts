import { TestBed } from '@angular/core/testing';
import { SystemBarsStyle } from '@capacitor/core';
import { Preferences } from '@capacitor/preferences';
import { STATUS_BAR, ThemeService } from './theme.service';

vi.mock('@capacitor/preferences', () => {
  const store = new Map<string, string>();
  return {
    Preferences: {
      get: vi.fn(({ key }: { key: string }) => Promise.resolve({ value: store.get(key) ?? null })),
      set: vi.fn(({ key, value }: { key: string; value: string }) => {
        store.set(key, value);
        return Promise.resolve();
      }),
      clear: vi.fn(() => {
        store.clear();
        return Promise.resolve();
      }),
    },
  };
});

describe('ThemeService', () => {
  const KEY = 'capypad.theme';
  const statusBar = vi.fn<(style: SystemBarsStyle) => Promise<void>>();
  let themes: ThemeService;

  beforeEach(async () => {
    await Preferences.clear();
    vi.mocked(Preferences.set).mockClear();
    history.replaceState(null, '', '/');
    delete document.documentElement.dataset['theme'];
    statusBar.mockReset().mockResolvedValue();
    TestBed.configureTestingModule({ providers: [{ provide: STATUS_BAR, useValue: statusBar }] });
    themes = TestBed.inject(ThemeService);
  });

  it('should start with capy when nothing is stored', async () => {
    await themes.restore();

    expect(themes.theme()).toBe('capy');
    expect(document.documentElement.dataset['theme']).toBe('capy');
  });

  it('should tell the phone the colour of the theme', async () => {
    const meta = document.createElement('meta');
    meta.name = 'theme-color';
    document.head.append(meta);

    await themes.restore();
    expect(meta.content).toBe('#2b1a13');
    await themes.set('grafit');
    expect(meta.content).toBe('#000000');

    meta.remove();
  });

  it('should restore the stored theme', async () => {
    await Preferences.set({ key: KEY, value: 'noc' });

    await themes.restore();

    expect(themes.theme()).toBe('noc');
    expect(document.documentElement.dataset['theme']).toBe('noc');
  });

  it('should fall back to capy when the stored theme is unknown', async () => {
    await Preferences.set({ key: KEY, value: 'sepia' });

    await themes.restore();

    expect(themes.theme()).toBe('capy');
  });

  it('should prefer the address over the stored theme without storing it', async () => {
    await Preferences.set({ key: KEY, value: 'noc' });
    vi.mocked(Preferences.set).mockClear();
    history.replaceState(null, '', '/login?theme=grafit');

    await themes.restore();

    expect(themes.theme()).toBe('grafit');
    expect(Preferences.set).not.toHaveBeenCalled();
  });

  it('should store the chosen theme', async () => {
    await themes.restore();

    await themes.set('noc');

    expect((await Preferences.get({ key: KEY })).value).toBe('noc');
    expect(document.documentElement.dataset['theme']).toBe('noc');
  });

  it('should give the status bar light icons for the dark themes', async () => {
    await themes.restore();
    await themes.set('grafit');

    expect(statusBar.mock.calls).toEqual([[SystemBarsStyle.Dark], [SystemBarsStyle.Dark]]);
  });

  it('should apply the theme even when the status bar refuses its style', async () => {
    statusBar.mockRejectedValue(new Error('not implemented'));

    await themes.restore();

    expect(themes.theme()).toBe('capy');
  });

  it('should leave the status bar alone in the browser, which has none', async () => {
    TestBed.resetTestingModule();

    await expect(TestBed.inject(STATUS_BAR)(SystemBarsStyle.Dark)).resolves.toBeUndefined();
  });
});
