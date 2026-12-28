import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Item } from './items.service';
import { ItemRow, SLIDE_OUT_MS } from './item-row';

const kuba = { name: 'Kuba', avatar: 'capy' as const, viewer: true };

@Component({
  imports: [ItemRow],
  template: `<app-item-row
    [item]="item()"
    [locked]="locked()"
    [unsent]="unsent()"
    (ticked)="ticks.push($event)"
    (removed)="removals = removals + 1"
    (opened)="opens = opens + 1"
  />`,
})
class Host {
  readonly item = signal<Item>({
    id: 1,
    content: 'Mleko',
    category: 'DAIRY',
    done: false,
    author: kuba,
    edited: false,
  });
  readonly locked = signal(false);
  readonly unsent = signal(false);
  readonly ticks: boolean[] = [];
  removals = 0;
  opens = 0;
}

function pointer(type: string, x: number, y: number, target: Element): void {
  const event = new MouseEvent(type, { clientX: x, clientY: y, bubbles: true, button: 0 });
  Object.defineProperty(event, 'pointerId', { value: 1 });
  target.dispatchEvent(event);
}

describe('ItemRow', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  const render = () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const row = fixture.nativeElement.querySelector('app-item-row') as HTMLElement;
    const content = row.querySelector('.content') as HTMLElement;
    return { fixture, row, content };
  };

  const swipe = (row: HTMLElement, from: Element, dx: number, dy = 0) => {
    pointer('pointerdown', 10, 10, from);
    pointer('pointermove', 10 + dx / 2, 10 + dy / 2, row);
    pointer('pointermove', 10 + dx, 10 + dy, row);
    pointer('pointerup', 10 + dx, 10 + dy, row);
  };

  it('should delete after a long swipe to the left', async () => {
    const { fixture, row, content } = render();

    swipe(row, content, -200);
    fixture.detectChanges();
    expect(row.classList).toContain('swiping');
    expect(fixture.componentInstance.removals).toBe(0);
    await vi.advanceTimersByTimeAsync(SLIDE_OUT_MS);

    expect(fixture.componentInstance.removals).toBe(1);
  });

  it('should not delete after a swipe to the right', async () => {
    const { fixture, row, content } = render();

    swipe(row, content, 200);
    fixture.detectChanges();
    await vi.advanceTimersByTimeAsync(SLIDE_OUT_MS);

    expect(row.classList).not.toContain('swiping');
    expect(fixture.componentInstance.removals).toBe(0);
    expect((row.querySelector('.slide') as HTMLElement).style.transform).toBe('translateX(0px)');
  });

  it('should spring back after a short swipe', async () => {
    const { fixture, row, content } = render();

    swipe(row, content, -40);
    fixture.detectChanges();
    await vi.advanceTimersByTimeAsync(SLIDE_OUT_MS);

    expect(fixture.componentInstance.removals).toBe(0);
    expect((row.querySelector('.slide') as HTMLElement).style.transform).toBe('translateX(0px)');
  });

  it('should leave a vertical move to the scroll', async () => {
    const { fixture, row, content } = render();

    swipe(row, content, -150, 200);
    await vi.advanceTimersByTimeAsync(SLIDE_OUT_MS);

    expect(fixture.componentInstance.removals).toBe(0);
  });

  it('should not swipe from the checkbox, which still ticks', async () => {
    const { fixture, row } = render();
    const check = row.querySelector('.check') as HTMLButtonElement;

    swipe(row, check, -200);
    await vi.advanceTimersByTimeAsync(SLIDE_OUT_MS);
    check.click();

    expect(fixture.componentInstance.removals).toBe(0);
    expect(fixture.componentInstance.ticks).toEqual([true]);
  });
  it('should open the item when its content is tapped, but not after a swipe', () => {
    const { fixture, row, content } = render();

    content.click();
    expect(fixture.componentInstance.opens).toBe(1);

    swipe(row, content, -40);
    content.click();
    expect(fixture.componentInstance.opens).toBe(1);

    content.click();
    expect(fixture.componentInstance.opens).toBe(2);
  });

  it('should only tick a locked row and mark a tick that waits', async () => {
    const { fixture, row, content } = render();
    fixture.componentInstance.locked.set(true);
    fixture.componentInstance.unsent.set(true);
    fixture.detectChanges();

    (row.querySelector('.check') as HTMLButtonElement).click();
    content.click();
    swipe(row, content, -200);
    await vi.advanceTimersByTimeAsync(SLIDE_OUT_MS);

    expect(fixture.componentInstance.ticks).toEqual([true]);
    expect(fixture.componentInstance.opens).toBe(0);
    expect(fixture.componentInstance.removals).toBe(0);
    expect(row.querySelector('.unsent')?.getAttribute('aria-label')).toBe('Czeka na wysłanie');
  });

  it('should not tick, swipe or open a row the backend has not answered for yet', async () => {
    const { fixture, row, content } = render();
    fixture.componentInstance.item.update((item) => ({ ...item, id: -1 }));
    fixture.detectChanges();
    const check = row.querySelector('.check') as HTMLButtonElement;

    check.click();
    content.click();
    swipe(row, content, -200);
    fixture.detectChanges();
    await vi.advanceTimersByTimeAsync(SLIDE_OUT_MS);

    expect(fixture.componentInstance.ticks).toEqual([]);
    expect(fixture.componentInstance.opens).toBe(0);
    expect(fixture.componentInstance.removals).toBe(0);
    expect(row.classList).not.toContain('swiping');
    expect(check.disabled).toBe(true);
  });
});
