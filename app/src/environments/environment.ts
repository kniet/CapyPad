import { Capacitor } from '@capacitor/core';

/** The address of the backend for everyone but a developer. */
export const PUBLIC_API_URL = 'https://capypad.sigma-kuba.top';

/**
 * Where the backend is, decided when the app starts:
 *
 * - Served by `ng serve` (port 4200, in the browser or the emulator's live reload): same origin, `proxy.conf.json`
 *   forwards `/api` to localhost:8080, so neither CORS nor the host's LAN address matter.
 * - Installed as a debug build (`debuggable`, which only the native side can say): `adb reverse tcp:8080 tcp:8080` maps
 *   the emulator's localhost:8080 to the computer's. The WebView refuses plain HTTP to a private address such as
 *   10.0.2.2 from its https://localhost page, but http://localhost counts as secure, so the call goes through.
 * - Anything else: the public backend. A release cannot be debuggable, so none can end up with a local address.
 */
export function apiUrlFor(port: string, debugBuild: boolean): string {
  if (port === '4200') {
    return '';
  }
  return debugBuild ? 'http://localhost:8080' : PUBLIC_API_URL;
}

export const environment = {
  apiUrl: apiUrlFor(window.location.port, Capacitor.DEBUG === true),
  /**
   * The OAuth client ID of type "Web application" from Google Cloud Console. Both platforms sign in with it as the
   * server client, so the ID token's audience is this ID: it must be listed in the backend's
   * `capypad.auth.google-client-ids`.
   */
  googleWebClientId: '977234589425-6ml2s5pab4f2kjcsml8li42b6solcpds.apps.googleusercontent.com',
  /** The client ID of type "iOS", tied to the bundle ID; `Info.plist` holds it reversed as a URL scheme. */
  googleIosClientId: '977234589425-d8kor7dfap4e1li8u7lv0qsh8k7g525t.apps.googleusercontent.com',
};
