import { TestBed } from '@angular/core/testing';
import { App } from '@capacitor/app';
import { AppResumeService } from './app-resume.service';

const remove = vi.fn(() => Promise.resolve());

vi.mock('@capacitor/app', () => ({
  App: { addListener: vi.fn(() => Promise.resolve({ remove })) },
}));

describe('AppResumeService', () => {
  beforeEach(() => vi.clearAllMocks());

  it('should call the listener when the app comes back to the foreground', () => {
    const listener = vi.fn();

    TestBed.inject(AppResumeService).onResume(listener);
    const [event, registered] = vi.mocked(App.addListener).mock.calls[0] as unknown as [
      string,
      () => void,
    ];
    registered();

    expect(event).toBe('resume');
    expect(listener).toHaveBeenCalledOnce();
  });

  it('should call the listener when the app goes to the background', () => {
    const listener = vi.fn();

    TestBed.inject(AppResumeService).onPause(listener);
    const [event, registered] = vi.mocked(App.addListener).mock.calls[0] as unknown as [
      string,
      () => void,
    ];
    registered();

    expect(event).toBe('pause');
    expect(listener).toHaveBeenCalledOnce();
  });

  it('should stop listening when unsubscribed', async () => {
    const stop = TestBed.inject(AppResumeService).onResume(vi.fn());

    stop();
    await Promise.resolve();
    await Promise.resolve();

    expect(remove).toHaveBeenCalledOnce();
  });
});
