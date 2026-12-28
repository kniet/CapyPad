import type { CapacitorConfig } from '@capacitor/cli';
import { KeyboardResize } from '@capacitor/keyboard';

const config: CapacitorConfig = {
  // Android only: the bundle ID of iOS is forced by its certificate and stands in the Xcode project.
  appId: 'top.sigmakuba.capypad',
  appName: 'CapyPad',
  webDir: 'dist/app/browser',
  // --bg of the default theme in styles.scss: the WebView before its first frame, as the splash screens around it.
  backgroundColor: '#2b1a13',
  ios: {
    // Only the areas inside a screen scroll. Otherwise WebKit pushes the whole page up when a field gets the focus.
    scrollEnabled: false,
  },
  android: {
    // All but @capacitor/keyboard: Android shrinks the window by itself, and that plugin would take over its insets.
    includePlugins: [
      '@capacitor/app',
      '@capacitor/filesystem',
      '@capacitor/preferences',
      '@capgo/capacitor-secure-storage',
      '@capgo/capacitor-social-login',
    ],
  },
  plugins: {
    // iOS only. The layout makes room for the keyboard itself, see KeyboardService.
    Keyboard: {
      resize: KeyboardResize.None,
    },
    // Every theme is dark: light status bar icons from the first frame, before ThemeService sets them again.
    SystemBars: {
      style: 'DARK',
    },
    SocialLogin: {
      providers: {
        google: true,
        facebook: false,
        apple: false,
        twitter: false,
      },
      logLevel: 1,
    },
  },
};

export default config;
