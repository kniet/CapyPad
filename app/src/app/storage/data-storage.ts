import { Capacitor } from '@capacitor/core';
import { Directory, Encoding, Filesystem } from '@capacitor/filesystem';
import { Preferences } from '@capacitor/preferences';

/*
 * What the app keeps of a person's lists, as text by key. iOS puts Preferences into the backups of the phone, so there
 * it goes into files under Library/NoCloud, a folder the plugin excludes from them. Android backs up nothing of the
 * app, so there, and in the browser, it stays in Preferences.
 *
 * The plugin marks the folder when a call finds it there, so the rename that ends every write also marks the folder
 * the very first write has just made.
 */

const directory = Directory.LibraryNoCloud;
const encoding = Encoding.UTF8;

/** The extension matters: the plugin takes a missing path without one for a folder. */
export const fileOf = (key: string) => `capypad/${key}.json`;
const draftOf = (key: string) => `capypad/${key}.new.json`;

export async function readData(key: string): Promise<string | null> {
  if (!inFiles()) {
    return (await Preferences.get({ key })).value;
  }
  const file = await readFile(fileOf(key));
  const { value: old } = await Preferences.get({ key });
  if (file !== null) {
    if (old !== null) {
      await Preferences.remove({ key });
    }
    return file;
  }
  if (old === null) {
    // A write replaces the file in two steps, and the app may have been closed between them.
    return readFile(draftOf(key));
  }
  // From an older version; the old copy goes only once the file is there.
  try {
    await writeFile(key, old);
    await Preferences.remove({ key });
  } catch {
    // A full phone: the next start tries again.
  }
  return old;
}

export async function writeData(key: string, value: string): Promise<void> {
  await (inFiles() ? writeFile(key, value) : Preferences.set({ key, value }));
}

export async function removeData(key: string): Promise<void> {
  if (inFiles()) {
    // Rejects for a file that is not there, which is what is asked for.
    await Promise.allSettled(
      [fileOf(key), draftOf(key)].map((path) => Filesystem.deleteFile({ path, directory })),
    );
  }
  await Preferences.remove({ key });
}

function inFiles(): boolean {
  return Capacitor.getPlatform() === 'ios';
}

async function readFile(path: string): Promise<string | null> {
  try {
    const { data } = await Filesystem.readFile({ path, directory, encoding });
    return typeof data === 'string' ? data : null;
  } catch {
    return null;
  }
}

/** Writes beside the file and then puts it in its place, so closing the app never leaves half a file. */
async function writeFile(key: string, data: string): Promise<void> {
  const draft = draftOf(key);
  await Filesystem.writeFile({ path: draft, directory, encoding, data, recursive: true });
  await Filesystem.rename({ from: draft, to: fileOf(key), directory, toDirectory: directory });
}
