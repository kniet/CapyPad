import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Hint } from './add-feedback';
import { Composer } from './composer';

@Component({
  imports: [Composer],
  template: `<app-composer
    placeholder="Dodaj produkt, np. mleko, chleb"
    [hint]="hint()"
    [disabled]="disabled()"
    [(draft)]="draft"
    (added)="added.push($event)"
  />`,
})
class Host {
  readonly hint = signal<Hint | null>(null);
  readonly draft = signal('');
  readonly disabled = signal(false);
  readonly added: string[] = [];
}

describe('Composer', () => {
  const render = () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    return {
      fixture,
      element,
      input: element.querySelector('input') as HTMLInputElement,
      button: element.querySelector('button.add') as HTMLButtonElement,
    };
  };

  it('should fade the button and add nothing while blank', () => {
    const { fixture, input, button } = render();

    expect(input.placeholder).toBe('Dodaj produkt, np. mleko, chleb');
    expect(button.classList).toContain('idle');
    button.click();
    expect(fixture.componentInstance.added).toEqual([]);
  });

  it('should add what is typed with the button or Enter', () => {
    const { fixture, input, button } = render();

    input.value = 'mleko, chleb';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(fixture.componentInstance.draft()).toBe('mleko, chleb');
    expect(button.classList).not.toContain('idle');
    button.click();
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));

    expect(fixture.componentInstance.added).toEqual(['mleko, chleb', 'mleko, chleb']);
  });

  it('should keep what is typed but add nothing while disabled', () => {
    const { fixture, input, button } = render();
    fixture.componentInstance.draft.set('mleko');
    fixture.componentInstance.disabled.set(true);
    fixture.detectChanges();

    button.click();
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));

    expect(input.disabled).toBe(true);
    expect(input.value).toBe('mleko');
    expect(button.disabled).toBe(true);
    expect(fixture.componentInstance.added).toEqual([]);
  });

  it('should show the hint above the field', () => {
    const { fixture, element } = render();

    fixture.componentInstance.hint.set({ dot: 'red', label: '→ Nabiał', text: 'automatycznie' });
    fixture.detectChanges();

    expect(element.querySelector('.hint')?.textContent).toContain('→ Nabiał');
    expect(element.querySelector('.hint')?.textContent).toContain('automatycznie');
  });
});
