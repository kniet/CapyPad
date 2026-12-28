import { Capacitor } from '@capacitor/core';
import { Directory, Filesystem } from '@capacitor/filesystem';
import { fileOf, readData, removeData, writeData } from './data-storage';

const { preferences, files } = vi.hoisted(() => ({
  preferences: new Map<string, string>(),
  files: new Map<string, string>(),
}));

vi.mock('@capacitor/preferences', () => ({
  Preferences: {
    get: ({ key }: { key: string }) => Promise.resolve({ value: preferences.get(key) ?? null }),
    set: ({ key, value }: { key: string; value: string }) => {
      preferences.set(key, value);
      return Promise.resolve();
    },
    remove: ({ key }: { key: string }) => {
      preferences.delete(key);
      return Promise.resolve();
    },
  },
}));

vi.mock('@capacitor/filesystem', () => {
  const missing = () => Promise.reject(new Error('File does not exist'));
  return {
    Directory: { LibraryNoCloud: 'LIBRARY_NO_CLOUD' },
    Encoding: { UTF8: 'utf8' },
    Filesystem: {
      readFile: vi.fn(({ path }: { path: string }) =>
        files.has(path) ? Promise.resolve({ data: files.get(path)! }) : missing(),
      ),
      writeFile: vi.fn(({ path, data }: { path: string; data: string }) => {
        files.set(path, data);
        return Promise.resolve({ uri: path });
      }),
      rename: vi.fn(({ from, to }: { from: string; to: string }) => {
        files.set(to, files.get(from)!);
        files.delete(from);
        return Promise.resolve();
      }),
      deleteFile: vi.fn(({ path }: { path: string }) =>
        files.delete(path) ? Promise.resolve() : missing(),
      ),
    },
  };
});

describe('data storage', () => {
  const KEY = 'capypad.offline.unsent';

  beforeEach(() => {
    preferences.clear();
    files.clear();
    vi.clearAllMocks();
  });

  afterEach(() => vi.restoreAllMocks());

  const on = (platform: string) => vi.spyOn(Capacitor, 'getPlatform').mockReturnValue(platform);

  it('should use Preferences on Android and no files', async () => {
    on('android');

    await writeData(KEY, 'ticks');
    expect(preferences.get(KEY)).toBe('ticks');
    expect(await readData(KEY)).toBe('ticks');
    await removeData(KEY);

    expect(preferences.size).toBe(0);
    expect(Filesystem.readFile).not.toHaveBeenCalled();
    expect(Filesystem.writeFile).not.toHaveBeenCalled();
    expect(Filesystem.deleteFile).not.toHaveBeenCalled();
  });

  describe('on iOS', () => {
    beforeEach(() => on('ios'));

    it('should keep the data only in the folder left out of backups', async () => {
      await writeData(KEY, 'ticks');

      expect(await readData(KEY)).toBe('ticks');
      expect(preferences.size).toBe(0);
      expect([...files.keys()]).toEqual([fileOf(KEY)]);
      const directory = Directory.LibraryNoCloud;
      expect(Filesystem.writeFile).toHaveBeenCalledWith(expect.objectContaining({ directory }));
      expect(Filesystem.rename).toHaveBeenCalledWith(
        expect.objectContaining({ directory, toDirectory: directory }),
      );
    });

    it('should move what an older version kept in Preferences', async () => {
      preferences.set(KEY, 'ticks');

      expect(await readData(KEY)).toBe('ticks');

      expect(preferences.size).toBe(0);
      expect(files.get(fileOf(KEY))).toBe('ticks');
    });

    it('should keep the old copy until a file holds it', async () => {
      preferences.set(KEY, 'ticks');
      vi.mocked(Filesystem.writeFile).mockRejectedValueOnce(new Error('No space left'));

      expect(await readData(KEY)).toBe('ticks');
      expect(preferences.get(KEY)).toBe('ticks');

      expect(await readData(KEY)).toBe('ticks');
      expect(preferences.size).toBe(0);
    });

    it('should prefer the file to an old copy left behind', async () => {
      await writeData(KEY, 'newer');
      preferences.set(KEY, 'older');

      expect(await readData(KEY)).toBe('newer');

      expect(preferences.size).toBe(0);
    });

    it('should lose nothing when the app is closed between the two steps of a write', async () => {
      await writeData(KEY, 'before');
      vi.mocked(Filesystem.rename).mockImplementationOnce(({ to }) => {
        files.delete(to);
        return Promise.reject(new Error('closed'));
      });
      await expect(writeData(KEY, 'after')).rejects.toThrow('closed');

      expect(await readData(KEY)).toBe('after');
    });

    it('should remove every copy', async () => {
      await writeData(KEY, 'ticks');
      files.set(`capypad/${KEY}.new.json`, 'half');
      preferences.set(KEY, 'older');

      await removeData(KEY);

      expect(files.size).toBe(0);
      expect(preferences.size).toBe(0);
      expect(await readData(KEY)).toBeNull();
    });
  });
});
