import { Injectable, signal } from '@angular/core';

/** A button on the toast, such as "Cofnij" after a delete. */
export interface ToastAction {
  label: string;
  run: () => void;
}

export interface Toast {
  message: string;
  action: ToastAction | null;
}

/** How long a toast stays, as in the design. */
const DEFAULT_DURATION_MS = 2600;

/** The one toast of the app: a newer one replaces the shown one and starts its own timer. */
@Injectable({ providedIn: 'root' })
export class ToastService {
  private readonly shown = signal<Toast | null>(null);
  private timer: ReturnType<typeof setTimeout> | undefined;

  readonly current = this.shown.asReadonly();

  show(message: string, options: { action?: ToastAction; durationMs?: number } = {}): void {
    clearTimeout(this.timer);
    this.shown.set({ message, action: options.action ?? null });
    this.timer = setTimeout(() => this.shown.set(null), options.durationMs ?? DEFAULT_DURATION_MS);
  }

  dismiss(): void {
    clearTimeout(this.timer);
    this.shown.set(null);
  }
}
