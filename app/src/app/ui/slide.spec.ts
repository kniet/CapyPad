import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, provideRouter, Router } from '@angular/router';
import {
  holdLoading,
  isSliding,
  slideBetween,
  slideInterceptor,
  slideScreens,
  switchWithoutSlide,
} from './slide';

@Component({ template: '' })
class Screen {}

describe('slide', () => {
  const root = document.documentElement;
  let snapshots: Record<string, ActivatedRouteSnapshot>;

  let frames: FrameRequestCallback[];

  beforeEach(async () => {
    frames = [];
    vi.spyOn(window, 'requestAnimationFrame').mockImplementation((frame) => frames.push(frame));
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([slideInterceptor])),
        provideHttpClientTesting(),
        provideRouter(
          ['login', 'settings/categories', 'settings', 'notes/:noteId', ''].map((path) => ({
            path,
            component: Screen,
          })),
        ),
      ],
    });
    const router = TestBed.inject(Router);
    snapshots = {};
    for (const url of ['/login', '/', '/settings', '/settings/categories', '/notes/4']) {
      await router.navigateByUrl(url);
      snapshots[url] = router.routerState.snapshot.root;
    }
  });

  afterEach(() => {
    delete root.dataset['slide'];
    delete root.dataset['slideRun'];
    vi.restoreAllMocks();
  });

  it.each([
    ['/', '/notes/4', 'forward'],
    ['/', '/settings', 'forward'],
    ['/settings', '/settings/categories', 'forward'],
    ['/notes/4', '/', 'back'],
    ['/settings/categories', '/settings', 'back'],
    ['/settings/categories', '/', 'back'],
    ['/login', '/', null],
    ['/settings', '/login', null],
    ['/', '/', null],
  ])('should tell the direction from %s to %s by the depth of the screens', (from, to, slide) => {
    expect(slideBetween(snapshots[from], snapshots[to])).toBe(slide);
  });

  const transition = () => {
    let finish!: () => void;
    const finished = new Promise<undefined>((resolve) => (finish = () => resolve(undefined)));
    const skipTransition = vi.fn();
    const ready = Promise.resolve();
    return { finish, skipTransition, info: { finished, ready, skipTransition } as never };
  };

  it('should mark the page for the styles while the screens slide', async () => {
    const { finish, skipTransition, info } = transition();

    slideScreens({ transition: info, from: snapshots['/'], to: snapshots['/notes/4'] });
    expect(root.dataset['slide']).toBe('forward');
    finish();
    await Promise.resolve();
    await Promise.resolve();

    expect(root.dataset['slide']).toBeUndefined();
    expect(skipTransition).not.toHaveBeenCalled();
  });

  it('should start moving only once the first picture has been drawn', async () => {
    const { finish, info } = transition();

    slideScreens({ transition: info, from: snapshots['/'], to: snapshots['/notes/4'] });
    await vi.waitFor(() => expect(frames).toHaveLength(1));
    frames[0](0);
    expect(root.dataset['slideRun']).toBeUndefined();
    frames[1](16);
    expect(root.dataset['slideRun']).toBe('');

    finish();
    await vi.waitFor(() => expect(root.dataset['slideRun']).toBeUndefined());
  });

  it('should switch at once, one time only, after a finger has moved the screens', async () => {
    switchWithoutSlide();
    const first = transition();
    slideScreens({ transition: first.info, from: snapshots['/notes/4'], to: snapshots['/'] });
    expect(first.skipTransition).toHaveBeenCalledOnce();
    expect(isSliding()).toBe(false);

    const second = transition();
    slideScreens({ transition: second.info, from: snapshots['/'], to: snapshots['/notes/4'] });
    expect(second.skipTransition).not.toHaveBeenCalled();
    expect(isSliding()).toBe(true);
    second.finish();
    await vi.waitFor(() => expect(isSliding()).toBe(false));
  });

  it('should hold back what screens load while a finger moves them', async () => {
    const http = TestBed.inject(HttpClient);
    const backend = TestBed.inject(HttpTestingController);
    let release!: () => void;
    holdLoading(new Promise<void>((resolve) => (release = resolve)));

    http.get('/api/notes').subscribe();
    backend.expectNone('/api/notes');

    release();
    await vi.waitFor(() => backend.expectOne('/api/notes'));
  });

  it('should keep the mark of a newer slide when an interrupted one ends', async () => {
    const first = transition();
    const second = transition();
    slideScreens({ transition: first.info, from: snapshots['/'], to: snapshots['/notes/4'] });
    slideScreens({ transition: second.info, from: snapshots['/notes/4'], to: snapshots['/'] });

    first.finish();
    await Promise.resolve();
    await Promise.resolve();

    expect(root.dataset['slide']).toBe('back');
  });

  it('should hold back what a screen loads, but no change, until the slide ends', async () => {
    const http = TestBed.inject(HttpClient);
    const backend = TestBed.inject(HttpTestingController);
    const { finish, info } = transition();
    slideScreens({ transition: info, from: snapshots['/'], to: snapshots['/notes/4'] });

    http.get('/api/notes').subscribe();
    http.patch('/api/notes/4/items/1', {}).subscribe();
    backend.expectNone('/api/notes');
    backend.expectOne('/api/notes/4/items/1');

    finish();
    await vi.waitFor(() => backend.expectOne('/api/notes'));
    http.get('/api/account').subscribe();
    backend.expectOne('/api/account');
  });

  it('should switch at once around the login and when less motion is asked for', () => {
    const login = transition();
    slideScreens({ transition: login.info, from: snapshots['/login'], to: snapshots['/'] });
    expect(login.skipTransition).toHaveBeenCalledOnce();

    const matchMedia = vi.fn(() => ({ matches: true }));
    vi.stubGlobal('matchMedia', matchMedia);
    const calm = transition();
    slideScreens({ transition: calm.info, from: snapshots['/'], to: snapshots['/notes/4'] });
    vi.unstubAllGlobals();
    expect(calm.skipTransition).toHaveBeenCalledOnce();
    expect(root.dataset['slide']).toBeUndefined();
  });
});
