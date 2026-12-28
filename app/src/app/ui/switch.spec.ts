import { TestBed } from '@angular/core/testing';
import { Switch } from './switch';

describe('Switch', () => {
  const render = (checked: boolean) => {
    const fixture = TestBed.createComponent(Switch);
    fixture.componentRef.setInput('checked', checked);
    fixture.componentRef.setInput('label', 'Współdziel');
    fixture.detectChanges();
    const button = (fixture.nativeElement as HTMLElement).querySelector('button')!;
    return { fixture, button };
  };

  it('should show its state as a switch', () => {
    const { button } = render(true);

    expect(button.getAttribute('role')).toBe('switch');
    expect(button.getAttribute('aria-checked')).toBe('true');
    expect(button.getAttribute('aria-label')).toBe('Współdziel');
    expect(button.classList).toContain('on');
  });

  it('should ask for the other state without flipping itself', () => {
    const { fixture, button } = render(false);
    const asked: boolean[] = [];
    fixture.componentInstance.toggled.subscribe((value) => asked.push(value));

    button.click();
    fixture.detectChanges();

    expect(asked).toEqual([true]);
    expect(button.getAttribute('aria-checked')).toBe('false');
  });
});
