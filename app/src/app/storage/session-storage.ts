import { Capacitor } from '@capacitor/core';
import { Preferences } from '@capacitor/preferences';
import { SecureStorage } from '@capgo/capacitor-secure-storage';

/** Where the session is on Android and in the browser, and where versions up to 0.2.2 kept it on iOS too. */
export const SESSION_KEY = 'capypad.session';
/**
 * iOS: says in Preferences that the keychain holds the session of this installation. Unlike Preferences the keychain
 * outlives the app, so without the mark what is in it is a leftover from before a reinstall, or of someone signed out.
 */
export const KEYCHAIN_MARK_KEY = 'capypad.session.keychain';

const ENTRY = { key: SESSION_KEY, prefix: 'capypad', sync: false } as const;

/**
 * The stored session as text, or `null`. iOS keeps it in the keychain of this device only, because Preferences go into
 * the backups of the phone; Android backs up nothing of the app, so Preferences do there.
 */
export async function readSession(): Promise<string | null> {
  const { value: plain } = await Preferences.get({ key: SESSION_KEY });
  if (!inKeychain()) {
    return plain;
  }
  const { value: mark } = await Preferences.get({ key: KEYCHAIN_MARK_KEY });
  const kept = mark ? await readKeychain() : null;
  if (kept !== null) {
    if (plain !== null) {
      // The app was closed between the two last steps of moving it.
      await Preferences.remove({ key: SESSION_KEY });
    }
    return kept;
  }
  if (plain !== null) {
    // From an older version. When the keychain refuses, the copy stays, so nobody is signed out, for the next start.
    if (await writeKeychain(plain)) {
      await Preferences.remove({ key: SESSION_KEY });
    }
    return plain;
  }
  if (!mark) {
    await SecureStorage.remove(ENTRY).catch(() => undefined);
  }
  return null;
}

/**
 * Stores the session. When the keychain of iOS refuses, nothing is stored and the session lasts until the app is
 * closed: it must not go where backups reach it, and an older one must not come back.
 */
export async function writeSession(value: string): Promise<void> {
  if (!inKeychain()) {
    await Preferences.set({ key: SESSION_KEY, value });
    return;
  }
  if (await writeKeychain(value)) {
    await Preferences.remove({ key: SESSION_KEY });
  } else {
    await clearSession();
  }
}

/** Forgets the session. Without the mark an entry the keychain would not give up is not read again. */
export async function clearSession(): Promise<void> {
  const plain = Preferences.remove({ key: SESSION_KEY });
  if (!inKeychain()) {
    await plain;
    return;
  }
  await Promise.all([
    plain,
    Preferences.remove({ key: KEYCHAIN_MARK_KEY }),
    SecureStorage.remove(ENTRY).catch(() => undefined),
  ]);
}

function inKeychain(): boolean {
  return Capacitor.getPlatform() === 'ios';
}

async function readKeychain(): Promise<string | null> {
  try {
    return (await SecureStorage.get(ENTRY)).value;
  } catch {
    // Such as before the first unlock after a restart: the entry stays for the next start.
    return null;
  }
}

/** Whether the keychain now holds the value, which it is asked to prove before any other copy may go. */
async function writeKeychain(value: string): Promise<boolean> {
  try {
    await SecureStorage.set({
      ...ENTRY,
      value,
      accessibility: 'afterFirstUnlockThisDeviceOnly',
    });
    if ((await SecureStorage.get(ENTRY)).value !== value) {
      return false;
    }
    await Preferences.set({ key: KEYCHAIN_MARK_KEY, value: 'true' });
    return true;
  } catch {
    return false;
  }
}
