import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { BackButtonService } from './back-button.service';
import { Sheet } from './sheet';

vi.mock('@capacitor/app', () => ({ App: { addListener: vi.fn(), exitApp: vi.fn() } }));

@Component({
  imports: [Sheet],
  template: `
    @if (open()) {
      <app-sheet label="Nowa lista" (closed)="open.set(false)"><p>treść</p></app-sheet>
    }
  `,
})
class Host {
  readonly open = signal(true);
}

describe('Sheet', () => {
  const render = async () => {
    const fixture = TestBed.createComponent(Host);
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    const settle = async () => {
      fixture.detectChanges();
      await fixture.whenStable();
    };
    return { fixture, page, settle };
  };

  it('should show the projected content in a labelled dialog', async () => {
    const { page } = await render();

    const dialog = page.querySelector('[role="dialog"]');
    expect(dialog?.getAttribute('aria-label')).toBe('Nowa lista');
    expect(dialog?.textContent).toContain('treść');
  });

  it('should close when the backdrop is tapped', async () => {
    const { page, settle } = await render();

    (page.querySelector('.scrim') as HTMLElement).click();
    await settle();

    expect(page.querySelector('[role="dialog"]')).toBeNull();
  });

  it('should close on the Android back button instead of leaving the screen', async () => {
    const historyBack = vi.spyOn(window.history, 'back').mockImplementation(() => undefined);
    // On a list: on the home screen back would leave the app instead.
    TestBed.configureTestingModule({
      providers: [{ provide: Router, useValue: { url: '/notes/4' } }],
    });
    const { page, settle } = await render();

    TestBed.inject(BackButtonService).handle(true);
    await settle();

    expect(page.querySelector('[role="dialog"]')).toBeNull();
    expect(historyBack).not.toHaveBeenCalled();
    // Closed, the sheet no longer catches the button.
    TestBed.inject(BackButtonService).handle(true);
    expect(historyBack).toHaveBeenCalledOnce();
  });

  describe('pulled by a finger', () => {
    let time = 0;
    const touch = (target: Element, type: string, x: number, y: number, after = 100) => {
      const point = { identifier: 1, clientX: x, clientY: y };
      const event = new Event(type, { bubbles: true, cancelable: true });
      time += after;
      Object.defineProperties(event, {
        touches: { value: type === 'touchend' ? [] : [point] },
        changedTouches: { value: [point] },
        timeStamp: { value: time },
      });
      target.dispatchEvent(event);
      return event;
    };
    const open = async () => {
      const { fixture, page, settle } = await render();
      const panel = page.querySelector<HTMLElement>('[role="dialog"]')!;
      Object.defineProperty(panel, 'offsetHeight', { value: 600 });
      return { isOpen: () => fixture.componentInstance.open(), panel, settle };
    };

    it('should follow the finger down and close when let go far enough', async () => {
      const { isOpen, panel, settle } = await open();

      touch(panel, 'touchstart', 100, 300);
      const moved = touch(panel, 'touchmove', 100, 450, 1000);
      expect(panel.style.translate).toContain('150px');
      expect(moved.defaultPrevented).toBe(true);
      touch(panel, 'touchend', 100, 450);
      await settle();

      expect(isOpen()).toBe(false);
    });

    it('should spring back when let go too early', async () => {
      const { isOpen, panel } = await open();

      touch(panel, 'touchstart', 100, 300);
      touch(panel, 'touchmove', 100, 350, 1000);
      touch(panel, 'touchend', 100, 350);

      expect(isOpen()).toBe(true);
      expect(panel.style.translate).toBe('');
    });

    it('should close on a short flick down', async () => {
      const { isOpen, panel } = await open();

      touch(panel, 'touchstart', 100, 300);
      touch(panel, 'touchmove', 100, 340, 20);
      touch(panel, 'touchend', 100, 340, 10);

      expect(isOpen()).toBe(false);
    });

    it.each([
      ['up', 100, 100, 0],
      ['sideways', 400, 320, 0],
      ['down while its content is scrolled', 100, 500, 40],
    ])('should leave a move %s alone', async (_, x, y, scrolled) => {
      const { isOpen, panel } = await open();
      panel.scrollTop = scrolled;

      touch(panel, 'touchstart', 100, 300);
      const moved = touch(panel, 'touchmove', x, y);
      touch(panel, 'touchend', x, y);

      expect(moved.defaultPrevented).toBe(false);
      expect(panel.style.translate).toBe('');
      expect(isOpen()).toBe(true);
    });
  });
});
