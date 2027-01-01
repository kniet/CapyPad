import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Category, Item } from './items.service';
import { ItemEdit, ItemSheet } from './item-sheet';

vi.mock('@capacitor/app', () => ({ App: { addListener: vi.fn(), exitApp: vi.fn() } }));

const categories: Category[] = [
  { id: 'DAIRY', name: 'Nabiał', hue: 235 },
  { id: 'DRINKS', name: 'Napoje', hue: 200 },
  { id: 'OTHER', name: 'Inne', hue: null },
];

@Component({
  imports: [ItemSheet],
  template: `<app-item-sheet
    [item]="item"
    [categories]="categories()"
    [busy]="busy()"
    (edited)="edits.push($event)"
    (closed)="closed = closed + 1"
  />`,
})
class Host {
  readonly item: Item = {
    id: 1,
    content: 'Mleko',
    category: 'DAIRY',
    done: false,
    author: null,
    edited: false,
  };
  readonly categories = signal(categories);
  readonly busy = signal(false);
  readonly edits: ItemEdit[] = [];
  closed = 0;
}

describe('ItemSheet', () => {
  const render = async () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    const host = fixture.componentInstance;
    const row = (name: string) =>
      [...page.querySelectorAll<HTMLButtonElement>('.pick')].find((button) =>
        button.textContent?.includes(name),
      )!;
    const type = async (text: string) => {
      const field = page.querySelector<HTMLInputElement>('input')!;
      field.value = text;
      field.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      await fixture.whenStable();
    };
    return { fixture, page, host, row, type };
  };

  it('should show the item, the subtitle of the design and the categories with a tick', async () => {
    const { page } = await render();

    expect(page.querySelector('h2')?.textContent?.trim()).toBe('Mleko');
    expect(page.textContent).toContain('Przenieś do innej kategorii. Zapamiętam to na przyszłość.');
    expect([...page.querySelectorAll('.pick .name')].map((name) => name.textContent)).toEqual([
      'Nabiał',
      'Napoje',
      'Inne',
    ]);
    expect([...page.querySelectorAll('.pick .mark')].map((mark) => mark.textContent)).toEqual([
      '✓',
      '',
      '',
    ]);
    expect(page.textContent).not.toContain('Usuń z listy');
  });

  it('should send the picked category with the content in the field', async () => {
    const { host, row, type } = await render();

    await type('Mleko owsiane');
    row('Napoje').click();

    expect(host.edits).toEqual([{ content: 'Mleko owsiane', category: 'DRINKS' }]);
  });

  it('should only close when the current category is picked and nothing was typed', async () => {
    const { host, row } = await render();

    row('Nabiał').click();

    expect(host.edits).toEqual([]);
    expect(host.closed).toBe(1);
  });

  it('should save a changed content under the current category', async () => {
    const { page, host, type } = await render();
    const save = page.querySelector<HTMLButtonElement>('.save')!;
    expect(save.disabled).toBe(true);

    await type('Mleko 2%');
    expect(save.disabled).toBe(false);
    save.click();

    expect(host.edits).toEqual([{ content: 'Mleko 2%', category: 'DAIRY' }]);
  });

  it('should send nothing while a change is on its way', async () => {
    const { fixture, host, row } = await render();
    host.busy.set(true);
    fixture.detectChanges();

    row('Napoje').click();

    expect(host.edits).toEqual([]);
  });

  it('should offer only the field when the list has no categories', async () => {
    const { fixture, page, host } = await render();
    host.categories.set([{ id: 'OTHER', name: 'Inne', hue: null }]);
    fixture.detectChanges();

    expect(page.querySelector('.pick')).toBeNull();
    expect(page.textContent).not.toContain('Przenieś do innej kategorii');
    expect(page.querySelector('input')).toBeTruthy();
  });
});
