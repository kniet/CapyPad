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
});
