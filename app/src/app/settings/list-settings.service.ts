import { Injectable, signal } from '@angular/core';
import { Preferences } from '@capacitor/preferences';

const DONE_BOTTOM_KEY = 'capypad.doneBottom';
const MERGE_KEY = 'capypad.merge';
const AUTO_CATEGORIES_KEY = 'capypad.autoCategories';

/** A switch stored as "true"/"false"; anything else, such as nothing stored yet, means on. */
function switchOf(value: string | null): boolean {
  return value !== 'false';
}

/**
 * How the lists behave for the person on this phone, kept in Preferences, each on by default: whether ticked items
 * move to their own group at the bottom ("Odhaczone na dół"), whether a repeated item merges into the one on the list
 * ("Scalaj duplikaty") and whether new items get their category on their own ("Automatyczne kategorie"), switched in
 * the settings.
 */
@Injectable({ providedIn: 'root' })
export class ListSettingsService {
  private readonly bottom = signal(true);
  private readonly merging = signal(true);
  private readonly categorizing = signal(true);
  private readonly read = signal(false);
  private loading: Promise<void> | null = null;

  readonly doneBottom = this.bottom.asReadonly();
  readonly merge = this.merging.asReadonly();
  readonly autoCategories = this.categorizing.asReadonly();
  /** Whether the stored settings are read, so a list can be drawn in its final order. */
  readonly loaded = this.read.asReadonly();

  /** Reads the stored settings once; later calls wait for the same read. */
  load(): Promise<void> {
    this.loading ??= Promise.all([
      Preferences.get({ key: DONE_BOTTOM_KEY }),
      Preferences.get({ key: MERGE_KEY }),
      Preferences.get({ key: AUTO_CATEGORIES_KEY }),
    ]).then(([bottom, merge, categories]) => {
      this.bottom.set(switchOf(bottom.value));
      this.merging.set(switchOf(merge.value));
      this.categorizing.set(switchOf(categories.value));
      this.read.set(true);
    });
    return this.loading;
  }

  async setDoneBottom(on: boolean): Promise<void> {
    this.bottom.set(on);
    await Preferences.set({ key: DONE_BOTTOM_KEY, value: String(on) });
  }

  async setMerge(on: boolean): Promise<void> {
    this.merging.set(on);
    await Preferences.set({ key: MERGE_KEY, value: String(on) });
  }

  async setAutoCategories(on: boolean): Promise<void> {
    this.categorizing.set(on);
    await Preferences.set({ key: AUTO_CATEGORIES_KEY, value: String(on) });
  }
}
