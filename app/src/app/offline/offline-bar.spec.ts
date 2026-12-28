import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ConnectionService } from './connection.service';
import { OfflineBar, savedAtLabel } from './offline-bar';
import { OfflineStore } from './offline-store';

describe('OfflineBar', () => {
  const at = (day: number, hour: number, minute: number) =>
    new Date(2026, 11, day, hour, minute).getTime();

  it('should add the date only when it was another day', () => {
    expect(savedAtLabel(at(24, 14, 32), at(24, 23, 59))).toBe('14:32');
    expect(savedAtLabel(at(24, 9, 5), at(25, 0, 1))).toBe('24.12, 9:05');
  });

  it('should show only without network, with the time once there is one', async () => {
    const savedAt = signal<number | null>(null);
    TestBed.configureTestingModule({
      imports: [OfflineBar],
      providers: [{ provide: OfflineStore, useValue: { savedAt } }],
    });
    const fixture = TestBed.createComponent(OfflineBar);
    const text = async () => {
      await fixture.whenStable();
      return (fixture.nativeElement as HTMLElement).textContent?.trim();
    };
    expect(await text()).toBe('');

    TestBed.inject(ConnectionService).lost(Date.now());
    expect(await text()).toBe('Brak połączenia');

    const now = new Date();
    now.setHours(14, 32);
    savedAt.set(now.getTime());
    expect(await text()).toBe('Brak połączenia · stan z 14:32');
  });
});
