import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Segment, SegmentOption } from './segment';

type Kind = 'SHOPPING' | 'PACKING';

@Component({
  imports: [Segment],
  template: `<app-segment [options]="options" [(value)]="kind" />`,
})
class Host {
  readonly options: SegmentOption<Kind>[] = [
    { value: 'SHOPPING', label: 'Zakupy' },
    { value: 'PACKING', label: 'Pakowanie' },
  ];
  readonly kind = signal<Kind>('SHOPPING');
}

describe('Segment', () => {
  it('should mark the chosen option and switch on tap', async () => {
    const fixture = TestBed.createComponent(Host);
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    const radios = () => [...page.querySelectorAll('[role="radio"]')] as HTMLButtonElement[];

    expect(radios().map((r) => r.textContent?.trim())).toEqual(['Zakupy', 'Pakowanie']);
    expect(radios()[0].getAttribute('aria-checked')).toBe('true');

    radios()[1].click();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(fixture.componentInstance.kind()).toBe('PACKING');
    expect(radios()[1].getAttribute('aria-checked')).toBe('true');
    expect(radios()[0].getAttribute('aria-checked')).toBe('false');
  });
});
