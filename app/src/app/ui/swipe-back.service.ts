import {
  ApplicationRef,
  ComponentRef,
  Injectable,
  Type,
  createComponent,
  inject,
} from '@angular/core';
import { NavigationCancel, NavigationEnd, NavigationError, Router } from '@angular/router';
import { filter, firstValueFrom, take, timeout } from 'rxjs';
import { BackButtonService } from './back-button.service';
import { prefersReducedMotion } from './motion';
import { holdLoading, isSliding, switchWithoutSlide } from './slide';
import { UpNavigation } from './up-navigation';

/** How close to a side of the screen a finger has to land for a step back. */
export const EDGE_PX = 24;
/** How far a finger moves before it decides between a step back and a scroll. */
const SLOP_PX = 8;
/** The share of the width past which letting go steps back. */
const COMMIT_SHARE = 0.35;
/** A flick this fast, in px per ms, decides by its direction, however short it was. */
const FLICK_SPEED = 0.4;
/** How much of its way the screen below moves, as in the slide of styles.scss. */
const UNDER_SHARE = 0.3;
const SETTLE_MS = 300;
const EASING = 'cubic-bezier(0.32, 0.72, 0, 1)';
/** After this long a navigation that has not come through counts as failed. */
const NAVIGATION_MS = 2000;

/** `1` from the left side, moving right; `-1` from the right side, moving left. */
type Side = 1 | -1;

interface Drag {
  touchId: number;
  side: Side;
  startX: number;
  startY: number;
  width: number;
  up: string;
  /** The last two moves, for the speed of letting go. */
  last: { x: number; time: number };
  speed: number;
  /** Set once the finger has decided for a step back. */
  screen: HTMLElement | null;
  under: ComponentRef<unknown> | null;
  /** All is back in place: a screen that arrives only now has nothing to lie under. */
  over: boolean;
  release: () => void;
}

let edgesTaken = false;

/** Whether a touch landing here belongs to the step back, so a row must not take it for its own swipe. */
export function onBackEdge(x: number): boolean {
  return edgesTaken && sideOf(x) !== null;
}

/** The screen "‹" of the address leads to, or `null` where there is nothing above. */
export function upOf(url: string): string | null {
  const path = url.split(/[?#]/)[0];
  if (path === '/settings/categories') {
    return '/settings';
  }
  return path === '/settings' || path.startsWith('/notes/') ? '/' : null;
}

/**
 * The step back by a finger from the side of the screen, from either one: the screen follows the finger and uncovers
 * the one above it in the app, a live one with what is stored on the phone. Let go far enough, or with a flick, it
 * leaves and "‹" of the screen happens; otherwise it comes back, untouched. An open sheet has to be closed first.
 *
 * Not on Android, where the system has this gesture and `BackButtonService` answers it.
 */
@Injectable({ providedIn: 'root' })
export class SwipeBackService {
  private readonly app = inject(ApplicationRef);
  private readonly router = inject(Router);
  private readonly upNavigation = inject(UpNavigation);
  private readonly backButton = inject(BackButtonService);
  private readonly root = document.documentElement;
  private drag: Drag | null = null;
  /** The screen is on its way after the finger let go. */
  private settling = false;

  /** Starts listening. Called once, when the app starts. */
  start(platform: string): void {
    if (platform === 'android') {
      return;
    }
    document.addEventListener('touchstart', (event) => this.down(event), { passive: true });
    // Not passive: once the finger steps back, the page must not scroll.
    document.addEventListener('touchmove', (event) => this.move(event), { passive: false });
    document.addEventListener('touchend', (event) => this.lift(event, false));
    document.addEventListener('touchcancel', (event) => this.lift(event, true));
    this.router.events
      .pipe(filter((event) => event instanceof NavigationEnd))
      .subscribe((event) => {
        edgesTaken = upOf(event.urlAfterRedirects) !== null;
      });
  }

  private down(event: TouchEvent): void {
    if (this.drag || this.settling) {
      return; // A second finger changes nothing.
    }
    const touch = event.touches[0];
    const side = event.touches.length === 1 ? sideOf(touch.clientX) : null;
    const up = upOf(this.router.url);
    if (side === null || up === null || this.backButton.covered() || isSliding()) {
      return;
    }
    this.drag = {
      touchId: touch.identifier,
      side,
      startX: touch.clientX,
      startY: touch.clientY,
      width: window.innerWidth,
      up,
      last: { x: touch.clientX, time: event.timeStamp },
      speed: 0,
      screen: null,
      under: null,
      over: false,
      release: () => undefined,
    };
  }

  private move(event: TouchEvent): void {
    const drag = this.drag;
    const touch = drag && touchOf(event, drag);
    if (!drag || !touch) {
      return;
    }
    const way = (touch.clientX - drag.startX) * drag.side;
    if (!drag.screen) {
      const across = Math.abs(touch.clientY - drag.startY);
      if (Math.max(Math.abs(way), across) <= SLOP_PX) {
        return;
      }
      const screen = document.querySelector<HTMLElement>('.screen');
      if (way <= across || !screen) {
        this.drag = null;
        return;
      }
      this.begin(drag, screen);
    }
    if (event.cancelable) {
      event.preventDefault();
    }
    const elapsed = event.timeStamp - drag.last.time;
    if (elapsed > 0) {
      drag.speed = ((touch.clientX - drag.last.x) * drag.side) / elapsed;
      drag.last = { x: touch.clientX, time: event.timeStamp };
    }
    this.place(drag, way);
  }

  private begin(drag: Drag, screen: HTMLElement): void {
    drag.screen = screen;
    screen.classList.add('leaving-screen');
    this.root.dataset['stepBack'] = '';
    holdLoading(new Promise<void>((resolve) => (drag.release = resolve)));
    void this.uncover(drag, screen);
  }

  /** Puts the screen above in the app under the one that leaves. */
  private async uncover(drag: Drag, screen: HTMLElement): Promise<void> {
    const route = this.router.config.find(({ path }) => `/${path}` === drag.up);
    const type = (await route?.loadComponent?.()) as Type<unknown> | undefined;
    if (!type || drag.over) {
      return;
    }
    const under = createComponent(type, { environmentInjector: this.app.injector });
    const host = under.location.nativeElement as HTMLElement;
    host.classList.add('under-screen');
    host.inert = true;
    screen.before(host);
    this.app.attachView(under.hostView);
    drag.under = under;
    this.place(drag, (drag.last.x - drag.startX) * drag.side);
  }

  private place(drag: Drag, way: number): void {
    const [over, under] = positions(drag, way / drag.width);
    drag.screen!.style.transform = over;
    if (drag.under) {
      hostOf(drag.under).style.transform = under;
    }
  }

  private lift(event: TouchEvent, cancelled: boolean): void {
    const drag = this.drag;
    const touch = drag && touchOf(event, drag);
    if (!drag || !touch) {
      return;
    }
    this.drag = null;
    if (!drag.screen) {
      return;
    }
    const way = (touch.clientX - drag.startX) * drag.side;
    // A finger that stopped before it let go has not flicked.
    const speed = event.timeStamp - drag.last.time > 80 ? 0 : drag.speed;
    const back =
      !cancelled && (Math.abs(speed) >= FLICK_SPEED ? speed > 0 : way > drag.width * COMMIT_SHARE);
    void this.settle(drag, back);
  }

  private async settle(drag: Drag, back: boolean): Promise<void> {
    this.settling = true;
    try {
      await this.slideTo(drag, back ? 1 : 0);
      if (back) {
        await this.stepBack(drag.up);
      }
    } finally {
      drag.over = true;
      drag.screen!.classList.remove('leaving-screen');
      drag.screen!.style.transform = '';
      if (drag.under) {
        this.app.detachView(drag.under.hostView);
        drag.under.destroy();
      }
      delete this.root.dataset['stepBack'];
      drag.release();
      this.settling = false;
    }
  }

  private async slideTo(drag: Drag, share: number): Promise<void> {
    const targets = [drag.screen!, ...(drag.under ? [hostOf(drag.under)] : [])];
    const ends = positions(drag, share);
    const running = targets.map((element, index) => {
      const from = element.style.transform;
      element.style.transform = ends[index];
      return prefersReducedMotion()
        ? undefined
        : element.animate?.([{ transform: from }, { transform: ends[index] }], {
            duration: SETTLE_MS,
            easing: EASING,
          }).finished;
    });
    await Promise.allSettled(running);
  }

  /** Does what "‹" does, but at once, and waits until the new screen stands where the uncovered one is. */
  private async stepBack(up: string): Promise<void> {
    const arrived = firstValueFrom(
      this.router.events.pipe(
        filter(
          (event) =>
            event instanceof NavigationEnd ||
            event instanceof NavigationCancel ||
            event instanceof NavigationError,
        ),
        take(1),
        timeout(NAVIGATION_MS),
      ),
    ).catch(() => undefined);
    switchWithoutSlide();
    this.upNavigation.up(up);
    await arrived;
    await nextFrame();
  }
}

function sideOf(x: number): Side | null {
  if (x <= EDGE_PX) {
    return 1;
  }
  return x >= window.innerWidth - EDGE_PX ? -1 : null;
}

/** Where the leaving screen and the one below it are when the finger has gone this share of the width. */
function positions(drag: Drag, share: number): [string, string] {
  const gone = Math.min(1, Math.max(0, share));
  return [
    `translateX(${gone * 100 * drag.side}%)`,
    `translateX(${(gone - 1) * 100 * UNDER_SHARE * drag.side}%)`,
  ];
}

function touchOf(event: TouchEvent, drag: Drag): Touch | undefined {
  return Array.from(event.changedTouches).find(({ identifier }) => identifier === drag.touchId);
}

function hostOf(ref: ComponentRef<unknown>): HTMLElement {
  return ref.location.nativeElement as HTMLElement;
}

function nextFrame(): Promise<void> {
  return new Promise((resolve) => requestAnimationFrame(() => resolve()));
}
