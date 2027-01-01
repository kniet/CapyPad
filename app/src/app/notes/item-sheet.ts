import { Component, computed, input, OnInit, output, signal } from '@angular/core';
import { Ripple } from '../ui/ripple';
import { Sheet } from '../ui/sheet';
import { Category, Item } from './items.service';
import { categoryColor, hasCategories } from './note-groups';

/** What the person asked for in the item sheet: the content in the field and the category. */
export interface ItemEdit {
  content: string;
  category: string;
}

/**
 * The item sheet of the design (`sheetPick`): the item's content as the title, the categories of the list in the
 * pair's order with a tick at the current one, and, where the design deletes the item (a swipe does that here), a field
 * to change the content. Picking another category sends it with the content in the field; picking the current one
 * only closes the sheet, unless the content was changed. The parent sends the change and closes the sheet once it went
 * through, so a refused content stays in the field to be fixed. On a list without categories only the field is there.
 */
@Component({
  selector: 'app-item-sheet',
  imports: [Ripple, Sheet],
  template: `
    <app-sheet [label]="item().content" (closed)="closed.emit()">
      <div class="sheet-head">
        <h2 class="sheet-title">{{ item().content }}</h2>
        @if (categorized()) {
          <p class="sheet-sub">Przenieś do innej kategorii. Zapamiętam to na przyszłość.</p>
        }
      </div>
      @if (categorized()) {
        <div class="sheet-panel">
          @for (category of categories(); track category.id) {
            <button
              type="button"
              class="pick"
              [attr.aria-pressed]="category.id === item().category"
              [disabled]="busy()"
              (click)="pick(category.id)"
            >
              <span class="dot" [style.background]="colorOf(category)"></span>
              <span class="name">{{ category.name }}</span>
              <span class="mark" aria-hidden="true">{{
                category.id === item().category ? '✓' : ''
              }}</span>
            </button>
          }
        </div>
      }
      <form class="edit" (submit)="save($event)">
        <input
          class="sheet-field"
          name="content"
          aria-label="Treść pozycji"
          autocomplete="off"
          [value]="content()"
          (input)="content.set($any($event.target).value)"
        />
        <button
          type="submit"
          class="sheet-button accent save"
          appRipple
          [disabled]="busy() || !changed()"
        >
          Zapisz
        </button>
      </form>
    </app-sheet>
  `,
  styles: `
    .pick {
      display: flex;
      align-items: center;
      gap: 12px;
      height: 46px;
      padding: 0 14px;
      border: none;
      background: none;
      text-align: left;
      cursor: pointer;
      transition: background-color 0.15s ease-out;
    }
    .pick:active:not(:disabled) {
      background-color: var(--pressed);
    }
    .pick + .pick {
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
    [aria-pressed='true'] .name {
      font-weight: 700;
    }
    .mark {
      color: var(--accent);
      font-weight: 800;
    }
    .edit {
      display: flex;
      gap: 10px;
    }
    .edit input {
      flex: 1;
    }
  `,
})
export class ItemSheet implements OnInit {
  readonly item = input.required<Item>();
  /** The categories of the list's type, in the pair's order. */
  readonly categories = input.required<Category[]>();
  /** A change is on its way; nothing more is sent until it is back. */
  readonly busy = input(false);
  readonly closed = output<void>();
  readonly edited = output<ItemEdit>();

  /** A list without categories has nowhere to move the item. */
  protected readonly categorized = computed(() => hasCategories({ categories: this.categories() }));
  protected readonly content = signal('');
  protected readonly changed = computed(() => this.content().trim() !== this.item().content);

  ngOnInit(): void {
    this.content.set(this.item().content);
  }

  protected colorOf(category: Category): string {
    return categoryColor(category);
  }

  protected pick(category: string): void {
    if (category === this.item().category && !this.changed()) {
      this.closed.emit();
      return;
    }
    this.edited.emit({ content: this.content(), category });
  }

  protected save(event: Event): void {
    event.preventDefault();
    if (this.busy() || !this.changed()) {
      return;
    }
    this.edited.emit({ content: this.content(), category: this.item().category });
  }
}
