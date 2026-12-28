import { TestBed } from '@angular/core/testing';
import { Preferences } from '@capacitor/preferences';
import { ListSettingsService } from './list-settings.service';

vi.mock('@capacitor/preferences', () => ({
  Preferences: {
    get: vi.fn(() => Promise.resolve({ value: null })),
    set: vi.fn(() => Promise.resolve()),
  },
}));

describe('ListSettingsService', () => {
  beforeEach(() => vi.clearAllMocks());

  it('should switch everything on by default', async () => {
    const settings = TestBed.inject(ListSettingsService);

    await settings.load();

    expect(settings.doneBottom()).toBe(true);
    expect(settings.merge()).toBe(true);
    expect(settings.autoCategories()).toBe(true);
    expect(Preferences.get).toHaveBeenCalledWith({ key: 'capypad.doneBottom' });
    expect(Preferences.get).toHaveBeenCalledWith({ key: 'capypad.merge' });
    expect(Preferences.get).toHaveBeenCalledWith({ key: 'capypad.autoCategories' });
  });

  it('should keep the stored choices and read them once', async () => {
    vi.mocked(Preferences.get)
      .mockResolvedValueOnce({ value: 'true' })
      .mockResolvedValueOnce({ value: 'false' })
      .mockResolvedValueOnce({ value: 'false' });
    const settings = TestBed.inject(ListSettingsService);

    await settings.load();
    await settings.load();

    expect(settings.doneBottom()).toBe(true);
    expect(settings.merge()).toBe(false);
    expect(settings.autoCategories()).toBe(false);
    expect(Preferences.get).toHaveBeenCalledTimes(3);
  });

  it('should store new choices', async () => {
    const settings = TestBed.inject(ListSettingsService);

    await settings.setDoneBottom(false);
    await settings.setMerge(false);
    await settings.setAutoCategories(false);

    expect(settings.doneBottom()).toBe(false);
    expect(settings.merge()).toBe(false);
    expect(settings.autoCategories()).toBe(false);
    expect(Preferences.set).toHaveBeenCalledWith({ key: 'capypad.doneBottom', value: 'false' });
    expect(Preferences.set).toHaveBeenCalledWith({ key: 'capypad.merge', value: 'false' });
    expect(Preferences.set).toHaveBeenCalledWith({ key: 'capypad.autoCategories', value: 'false' });
  });
});
