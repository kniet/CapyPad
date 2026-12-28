import { Component, computed, input } from '@angular/core';

/** The two animals of the design: the capybara and the fox. */
export type AvatarKind = 'capy' | 'fox';

const ANIMALS: Record<AvatarKind, { label: string; hue: number }> = {
  capy: { label: 'Kapibara', hue: 150 },
  fox: { label: 'Lis', hue: 85 },
};

/** A round animal avatar on its own pastel hue, as the design draws people. */
@Component({
  selector: 'app-avatar',
  template: '',
  host: {
    role: 'img',
    '[attr.aria-label]': 'label()',
    '[style.width.px]': 'size()',
    '[style.height.px]': 'size()',
    '[style.background]': 'background()',
    '[style.border]': 'ring() ? "2px solid " + ring() : null',
  },
  styles: `
    :host {
      display: block;
      flex: none;
      border-radius: 50%;
    }
  `,
})
export class Avatar {
  readonly kind = input.required<AvatarKind>();
  /** Diameter in pixels. */
  readonly size = input(24);
  /** Colour of a 2px ring that separates overlapping avatars, or none. */
  readonly ring = input<string | null>(null);

  protected readonly label = computed(() => ANIMALS[this.kind()].label);
  protected readonly background = computed(
    () =>
      `url(/avatars/${this.kind()}.svg) center / 100% no-repeat, oklch(0.86 0.06 ${ANIMALS[this.kind()].hue})`,
  );
}
