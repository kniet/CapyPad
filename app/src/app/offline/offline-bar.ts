import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { ConnectionService } from './connection.service';
import { OfflineStore } from './offline-store';

/** "14:32", with the date in front when it was another day: "24.12, 14:32". */
export function savedAtLabel(savedAt: number, now: number): string {
  const saved = new Date(savedAt);
  const two = (part: number) => String(part).padStart(2, '0');
  const time = `${saved.getHours()}:${two(saved.getMinutes())}`;
  return saved.toDateString() === new Date(now).toDateString()
    ? time
    : `${saved.getDate()}.${two(saved.getMonth() + 1)}, ${time}`;
}

/** The bar under a screen's header while the backend cannot be reached: how old the shown state is. */
@Component({
  selector: 'app-offline-bar',
  template: `
    @if (connection.offline()) {
      <div class="bar" role="status">{{ text() }}</div>
    }
  `,
  styles: `
    :host {
      display: block;
      flex: none;
    }
    .bar {
      margin: 0 16px 14px;
      padding: 8px 14px;
      border-radius: var(--r);
      background: var(--surface2);
      color: var(--text);
      font-size: 13px;
      font-weight: 600;
      text-align: center;
      font-variant-numeric: tabular-nums;
    }
  `,
})
export class OfflineBar {
  protected readonly connection = inject(ConnectionService);
  private readonly store = inject(OfflineStore);
  /** Moves every minute, so the date joins the time after midnight. */
  private readonly now = signal(Date.now());

  protected readonly text = computed(() => {
    const savedAt = this.store.savedAt();
    return savedAt === null
      ? 'Brak połączenia'
      : `Brak połączenia · stan z ${savedAtLabel(savedAt, this.now())}`;
  });

  constructor() {
    const timer = setInterval(() => this.now.set(Date.now()), 60_000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }
}
