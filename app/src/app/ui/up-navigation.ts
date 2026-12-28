import { Location } from '@angular/common';
import { Injectable, inject } from '@angular/core';
import { Router } from '@angular/router';

/**
 * The "‹" of a screen, and leaving a screen that is gone (a deleted list), without piling up history: when the screen
 * was opened from the target, it goes back in history, otherwise it replaces its own history entry with the target.
 * Either way the Android back button afterwards does what it would have done on the target.
 */
@Injectable({ providedIn: 'root' })
export class UpNavigation {
  private readonly router = inject(Router);
  private readonly location = inject(Location);

  up(url: string): void {
    const previous = this.router.lastSuccessfulNavigation()?.previousNavigation;
    const from = previous && (previous.finalUrl ?? previous.extractedUrl);
    if (from && this.router.serializeUrl(from) === url) {
      this.location.back();
      return;
    }
    void this.router.navigateByUrl(url, { replaceUrl: true });
  }
}
