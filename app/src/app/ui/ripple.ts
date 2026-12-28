import { booleanAttribute, Directive, ElementRef, inject, input, OnDestroy } from '@angular/core';
import { prefersReducedMotion } from './motion';

/** How long a wave spreads, as `.ripple-wave` in `styles.scss` animates it. */
export const RIPPLE_MS = 500;

/**
 * The press of an action button, like a drop falling on water: a light circle spreads from the point of the touch and
 * fades, clipped to the button's shape, while the button sinks a little (`.ripple` in `styles.scss`). With less motion
 * asked for, the button only darkens for the press. The wave never takes the click: it lets the pointer through.
 * `[appRipple]="false"` keeps a button still, such as "+" while there is nothing to add.
 */
@Directive({
  selector: '[appRipple]',
  host: {
    class: 'ripple',
    '(pointerdown)': 'spread($event)',
  },
})
export class Ripple implements OnDestroy {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly appRipple = input(true, { transform: booleanAttribute });

  private readonly waves = new Map<HTMLElement, ReturnType<typeof setTimeout>>();

  ngOnDestroy(): void {
    for (const wave of [...this.waves.keys()]) {
      this.remove(wave);
    }
  }

  protected spread(event: PointerEvent): void {
    const button = this.host.nativeElement;
    if (
      !this.appRipple() ||
      event.button > 0 ||
      (button as HTMLButtonElement).disabled ||
      prefersReducedMotion()
    ) {
      return;
    }
    const box = button.getBoundingClientRect();
    const x = event.clientX - box.left;
    const y = event.clientY - box.top;
    // Far enough to reach the farthest corner, so the whole button is covered.
    const radius = Math.hypot(Math.max(x, box.width - x), Math.max(y, box.height - y));
    const wave = document.createElement('span');
    wave.className = 'ripple-wave';
    wave.setAttribute('aria-hidden', 'true');
    Object.assign(wave.style, {
      left: `${x - radius}px`,
      top: `${y - radius}px`,
      width: `${radius * 2}px`,
      height: `${radius * 2}px`,
    });
    wave.addEventListener('animationend', () => this.remove(wave), { once: true });
    // In case no animation runs at all, such as in a hidden tab.
    this.waves.set(
      wave,
      setTimeout(() => this.remove(wave), RIPPLE_MS + 100),
    );
    button.appendChild(wave);
  }

  private remove(wave: HTMLElement): void {
    clearTimeout(this.waves.get(wave));
    this.waves.delete(wave);
    wave.remove();
  }
}
