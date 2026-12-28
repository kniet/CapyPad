import { Capacitor } from '@capacitor/core';
import { Preferences } from '@capacitor/preferences';
import { SecureStorage } from '@capgo/capacitor-secure-storage';
import {
  clearSession,
  KEYCHAIN_MARK_KEY,
  readSession,
  SESSION_KEY,
  writeSession,
} from './session-storage';

const { preferences, keychain } = vi.hoisted(() => ({
  preferences: new Map<string, string>(),
  keychain: new Map<string, string>(),
}));

vi.mock('@capacitor/preferences', () => ({
  Preferences: {
    get: ({ key }: { key: string }) => Promise.resolve({ value: preferences.get(key) ?? null }),
    set: vi.fn(({ key, value }: { key: string; value: string }) => {
      preferences.set(key, value);
      return Promise.resolve();
    }),
    remove: vi.fn(({ key }: { key: string }) => {
      preferences.delete(key);
      return Promise.resolve();
    }),
  },
}));

vi.mock('@capgo/capacitor-secure-storage', () => ({
  SecureStorage: {
    get: vi.fn(({ key }: { key: string }) => Promise.resolve({ value: keychain.get(key) ?? null })),
    set: vi.fn(({ key, value }: { key: string; value: string }) => {
      keychain.set(key, value);
      return Promise.resolve();
    }),
    remove: vi.fn(({ key }: { key: string }) => {
      keychain.delete(key);
      return Promise.resolve();
    }),
  },
}));

describe('session storage', () => {
  const locked = new Error('Keychain error (-25308)');

  beforeEach(() => {
    preferences.clear();
    keychain.clear();
    vi.clearAllMocks();
  });

  afterEach(() => vi.restoreAllMocks());

  const on = (platform: string) => vi.spyOn(Capacitor, 'getPlatform').mockReturnValue(platform);

  it('should keep the session in Preferences on Android and leave the plugin alone', async () => {
    on('android');

    await writeSession('token');
    expect(preferences.get(SESSION_KEY)).toBe('token');
    expect(await readSession()).toBe('token');
    await clearSession();

    expect(preferences.size).toBe(0);
    expect(SecureStorage.get).not.toHaveBeenCalled();
    expect(SecureStorage.set).not.toHaveBeenCalled();
    expect(SecureStorage.remove).not.toHaveBeenCalled();
  });

  describe('on iOS', () => {
    beforeEach(() => on('ios'));

    it('should keep the session in the keychain of this device only, never in Preferences', async () => {
      await writeSession('token');

      expect(SecureStorage.set).toHaveBeenCalledExactlyOnceWith(
        expect.objectContaining({
          value: 'token',
          sync: false,
          accessibility: 'afterFirstUnlockThisDeviceOnly',
        }),
      );
      expect([...preferences.values()]).not.toContain('token');
      expect(await readSession()).toBe('token');
    });

    it('should move the session of an older version, dropping the old copy last', async () => {
      preferences.set(SESSION_KEY, 'token');
      vi.mocked(Preferences.remove).mockImplementationOnce(({ key }) => {
        expect(keychain.get(SESSION_KEY)).toBe('token');
        expect(preferences.has(KEYCHAIN_MARK_KEY)).toBe(true);
        preferences.delete(key);
        return Promise.resolve();
      });

      expect(await readSession()).toBe('token');

      expect(preferences.has(SESSION_KEY)).toBe(false);
      expect(await readSession()).toBe('token');
    });

    it('should keep the old copy when the keychain refuses it, and move it at a later start', async () => {
      preferences.set(SESSION_KEY, 'token');
      vi.mocked(SecureStorage.set).mockRejectedValueOnce(locked);

      expect(await readSession()).toBe('token');
      expect(preferences.get(SESSION_KEY)).toBe('token');

      expect(await readSession()).toBe('token');
      expect(preferences.has(SESSION_KEY)).toBe(false);
    });

    it('should keep the old copy when the keychain does not give back what it took', async () => {
      preferences.set(SESSION_KEY, 'token');
      vi.mocked(SecureStorage.set).mockResolvedValueOnce();

      expect(await readSession()).toBe('token');

      expect(preferences.get(SESSION_KEY)).toBe('token');
      expect(preferences.has(KEYCHAIN_MARK_KEY)).toBe(false);
    });

    it('should finish a move that was cut off before the old copy went', async () => {
      await writeSession('newer');
      preferences.set(SESSION_KEY, 'older');

      expect(await readSession()).toBe('newer');

      expect(preferences.has(SESSION_KEY)).toBe(false);
    });

    it('should not sign in with what the keychain kept over a reinstall, and remove it', async () => {
      await writeSession('token');
      preferences.clear();

      expect(await readSession()).toBeNull();

      expect(keychain.size).toBe(0);
    });

    it('should stay signed out when the keychain does not give up the entry', async () => {
      await writeSession('token');
      vi.mocked(SecureStorage.remove).mockRejectedValue(locked);

      await clearSession();

      expect(keychain.size).toBe(1);
      expect(await readSession()).toBeNull();
      vi.mocked(SecureStorage.remove).mockReset();
    });

    it('should keep an entry that cannot be read now for the next start', async () => {
      await writeSession('token');
      vi.mocked(SecureStorage.get).mockRejectedValueOnce(locked);

      expect(await readSession()).toBeNull();

      expect(await readSession()).toBe('token');
    });

    it('should store nothing at all when the keychain refuses a new session', async () => {
      await writeSession('of someone else');
      vi.mocked(SecureStorage.set).mockRejectedValueOnce(locked);

      await writeSession('token');

      expect(preferences.size).toBe(0);
      expect(await readSession()).toBeNull();
    });
  });
});
