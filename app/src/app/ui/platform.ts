import { Capacitor } from '@capacitor/core';

/** The look the app takes: the design draws an iOS and an Android variant of every screen. */
export type Platform = 'ios' | 'android';

const PLATFORMS: readonly Platform[] = ['ios', 'android'];

/**
 * The platform to draw. `?platform=` in the address wins, so `ng serve` can show both variants in the browser; otherwise
 * the native platform, with Android for the browser and anything unknown.
 */
export function detectPlatform(search: string, nativePlatform: string): Platform {
  const requested = new URLSearchParams(search).get('platform');
  if (isPlatform(requested)) {
    return requested;
  }
  return isPlatform(nativePlatform) ? nativePlatform : 'android';
}

/** Marks `<html>` with the platform, which the platform tokens in `styles.scss` key on. */
export function applyPlatform(): Platform {
  const platform = detectPlatform(window.location.search, Capacitor.getPlatform());
  document.documentElement.dataset['platform'] = platform;
  return platform;
}

function isPlatform(value: string | null): value is Platform {
  return PLATFORMS.includes(value as Platform);
}

/** The platform `applyPlatform()` marked `<html>` with; Android until then, like `detectPlatform`. */
export function currentPlatform(): Platform {
  const marked = document.documentElement.dataset['platform'] ?? null;
  return isPlatform(marked) ? marked : 'android';
}
