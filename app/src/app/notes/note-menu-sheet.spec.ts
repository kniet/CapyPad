import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { NoteMenuSheet } from './note-menu-sheet';
import { Note } from './notes.service';

vi.mock('@capacitor/app', () => ({ App: { addListener: vi.fn(), exitApp: vi.fn() } }));

@Component({
  imports: [NoteMenuSheet],
  template: `<app-note-menu-sheet
    [note]="note()"
    [itemCount]="items()"
    (renamed)="names.push($event)"
    (cleared)="clears = clears + 1"
    (deleted)="deletions = deletions + 1"
    (closed)="closed = closed + 1"
  />`,
})
class Host {
  readonly note = signal<Note>({
    id: 4,
    name: 'Weekend',
    type: 'SHOPPING',
    shared: true,
    owned: true,
  });
  readonly items = signal(3);
  readonly names: string[] = [];
  clears = 0;
  deletions = 0;
  closed = 0;
}

describe('NoteMenuSheet', () => {
  const render = async (owned = true, shared = true) => {
    const fixture = TestBed.createComponent(Host);
    fixture.componentInstance.note.update((note) => ({ ...note, owned, shared }));
    fixture.detectChanges();
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    const button = (label: string) =>
      [...page.querySelectorAll<HTMLButtonElement>('button')].find(
        (b) => b.textContent?.trim() === label,
      );
    const click = async (label: string) => {
      button(label)!.click();
      fixture.detectChanges();
      await fixture.whenStable();
    };
    return { fixture, page, host: fixture.componentInstance, button, click };
  };

  it('should offer renaming and deleting to the owner', async () => {
    const { button } = await render();

    expect(button('Zmień nazwę')).toBeTruthy();
    expect(button('Usuń listę')).toBeTruthy();
  });

  it('should not offer deleting to the partner', async () => {
    const { button } = await render(false);

    expect(button('Zmień nazwę')).toBeTruthy();
    expect(button('Usuń listę')).toBeUndefined();
  });

  it('should send the new name from the field', async () => {
    const { page, host, click, fixture } = await render();

    await click('Zmień nazwę');
    const field = page.querySelector<HTMLInputElement>('input')!;
    expect(field.value).toBe('Weekend');
    field.value = 'Majówka';
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    await click('Zapisz');

    expect(host.names).toEqual(['Majówka']);
  });

  it('should ask before deleting and delete only once confirmed', async () => {
    const { page, host, click } = await render();

    await click('Usuń listę');
    expect(page.querySelector('h2')?.textContent?.trim()).toBe('Usunąć listę?');
    expect(page.textContent).toContain('„Weekend” zniknie u was obojga.');
    expect(host.deletions).toBe(0);

    await click('Usuń listę');
    expect(host.deletions).toBe(1);
  });

  it('should say the items go too when the list is not shared, and step back on Anuluj', async () => {
    const { page, host, click, button } = await render(true, false);

    await click('Usuń listę');
    expect(page.textContent).toContain('„Weekend” zniknie razem z pozycjami.');
    await click('Anuluj');

    expect(button('Zmień nazwę')).toBeTruthy();
    expect(host.deletions).toBe(0);
  });

  it('should let the partner clear the list, only once confirmed', async () => {
    const { page, host, click } = await render(false);

    await click('Wyczyść listę');
    expect(page.textContent).toContain(
      '3 pozycje znikną u was obojga, także odhaczone. Tego nie da się cofnąć.',
    );
    expect(host.clears).toBe(0);

    await click('Wyczyść listę');
    expect(host.clears).toBe(1);
  });

  it('should not offer clearing an empty list', async () => {
    const { fixture, host, button } = await render();
    host.items.set(0);
    fixture.detectChanges();

    expect(button('Wyczyść listę')).toBeUndefined();
  });
});
