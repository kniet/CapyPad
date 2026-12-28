import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import {
  PreloadAllModules,
  provideRouter,
  withComponentInputBinding,
  withPreloading,
  withViewTransitions,
} from '@angular/router';
import { Capacitor } from '@capacitor/core';
import { routes } from './app.routes';
import { authInterceptor } from './auth/auth.interceptor';
import { AuthService } from './auth/auth.service';
import { connectionInterceptor } from './offline/connection.interceptor';
import { SyncService } from './offline/sync.service';
import { ListSettingsService } from './settings/list-settings.service';
import { BackButtonService } from './ui/back-button.service';
import { KeyboardService } from './ui/keyboard.service';
import { applyPlatform } from './ui/platform';
import { slideInterceptor, slideScreens } from './ui/slide';
import { SwipeBackService } from './ui/swipe-back.service';
import { ThemeService } from './ui/theme.service';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideHttpClient(withInterceptors([slideInterceptor, authInterceptor, connectionInterceptor])),
    provideAppInitializer(() => {
      applyPlatform();
      // WebKit on iOS shows `:active` only on a page that listens to touches; the listener does nothing else.
      document.addEventListener('touchstart', () => undefined, { passive: true });
      // The real platform, not the look picked with ?platform=: only native Android has the button and only
      // native iOS a keyboard that covers the page.
      inject(BackButtonService).start(Capacitor.getPlatform());
      inject(KeyboardService).start(Capacitor.getPlatform());
      inject(SwipeBackService).start(Capacitor.getPlatform());
      inject(SyncService).start();
      return Promise.all([
        inject(AuthService).restore(),
        inject(ThemeService).restore(),
        inject(ListSettingsService).load(),
      ]);
    }),
    provideRouter(
      routes,
      withComponentInputBinding(),
      // So the first slide to a screen does not wait for its code.
      withPreloading(PreloadAllModules),
      withViewTransitions({ skipInitialTransition: true, onViewTransitionCreated: slideScreens }),
    ),
  ],
};
