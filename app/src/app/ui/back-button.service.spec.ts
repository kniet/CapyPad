import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { App } from '@capacitor/app';
import { Capacitor } from '@capacitor/core';
import { BackButtonService } from './back-button.service';

vi.mock('@capacitor/app', () => ({
  App: { addListener: vi.fn(() => Promise.resolve({ remove: vi.fn() })), exitApp: vi.fn() },
}));

describe('BackButtonService', () => {
  let back: BackButtonService;
  const router = { url: '/notes/4' };

  beforeEach(() => {
    vi.clearAllMocks();
    // A spy, not a module mock: the test run shares modules between spec files.
    vi.spyOn(Capacitor, 'isNativePlatform').mockReturnValue(true);
    vi.mocked(App.exitApp).mockReset().mockResolvedValue(undefined);
    router.url = '/notes/4';
    TestBed.configureTestingModule({ providers: [{ provide: Router, useValue: router }] });
    back = TestBed.inject(BackButtonService);
  });

  afterEach(() => vi.restoreAllMocks());

  it('should close the newest sheet first', () => {
    const older = vi.fn();
    const newer = vi.fn();
    back.push(older);
    back.push(newer);

    back.handle(true);

    expect(newer).toHaveBeenCalledOnce();
    expect(older).not.toHaveBeenCalled();
    back.handle(true);
    expect(older).toHaveBeenCalledOnce();
  });

  it('should go back in history when no sheet is open', () => {
    const historyBack = vi.spyOn(window.history, 'back').mockImplementation(() => undefined);

    back.handle(true);

    expect(historyBack).toHaveBeenCalledOnce();
    expect(App.exitApp).not.toHaveBeenCalled();
  });

  it('should leave the app when there is nowhere to go back to', () => {
    back.handle(false);

    expect(App.exitApp).toHaveBeenCalledOnce();
  });

  it('should leave the app from the home and login screens even with history behind them', () => {
    const historyBack = vi.spyOn(window.history, 'back').mockImplementation(() => undefined);

    router.url = '/';
    back.handle(true);
    router.url = '/login';
    back.handle(true);

    expect(App.exitApp).toHaveBeenCalledTimes(2);
    expect(historyBack).not.toHaveBeenCalled();
  });

  it('should still close a sheet on the home screen first', () => {
    const close = vi.fn();
    back.push(close);
    router.url = '/';

    back.handle(true);

    expect(close).toHaveBeenCalledOnce();
    expect(App.exitApp).not.toHaveBeenCalled();
  });

  it('should not try to leave in the browser, where Capacitor cannot close the app', async () => {
    vi.spyOn(Capacitor, 'isNativePlatform').mockReturnValue(false);
    vi.mocked(App.exitApp).mockRejectedValue(new Error('Not implemented on web.'));

    back.handle(false);
    await Promise.resolve();

    expect(App.exitApp).not.toHaveBeenCalled();
  });

  it('should swallow a refusal to leave the app instead of leaving it unhandled', async () => {
    const refused = Promise.reject(new Error('Not implemented on web.'));
    const caught = vi.spyOn(refused, 'catch');
    vi.mocked(App.exitApp).mockReturnValue(refused);

    back.handle(false);
    await Promise.resolve();

    expect(App.exitApp).toHaveBeenCalledOnce();
    expect(caught).toHaveBeenCalled();
  });

  it('should forget a closer once it is removed', () => {
    const close = vi.fn();
    const remove = back.push(close);
    vi.spyOn(window.history, 'back').mockImplementation(() => undefined);

    remove();
    back.handle(true);

    expect(close).not.toHaveBeenCalled();
  });

  it('should listen to the Android back button once started', () => {
    back.start('android');
    back.start('ios');

    expect(App.addListener).toHaveBeenCalledOnce();
    expect(App.addListener).toHaveBeenCalledWith('backButton', expect.any(Function));
  });
});
