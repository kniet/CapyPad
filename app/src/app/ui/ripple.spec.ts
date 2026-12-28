import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Ripple, RIPPLE_MS } from './ripple';

@Component({
  imports: [Ripple],
  template: `<button type="button" appRipple [disabled]="disabled()" (click)="clicks = clicks + 1">
    Nowa lista
  </button>`,
})
class Host {
  readonly disabled = signal(false);
  clicks = 0;
}

function press(target: Element, x = 30, y = 20): void {
  target.dispatchEvent(
    new MouseEvent('pointerdown', { clientX: x, clientY: y, bubbles: true, button: 0 }),
  );
}

function reduceMotion(reduce: boolean): void {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    value: (query: string) => ({ matches: reduce && query.includes('reduce') }),
  });
}

describe('Ripple', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    reduceMotion(false);
  });

  afterEach(() => {
    vi.useRealTimers();
    Reflect.deleteProperty(window, 'matchMedia');
  });

  const render = () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const button = (fixture.nativeElement as HTMLElement).querySelector('button')!;
    button.getBoundingClientRect = () => new DOMRect(0, 0, 200, 50);
    return { fixture, button };
  };

  const waves = (button: HTMLElement) => button.querySelectorAll('.ripple-wave');

  it('should spread a wave from the point of the press', () => {
    const { button } = render();

    press(button, 30, 20);

    expect(button.classList).toContain('ripple');
    const wave = waves(button)[0] as HTMLElement;
    expect(wave).toBeTruthy();
    expect(wave.getAttribute('aria-hidden')).toBe('true');
    // The farthest corner, (200, 50), is about 173 px from (30, 20): the circle reaches it.
    const radius = Math.hypot(170, 30);
    expect(parseFloat(wave.style.width)).toBeCloseTo(radius * 2, 3);
    expect(parseFloat(wave.style.left)).toBeCloseTo(30 - radius, 3);
    expect(parseFloat(wave.style.top)).toBeCloseTo(20 - radius, 3);
  });

  it('should remove the wave once its animation ends', () => {
    const { button } = render();
    press(button);

    waves(button)[0].dispatchEvent(new Event('animationend'));

    expect(waves(button).length).toBe(0);
  });

  it('should remove the wave even when no animation runs', () => {
    const { button } = render();
    press(button);
    press(button);
    expect(waves(button).length).toBe(2);

    vi.advanceTimersByTime(RIPPLE_MS + 100);

    expect(waves(button).length).toBe(0);
  });

  it('should leave the click to the button', () => {
    const { fixture, button } = render();

    press(button);
    button.click();

    expect(fixture.componentInstance.clicks).toBe(1);
  });

  it('should not spread a wave when the system asks for less motion', () => {
    reduceMotion(true);
    const { button } = render();

    press(button);

    expect(waves(button).length).toBe(0);
  });

  it('should not spread a wave on a disabled button', () => {
    const { fixture, button } = render();
    fixture.componentInstance.disabled.set(true);
    fixture.detectChanges();

    press(button);

    expect(waves(button).length).toBe(0);
  });

  it('should take its waves away when the button goes', () => {
    const { fixture, button } = render();
    press(button);

    fixture.destroy();

    expect(waves(button).length).toBe(0);
  });
});
