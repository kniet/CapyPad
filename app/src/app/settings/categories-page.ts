import {
  Component,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { UpNavigation } from '../ui/up-navigation';
import { categoryColor } from '../notes/note-groups';
import { NoteType } from '../notes/notes.service';
import { ConnectionService, isOffline } from '../offline/connection.service';
import { OfflineBar } from '../offline/offline-bar';
import { problemMessage } from '../ui/problem';
import { Segment, SegmentOption } from '../ui/segment';
import { SubHeader } from '../ui/sub-header';
import { ToastService } from '../ui/toast.service';
import { CategoryOrder, CategoryOrdersService, moved } from './category-orders.service';

/** The types that have categories. */
const TYPES: readonly SegmentOption<NoteType>[] = [
  { value: 'SHOPPING', label: 'Zakupy' },
  { value: 'PACKING', label: 'Pakowanie' },
  { value: 'ENTERTAINMENT', label: 'Rozrywka' },
];

const FAILED = 'Coś poszło nie tak. Spróbuj ponownie.';

/**
 * The categories screen of the design (`isCats`): a type segment and the pair's order of that type, each category
 * with its dot, how many items it holds and arrows to move it. The categories are fixed, so there is no adding and
 * no removing. A move shows at once and saves the whole order; a refused save puts the order back. Without network the
 * stored order shows and stays as it is.
 */
@Component({
  selector: 'app-categories-page',
  imports: [OfflineBar, Segment, SubHeader],
  host: { class: 'screen' },
  template: `
    <app-sub-header title="Kategorie" backLabel="Ustawienia" (back)="goBack()" />
    <app-offline-bar />
    <main class="content scroll-area">
      <app-segment [options]="types" [(value)]="type" />
      <p class="help">Kolejność tutaj to kolejność grup na liście.</p>
      @if (current(); as order) {
        <div class="card">
          @for (
            category of order.categories;
            track category.id;
            let first = $first, last = $last, i = $index
          ) {
            <div class="cat">
              <span class="dot" [style.background]="dot(category)"></span>
              <span class="name">{{ category.name }}</span>
              <span class="count">{{ order.counts[category.id] ?? 0 }}</span>
              <button
                type="button"
                class="arrow hit"
                [attr.aria-label]="'Przesuń „' + category.name + '” wyżej'"
                [disabled]="first || saving() || offline()"
                [class.edge]="first || offline()"
                (click)="move(i, -1)"
              >
                ↑
              </button>
              <button
                type="button"
                class="arrow hit"
                [attr.aria-label]="'Przesuń „' + category.name + '” niżej'"
                [disabled]="last || saving() || offline()"
                [class.edge]="last || offline()"
                (click)="move(i, 1)"
              >
                ↓
              </button>
            </div>
          }
        </div>
      }
    </main>
  `,
  styles: `
    .content {
      display: flex;
      flex-direction: column;
      gap: 14px;
      padding: 0 16px calc(env(safe-area-inset-bottom) + 30px);
    }
    .help {
      margin: 0;
      padding: 0 4px;
      font-size: 13px;
      line-height: 1.45;
      color: var(--sub);
      text-wrap: pretty;
    }
    .cat {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 6px 8px 6px 14px;
    }
    .cat + .cat {
      border-top: 1px solid var(--line);
    }
    .dot {
      flex: none;
      width: 10px;
      height: 10px;
      border-radius: 50%;
    }
    .name {
      flex: 1;
      font-size: 16px;
    }
    .count {
      min-width: 18px;
      text-align: right;
      font-size: 13px;
      color: var(--sub2);
      font-variant-numeric: tabular-nums;
    }
    .arrow {
      width: 34px;
      height: 34px;
      border: none;
      border-radius: 8px;
      background: none;
      color: var(--sub);
      font-size: 16px;
      cursor: pointer;
    }
    .arrow:disabled {
      cursor: default;
    }
    .edge {
      opacity: var(--disabled-opacity);
    }
  `,
})
export class CategoriesPage {
  private readonly orders = inject(CategoryOrdersService);
  private readonly upNavigation = inject(UpNavigation);
  private readonly toasts = inject(ToastService);

  protected readonly types = TYPES;
  protected readonly type = signal<NoteType>('SHOPPING');
  protected readonly saving = signal(false);
  protected readonly offline = inject(ConnectionService).offline;
  /** The stored orders, with a move on its way. */
  private readonly loaded = linkedSignal(() => this.orders.orders() ?? []);

  protected readonly current = computed(() =>
    this.loaded().find((order) => order.type === this.type()),
  );

  constructor() {
    // On entering, and again when the network is back.
    effect(() => {
      if (!this.offline()) {
        untracked(() => void this.load());
      }
    });
  }

  private async load(): Promise<void> {
    try {
      await this.orders.load();
    } catch (error) {
      if (isOffline(error)) {
        return; // The bar says so.
      }
      this.toasts.show(problemMessage(error, FAILED));
    }
  }

  protected dot(category: { hue: number | null }): string {
    return categoryColor(category);
  }

  protected goBack(): void {
    this.upNavigation.up('/settings');
  }

  /** Moves a category one place at once and saves; the arrows rest until the backend answers. */
  protected async move(index: number, step: -1 | 1): Promise<void> {
    const before = this.current();
    const categories = before && moved(before.categories, index, step);
    if (!before || !categories || this.saving()) {
      return;
    }
    this.put({ ...before, categories });
    this.saving.set(true);
    try {
      await this.orders.save(before.type, categories);
    } catch (error) {
      this.put(before);
      this.toasts.show(problemMessage(error, 'Nie udało się zapisać kolejności.'));
    } finally {
      this.saving.set(false);
    }
  }

  private put(order: CategoryOrder): void {
    this.loaded.update((orders) =>
      orders.map((existing) => (existing.type === order.type ? order : existing)),
    );
  }
}
