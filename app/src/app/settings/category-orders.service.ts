import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { Category } from '../notes/items.service';
import { NoteType } from '../notes/notes.service';
import { OfflineStore } from '../offline/offline-store';

/** The order of the category groups on the lists of one type, shared by the pair. */
export interface CategoryOrder {
  type: NoteType;
  categories: Category[];
  /** How many items each category holds on the lists of the type, by category id. */
  counts: Record<string, number>;
}

/**
 * The order the categories at `index` and its neighbour in `step` direction swap into, as `moveCat` in the design; `null`
 * when the category is already at that edge. The given order stays as it was.
 */
export function moved<T>(order: readonly T[], index: number, step: -1 | 1): T[] | null {
  const other = index + step;
  if (index < 0 || index >= order.length || other < 0 || other >= order.length) {
    return null;
  }
  const next = [...order];
  [next[index], next[other]] = [next[other], next[index]];
  return next;
}

/** The pair's category orders behind `/api/category-orders`; a refused save rejects with the backend's error. */
@Injectable({ providedIn: 'root' })
export class CategoryOrdersService {
  private readonly http = inject(HttpClient);
  private readonly store = inject(OfflineStore);
  private readonly url = `${environment.apiUrl}/api/category-orders`;

  /** The orders of the list types that have categories, shopping first, as last loaded or saved; `null` before the first load. */
  readonly orders = this.store.orders;

  async load(): Promise<void> {
    this.store.putOrders(await firstValueFrom(this.http.get<CategoryOrder[]>(this.url)));
  }

  /** Stores the whole new order of one type, for the person and their partner. */
  async save(type: NoteType, categories: readonly Category[]): Promise<void> {
    const saved = await firstValueFrom(
      this.http.put<CategoryOrder>(this.url, {
        type,
        categories: categories.map((category) => category.id),
      }),
    );
    this.store.putOrders(
      (this.orders() ?? []).map((order) => (order.type === saved.type ? saved : order)),
    );
  }
}
