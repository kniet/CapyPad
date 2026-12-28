import {
  Component,
  computed,
  ElementRef,
  inject,
  input,
  OnDestroy,
  output,
  signal,
} from '@angular/core';
import { onBackEdge } from '../ui/swipe-back.service';
import { Avatar } from '../ui/avatar';
import { Item } from './items.service';

/** How far a finger moves before the row decides between a swipe and a scroll. */
const SLOP_PX = 8;
/** The share of the row's width a swipe must reach to delete; never more than {@link MAX_THRESHOLD_PX}. */
const THRESHOLD_SHARE = 0.35;
const MAX_THRESHOLD_PX = 120;
/** How long the row takes to slide out before it is deleted. */
export const SLIDE_OUT_MS = 180;

type Gesture = 'idle' | 'pending' | 'swiping' | 'scrolling';

/**
 * An item of the list screen (`it` in the design): the checkbox, round on iOS and rounded square on Android, the
 * content, struck through once ticked, and the avatar of the partner when they wrote it. A flashed row is tinted for a
 * moment, to show what was just added or changed.
 *
 * Tapping the content opens the item sheet (`opened`). A swipe to the left deletes the item: past a share of the
 * row's width it slides out and `removed` fires, short of it the row springs back. A vertical move is left to the
 * scroll, and a touch that starts on the checkbox, or at the side of the screen, where it steps back, never swipes. A row the backend has not answered for yet does
 * nothing, and a `locked` one, as without network, can only be ticked. An arrow marks a tick that waits to be sent.
 */
@Component({
  selector: 'app-item-row',
  imports: [Avatar],
  host: {
    '[class.flash]': 'flash()',
    '[class.swiping]': "gesture() === 'swiping' || leaving()",
    '(pointerdown)': 'down($event)',
    '(pointermove)': 'move($event)',
    '(pointerup)': 'up()',
    '(pointercancel)': 'reset()',
  },
  template: `
    <span class="under" aria-hidden="true">Usuń</span>
    <div
      class="slide"
      [class.free]="gesture() !== 'swiping'"
      [style.transform]="'translateX(' + offset() + 'px)'"
    >
      <button
        type="button"
        class="check"
        role="checkbox"
        [attr.aria-checked]="item().done"
        [disabled]="waiting()"
        [attr.aria-label]="item().content"
        (click)="ticked.emit(!item().done)"
      >
        <span class="box" [class.done]="item().done">{{ item().done ? '✓' : '' }}</span>
      </button>
      <button
        type="button"
        class="content"
        [class.done]="item().done"
        [disabled]="locked()"
        (click)="open()"
      >
        {{ item().content }}
      </button>
      @if (unsent()) {
        <svg class="unsent" viewBox="0 0 24 24" role="img" aria-label="Czeka na wysłanie">
          <path d="M12 19V6M6 11l6-6 6 6" />
        </svg>
      }
      @if (partnerAuthor(); as author) {
        <app-avatar [kind]="author.avatar" [size]="20" />
      }
    </div>
  `,
  styles: `
    :host {
      position: relative;
      display: block;
      touch-action: pan-y;
    }
    :host(:not(:first-child)) {
      border-top: 1px solid var(--line);
    }
    :host(.swiping) {
      background: var(--danger);
    }
    .under {
      position: absolute;
      inset: 0 0 0 auto;
      display: none;
      align-items: center;
      padding-right: 18px;
      color: #fff;
      font-size: 15px;
      font-weight: 700;
    }
    :host(.swiping) .under {
      display: flex;
    }
    .slide {
      position: relative;
      display: flex;
      align-items: center;
      gap: 12px;
      padding: 0 14px 0 12px;
      min-height: 48px;
      background-color: var(--surface);
      transition: background-color 0.6s ease-out;
    }
    .slide.free {
      transition:
        background-color 0.6s ease-out,
        transform 0.18s ease-out;
    }
    :host(.flash) .slide {
      background-color: color-mix(in oklch, var(--accent) 22%, var(--surface));
    }
    .slide:has(.content:active) {
      background-color: color-mix(in srgb, #fff 5%, var(--surface));
    }
    .check {
      flex: none;
      width: 44px;
      height: 44px;
      margin: 0 -10px 0 -8px;
      padding: 0;
      display: grid;
      place-items: center;
      border: none;
      background: none;
      cursor: pointer;
    }
    .box {
      width: 24px;
      height: 24px;
      display: grid;
      place-items: center;
      border: 2px solid var(--sub2);
      border-radius: var(--cb-r);
      color: var(--accent-ink);
      font-size: 14px;
      font-weight: 900;
      transition-property: background-color, border-color;
      transition-duration: 0.15s;
      transition-timing-function: ease-out;
    }
    .box.done {
      border-color: var(--accent);
      background: var(--accent);
    }
    .content {
      flex: 1;
      min-width: 0;
      padding: 13px 0;
      border: none;
      background: none;
      text-align: left;
      cursor: pointer;
      font-size: 16px;
      overflow-wrap: anywhere;
    }
    .content.done {
      color: var(--sub);
      text-decoration: line-through;
    }
    .unsent {
      flex: none;
      width: 16px;
      height: 16px;
      fill: none;
      stroke: var(--sub);
      stroke-width: 2.5;
      stroke-linecap: round;
      stroke-linejoin: round;
    }
  `,
})
export class ItemRow implements OnDestroy {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly item = input.required<Item>();
  readonly flash = input(false);
  /** Only the checkbox works. */
  readonly locked = input(false);
  /** The state of the checkbox waits to be sent. */
  readonly unsent = input(false);
  /** The state the person asked for. */
  readonly ticked = output<boolean>();
  /** The person swiped the row away. */
  readonly removed = output<void>();
  /** The person tapped the content, to open the item sheet. */
  readonly opened = output<void>();

  protected readonly gesture = signal<Gesture>('idle');
  protected readonly offset = signal(0);
  protected readonly leaving = signal(false);

  /** A row shown before the backend answered (a negative id): nothing to tick, swipe or open yet. */
  protected readonly waiting = computed(() => this.item().id < 0);

  protected readonly partnerAuthor = computed(() => {
    const author = this.item().author;
    return author && !author.viewer ? author : null;
  });

  private startX = 0;
  private startY = 0;
  private pointerId = -1;
  private leaveTimer: ReturnType<typeof setTimeout> | undefined;
  /** A swipe just ended: the click it may leave behind does not open the item. */
  private swiped = false;

  ngOnDestroy(): void {
    clearTimeout(this.leaveTimer);
  }

  protected down(event: PointerEvent): void {
    this.swiped = false;
    const onCheckbox = (event.target as Element | null)?.closest('.check');
    if (
      this.waiting() ||
      this.locked() ||
      this.leaving() ||
      onCheckbox ||
      event.button > 0 ||
      onBackEdge(event.clientX)
    ) {
      return;
    }
    this.startX = event.clientX;
    this.startY = event.clientY;
    this.pointerId = event.pointerId;
    this.gesture.set('pending');
  }

  protected move(event: PointerEvent): void {
    if (event.pointerId !== this.pointerId) {
      return;
    }
    const dx = event.clientX - this.startX;
    const dy = event.clientY - this.startY;
    if (this.gesture() === 'pending') {
      if (Math.abs(dy) > SLOP_PX && Math.abs(dy) >= Math.abs(dx)) {
        this.gesture.set('scrolling');
      } else if (-dx > SLOP_PX && -dx > Math.abs(dy)) {
        this.gesture.set('swiping');
        this.host.nativeElement.setPointerCapture?.(event.pointerId);
      }
    }
    if (this.gesture() === 'swiping') {
      this.offset.set(Math.min(0, dx));
    }
  }

  protected up(): void {
    this.swiped = this.gesture() === 'swiping';
    if (this.swiped && !this.locked() && -this.offset() >= this.threshold()) {
      this.gesture.set('idle');
      this.leaving.set(true);
      this.offset.set(-this.width() || this.offset() * 2);
      this.leaveTimer = setTimeout(() => this.removed.emit(), SLIDE_OUT_MS);
      return;
    }
    this.reset();
  }

  protected open(): void {
    if (this.waiting()) {
      return;
    }
    if (this.swiped) {
      this.swiped = false;
      return;
    }
    this.opened.emit();
  }

  protected reset(): void {
    this.gesture.set('idle');
    this.offset.set(0);
    this.pointerId = -1;
  }

  private width(): number {
    return this.host.nativeElement.getBoundingClientRect().width;
  }

  private threshold(): number {
    const width = this.width();
    return width > 0 ? Math.min(MAX_THRESHOLD_PX, width * THRESHOLD_SHARE) : MAX_THRESHOLD_PX * 0.8;
  }
}
