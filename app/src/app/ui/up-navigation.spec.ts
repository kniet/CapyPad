import { Location } from '@angular/common';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Navigation, Router, UrlTree } from '@angular/router';
import { UpNavigation } from './up-navigation';

describe('UpNavigation', () => {
  const navigateByUrl = vi.fn(() => Promise.resolve(true));
  const back = vi.fn();
  const last = signal<Navigation | null>(null);

  const opened = (from: string | null) =>
    last.set({
      previousNavigation: from === null ? null : { finalUrl: from as unknown as UrlTree },
    } as Navigation);

  beforeEach(() => {
    vi.clearAllMocks();
    TestBed.configureTestingModule({
      providers: [
        {
          provide: Router,
          useValue: {
            navigateByUrl,
            lastSuccessfulNavigation: last,
            serializeUrl: (url: unknown) => String(url),
          },
        },
        { provide: Location, useValue: { back } },
      ],
    });
  });

  it('should go back in history when the screen was opened from the target', () => {
    opened('/');

    TestBed.inject(UpNavigation).up('/');

    expect(back).toHaveBeenCalledOnce();
    expect(navigateByUrl).not.toHaveBeenCalled();
  });

  it('should replace the history entry when the screen was opened from elsewhere', () => {
    opened('/login');

    TestBed.inject(UpNavigation).up('/');

    expect(navigateByUrl).toHaveBeenCalledExactlyOnceWith('/', { replaceUrl: true });
    expect(back).not.toHaveBeenCalled();
  });

  it('should replace the history entry when the screen was the first one opened', () => {
    opened(null);

    TestBed.inject(UpNavigation).up('/settings');

    expect(navigateByUrl).toHaveBeenCalledExactlyOnceWith('/settings', { replaceUrl: true });
  });
});
