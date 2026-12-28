/** Whether the person asked the system for less motion; `false` where the browser cannot tell. */
export function prefersReducedMotion(): boolean {
  return window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;
}
