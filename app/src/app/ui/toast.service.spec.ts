import { TestBed } from '@angular/core/testing';
import { ToastService } from './toast.service';

describe('ToastService', () => {
  let toasts: ToastService;

  beforeEach(() => {
    vi.useFakeTimers();
    toasts = TestBed.inject(ToastService);
  });

  afterEach(() => vi.useRealTimers());

  it('should show the message', () => {
    toasts.show('Dodano do: Nabiał');

    expect(toasts.current()?.message).toBe('Dodano do: Nabiał');
  });

  it('should hide after the default duration', () => {
    toasts.show('Dodano do: Nabiał');

    vi.advanceTimersByTime(2599);
    expect(toasts.current()).not.toBeNull();
    vi.advanceTimersByTime(1);
    expect(toasts.current()).toBeNull();
  });

  it('should restart the timer when replaced', () => {
    toasts.show('a');
    vi.advanceTimersByTime(2000);
    toasts.show('b');

    vi.advanceTimersByTime(1000);
    expect(toasts.current()?.message).toBe('b');
    vi.advanceTimersByTime(1600);
    expect(toasts.current()).toBeNull();
  });

  it('should keep the action', () => {
    const action = { label: 'Cofnij', run: vi.fn() };

    toasts.show('Usunięto', { action });

    expect(toasts.current()?.action).toBe(action);
  });

  it('should hide at once when dismissed', () => {
    toasts.show('a');

    toasts.dismiss();

    expect(toasts.current()).toBeNull();
  });
});
