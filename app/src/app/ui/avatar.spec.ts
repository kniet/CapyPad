import { TestBed } from '@angular/core/testing';
import { Avatar, AvatarKind } from './avatar';

describe('Avatar', () => {
  const render = (kind: AvatarKind, size?: number) => {
    const fixture = TestBed.createComponent(Avatar);
    fixture.componentRef.setInput('kind', kind);
    if (size !== undefined) {
      fixture.componentRef.setInput('size', size);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  it('should draw the fox on its hue', () => {
    const background = render('fox').getAttribute('style') ?? '';

    expect(background).toContain('/avatars/fox.svg');
    expect(background).toContain('oklch(0.86 0.06 85)');
  });

  it('should use the requested size', () => {
    const avatar = render('capy', 36);

    expect(avatar.style.width).toBe('36px');
    expect(avatar.style.height).toBe('36px');
  });

  it('should label the animal', () => {
    const avatar = render('capy');

    expect(avatar.getAttribute('role')).toBe('img');
    expect(avatar.getAttribute('aria-label')).toBe('Kapibara');
  });
});
