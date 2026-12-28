import { Injectable } from '@angular/core';
import { App } from '@capacitor/app';

/**
 * The app going to the background (Capacitor `pause`) and coming back to the foreground (`resume`; in the browser a
 * page that becomes visible again), when screens stop polling and refresh what the partner may have changed meanwhile.
 */
@Injectable({ providedIn: 'root' })
export class AppResumeService {
  /** Calls the listener on every resume until the returned function is called. */
  onResume(listener: () => void): () => void {
    return this.listen('resume', listener);
  }

  /** Calls the listener whenever the app goes to the background, until the returned function is called. */
  onPause(listener: () => void): () => void {
    return this.listen('pause', listener);
  }

  private listen(event: 'resume' | 'pause', listener: () => void): () => void {
    const handle =
      event === 'resume' ? App.addListener('resume', listener) : App.addListener('pause', listener);
    return () => void handle.then((registered) => registered.remove());
  }
}
