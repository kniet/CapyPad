import { Location } from '@angular/common';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router, RouterOutlet } from '@angular/router';
import { BackButtonService } from './back-button.service';
import { onBackEdge, SwipeBackService, upOf } from './swipe-back.service';

@Component({ template: 'home', host: { class: 'screen home' } })
class Home {}
@Component({ template: 'note', host: { class: 'screen note' } })
class Note {}
@Component({ imports: [RouterOutlet], template: '<router-outlet />' })
class Shell {}

describe('SwipeBackService', () => {
  const width = window.innerWidth;
  let router: Router;
  let page: HTMLElement;
  let time: number;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'notes/:noteId', loadComponent: () => Promise.resolve(Note) },
          { path: '', loadComponent: () => Promise.resolve(Home) },
        ]),
      ],
    });
    const fixture = TestBed.createComponent(Shell);
    page = fixture.nativeElement as HTMLElement;
    document.body.append(page);
    await fixture.whenStable();
    router = TestBed.inject(Router);
    // The app does this on its first navigation; "‹" goes back in history.
    router.setUpLocationChangeListener();
    TestBed.inject(SwipeBackService).start('ios');
    await router.navigateByUrl('/');
    await router.navigateByUrl('/notes/4');
    time = 0;
  });

  // Listeners on the document outlive a test, but not the page they act on.
  afterEach(async () => {
    await router.navigateByUrl('/');
    page.remove();
  });

  function touch(type: string, x: number, y = 300, after = 100): Event {
    const point = { identifier: 1, clientX: x, clientY: y };
    const event = new Event(type, { bubbles: true, cancelable: true });
    time += after;
    Object.defineProperties(event, {
      touches: { value: type === 'touchend' ? [] : [point] },
      changedTouches: { value: [point] },
      timeStamp: { value: time },
    });
    (document.querySelector('.note') ?? document.body).dispatchEvent(event);
    return event;
  }

  const note = () => page.querySelector<HTMLElement>('.note');
  const uncovered = () => page.querySelector<HTMLElement>('.under-screen');

  it.each([
    ['/notes/4', '/'],
    ['/settings', '/'],
    ['/settings/categories', '/settings'],
    ['/', null],
    ['/login', null],
  ])('should know the screen above %s', (url, up) => {
    expect(upOf(url)).toBe(up);
  });

  it.each([
    ['left', 5, width * 0.6],
    ['right', width - 5, width * 0.4],
  ])(
    'should follow a finger from the %s side and step back past the threshold',
    async (side, from, to) => {
      touch('touchstart', from);
      const moved = touch('touchmove', to);
      expect(moved.defaultPrevented).toBe(true);
      await vi.waitFor(() => expect(uncovered()?.classList).toContain('home'));
      expect(note()!.style.transform).toMatch(
        side === 'left' ? /translateX\(\d/ : /translateX\(-\d/,
      );

      touch('touchend', to);
      await vi.waitFor(() => expect(router.url).toBe('/'));
      await vi.waitFor(() => expect(uncovered()).toBeNull());
      expect(page.querySelectorAll('.screen')).toHaveLength(1);
      expect(document.documentElement.dataset['stepBack']).toBeUndefined();
      expect(TestBed.inject(Location).path()).toBe('');
    },
  );

  it('should bring the same screen back when let go too early', async () => {
    const before = note();
    touch('touchstart', 5);
    touch('touchmove', width * 0.2);
    await vi.waitFor(() => expect(uncovered()).not.toBeNull());

    touch('touchend', width * 0.2);
    await vi.waitFor(() => expect(uncovered()).toBeNull());
    expect(router.url).toBe('/notes/4');
    expect(note()).toBe(before);
    expect(note()!.style.transform).toBe('');
  });

  it('should step back after a short flick, but not after one the other way', async () => {
    touch('touchstart', 5);
    touch('touchmove', width * 0.5, 300, 100);
    touch('touchmove', width * 0.4, 300, 16);
    touch('touchend', width * 0.4, 300, 8);
    await vi.waitFor(() => expect(note()!.classList).not.toContain('leaving-screen'));
    expect(uncovered()).toBeNull();
    expect(router.url).toBe('/notes/4');

    touch('touchstart', 5);
    touch('touchmove', 40, 300, 16);
    expect(note()!.classList).toContain('leaving-screen');
    touch('touchend', 40, 300, 8);
    await vi.waitFor(() => expect(router.url).toBe('/'));
  });

  it('should leave a scroll, a touch away from the sides and an open sheet alone', () => {
    touch('touchstart', 5);
    expect(touch('touchmove', 12, 380).defaultPrevented).toBe(false);
    touch('touchend', 12, 380);

    touch('touchstart', width / 2);
    expect(touch('touchmove', width * 0.9).defaultPrevented).toBe(false);
    touch('touchend', width * 0.9);

    const close = TestBed.inject(BackButtonService).push(() => undefined);
    touch('touchstart', 5);
    expect(touch('touchmove', width * 0.9).defaultPrevented).toBe(false);
    touch('touchend', width * 0.9);
    close();
  });

  it('should claim the sides only where there is a screen above', async () => {
    expect([onBackEdge(5), onBackEdge(width - 5), onBackEdge(width / 2)]).toEqual([
      true,
      true,
      false,
    ]);
    await router.navigateByUrl('/');
    expect(onBackEdge(5)).toBe(false);
  });
});
