import { Injectable, signal } from '@angular/core';
import { App } from '@capacitor/app';
import { Capacitor } from '@capacitor/core';
import { environment, PUBLIC_API_URL } from '../../environments/environment';

/** "Capypad 1.2.3", and that the backend is a local one when it is; no number in the browser, which has none. */
export function versionLabel(version: string | null, apiUrl: string): string {
  const name = version ? `Capypad ${version}` : 'Capypad';
  return apiUrl === PUBLIC_API_URL ? name : `${name} · lokalny backend`;
}

/** The version for the foot of the settings. The native build took it from `pom.xml`, so it is asked, not repeated. */
@Injectable({ providedIn: 'root' })
export class AppVersionService {
  private readonly text = signal(versionLabel(null, environment.apiUrl));

  readonly label = this.text.asReadonly();

  constructor() {
    if (Capacitor.isNativePlatform()) {
      App.getInfo().then(
        ({ version }) => this.text.set(versionLabel(version, environment.apiUrl)),
        () => undefined,
      );
    }
  }
}
