import { inject, Injectable, InjectionToken, signal } from '@angular/core';
import { Capacitor, SystemBars, SystemBarsStyle } from '@capacitor/core';
import { Preferences } from '@capacitor/preferences';

/** A colour direction of the design; its tokens live in `styles.scss` under `[data-theme]`. */
export type ThemeName = 'capy' | 'noc' | 'grafit';

export const THEMES: readonly { name: ThemeName; label: string; description: string }[] = [
  { name: 'capy', label: 'Kapibara', description: 'brąz i pomarańcz' },
  { name: 'noc', label: 'Noc', description: 'granat i mięta' },
  { name: 'grafit', label: 'Grafit', description: 'czerń i bursztyn' },
];

/** `--bg` of each theme in styles.scss, for what the phone draws around the page; `npm run test:scripts` compares. */
export const THEME_COLORS: Record<ThemeName, string> = {
  capy: '#2b1a13',
  noc: '#0b1012',
  grafit: '#000000',
};

/**
 * The icons of the status bar for each theme: every theme is dark, so the icons are light (`Dark` is the style of a
 * dark bar). A light theme would take `SystemBarsStyle.Light`.
 */
const STATUS_BAR_STYLES: Record<ThemeName, SystemBarsStyle> = {
  capy: SystemBarsStyle.Dark,
  noc: SystemBarsStyle.Dark,
  grafit: SystemBarsStyle.Dark,
};

/**
 * Sets the style of the status bar icons. On a phone that is the system bars of Capacitor; in the browser, which has no
 * status bar, it does nothing.
 */
export const STATUS_BAR = new InjectionToken<(style: SystemBarsStyle) => Promise<void>>(
  'STATUS_BAR',
  {
    providedIn: 'root',
    factory: () =>
      Capacitor.isNativePlatform()
        ? (style) => SystemBars.setStyle({ style })
        : () => Promise.resolve(),
  },
);

const THEME_KEY = 'capypad.theme';
const DEFAULT_THEME: ThemeName = 'capy';

/**
 * The chosen theme, kept on the phone and applied as `data-theme` on `<html>` and as `theme-color`, which
 * `BridgeViewController` of the iOS app paints the WebView with.
 */
@Injectable({ providedIn: 'root' })
export class ThemeService {
  private readonly statusBar = inject(STATUS_BAR);
  private readonly current = signal<ThemeName>(DEFAULT_THEME);

  readonly theme = this.current.asReadonly();

  /**
   * Applies the stored theme. `?theme=` in the address wins without being stored, so `ng serve` can show any theme;
   * an unknown value, stored or requested, falls back to Kapibara.
   */
  async restore(): Promise<void> {
    const requested = new URLSearchParams(window.location.search).get('theme');
    const stored = isTheme(requested)
      ? requested
      : (await Preferences.get({ key: THEME_KEY })).value;
    this.apply(isTheme(stored) ? stored : DEFAULT_THEME);
  }

  async set(theme: ThemeName): Promise<void> {
    this.apply(theme);
    await Preferences.set({ key: THEME_KEY, value: theme });
  }

  private apply(theme: ThemeName): void {
    this.current.set(theme);
    document.documentElement.dataset['theme'] = theme;
    document
      .querySelector('meta[name="theme-color"]')
      ?.setAttribute('content', THEME_COLORS[theme]);
    // The icons are a nicety: a bar that refuses the style leaves the theme applied.
    this.statusBar(STATUS_BAR_STYLES[theme]).catch(() => undefined);
  }
}

function isTheme(value: string | null): value is ThemeName {
  return THEMES.some((theme) => theme.name === value);
}
