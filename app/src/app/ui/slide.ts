import { HttpInterceptorFn } from '@angular/common/http';
import { ActivatedRouteSnapshot, ViewTransitionInfo } from '@angular/router';
import { from as fromPromise, switchMap } from 'rxjs';
import { prefersReducedMotion } from './motion';

export type Slide = 'forward' | 'back';

/**
 * Which way the screens slide: deeper into the app forward, up again back. The depth of the address decides, not how the
 * navigation was made, so "‹", the back button of Android and a replaced history entry all slide the same way. `null`
 * between screens of one depth and around the login, which is no step in the app.
 */
export function slideBetween(
  from: ActivatedRouteSnapshot,
  to: ActivatedRouteSnapshot,
): Slide | null {
  const [before, after] = [segmentsOf(from), segmentsOf(to)];
  if (before.length === after.length || before[0] === 'login' || after[0] === 'login') {
    return null;
  }
  return after.length > before.length ? 'forward' : 'back';
}

/**
 * Slides the screens like iOS, as `onViewTransitionCreated` of the router: marks `<html>` with `data-slide`, which the
 * animations in styles.scss key on. Without a direction, or when less motion is asked for, the screens just switch, as
 * they do where the WebView knows no view transitions.
 *
 * The slide stands still until the phone has drawn its first picture (`data-slide-run`). The clock of an animation runs
 * from its start, and drawing two whole screens for the first time takes a phone several frames: the slide would begin
 * with a jump over up to half of its way.
 */
export function slideScreens({ transition, from, to }: ViewTransitionInfo): void {
  const root = document.documentElement;
  const slide = switchNext || prefersReducedMotion() ? null : slideBetween(from, to);
  switchNext = false;
  if (!slide) {
    transition.skipTransition();
    return;
  }
  root.dataset['slide'] = slide;
  delete root.dataset['slideRun'];
  current = transition;
  const run = () => {
    if (current === transition) {
      root.dataset['slideRun'] = '';
    }
  };
  // One frame to draw it, another to know it was drawn. Rejects when the slide is skipped, which ends it anyway.
  transition.ready.then(
    () => requestAnimationFrame(() => requestAnimationFrame(run)),
    () => undefined,
  );
  const done = () => {
    // A newer navigation interrupts the slide, and the mark is its own by then.
    if (current === transition) {
      current = null;
      delete root.dataset['slide'];
      delete root.dataset['slideRun'];
    }
  };
  ended = transition.finished.then(done, done);
}

/** The slide under way. */
let current: ViewTransitionInfo['transition'] | null = null;
/** Settles with the end of the latest slide; never rejects. */
let ended: Promise<void> = Promise.resolve();
/** The next navigation switches the screens at once. */
let switchNext = false;
/** A finger moves the screens; settles when it is over. */
let held: Promise<void> | null = null;

/** Whether the screens are sliding right now. */
export function isSliding(): boolean {
  return current !== null;
}

/** Makes the next navigation switch at once: the finger has already moved the screens (`SwipeBackService`). */
export function switchWithoutSlide(): void {
  switchNext = true;
}

/** Holds back what screens load, as during a slide, until the promise settles. */
export function holdLoading(until: Promise<void>): void {
  held = until;
  const done = () => {
    if (held === until) {
      held = null;
    }
  };
  until.then(done, done);
}

/**
 * Holds back what a screen loads on opening until it has slid in: an answer in the middle of the slide redraws the
 * screen and makes it stutter. The stored lists show meanwhile. Changes are sent at once.
 */
export const slideInterceptor: HttpInterceptorFn = (request, next) => {
  const wait = held ?? (current && ended);
  return wait && request.method === 'GET'
    ? fromPromise(wait).pipe(switchMap(() => next(request)))
    : next(request);
};

function segmentsOf(root: ActivatedRouteSnapshot): string[] {
  const segments: string[] = [];
  for (let route: ActivatedRouteSnapshot | null = root; route; route = route.firstChild) {
    segments.push(...route.url.map((segment) => segment.path));
  }
  return segments;
}
