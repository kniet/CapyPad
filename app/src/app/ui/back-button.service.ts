import { Injectable, inject } from '@angular/core';
import { Router } from '@angular/router';
import { App } from '@capacitor/app';
import { Capacitor } from '@capacitor/core';

/** The screens back leaves the app from. */
const ROOTS = new Set(['/', '/login']);

/**
 * The Android system back button. Listening to it switches off Capacitor's own handling, so this does both: the newest
 * open sheet closes first, otherwise the WebView history goes back, and with nowhere to go the app closes, as it would
 * by default. The home and login screens are where the app starts: back there always closes it, whatever history
 * lies behind them.
 */
@Injectable({ providedIn: 'root' })
export class BackButtonService {
  private readonly router = inject(Router);
  private readonly closers: (() => void)[] = [];

  /** Starts listening, on Android only: iOS has no back button. */
  start(platform: string): void {
    if (platform !== 'android') {
      return;
    }
    void App.addListener('backButton', ({ canGoBack }) => this.handle(canGoBack));
  }

  /** Registers what closes an open sheet; the returned function unregisters it. */
  push(close: () => void): () => void {
    this.closers.push(close);
    return () => {
      const index = this.closers.lastIndexOf(close);
      if (index >= 0) {
        this.closers.splice(index, 1);
      }
    };
  }

  /** Whether a sheet covers the screen. */
  covered(): boolean {
    return this.closers.length > 0;
  }

  /** What one press of the back button does. */
  handle(canGoBack: boolean): void {
    const close = this.closers.pop();
    if (close) {
      close();
    } else if (canGoBack && !ROOTS.has(this.router.url)) {
      window.history.back();
    } else if (Capacitor.isNativePlatform()) {
      // Leaving is best effort: a refusal must not surface as an unhandled rejection.
      App.exitApp().catch(() => undefined);
    }
    // In the browser there is no app to close: Capacitor's web App refuses exitApp.
  }
}
