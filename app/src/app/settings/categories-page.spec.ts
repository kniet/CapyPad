import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { ConnectionService } from '../offline/connection.service';
import { UpNavigation } from '../ui/up-navigation';
import { ToastService } from '../ui/toast.service';
import { CategoriesPage } from './categories-page';
import { CategoryOrder, CategoryOrdersService } from './category-orders.service';

describe('CategoriesPage', () => {
  const produce = { id: 'PRODUCE', name: 'Warzywa i owoce', hue: 145 };
  const dairy = { id: 'DAIRY', name: 'Nabiał', hue: 235 };
  const other = { id: 'OTHER', name: 'Inne', hue: null };
  const documents = { id: 'DOCUMENTS', name: 'Dokumenty', hue: 60 };
  const shopping: CategoryOrder = {
    type: 'SHOPPING',
    categories: [produce, dairy, other],
    counts: { PRODUCE: 0, DAIRY: 3, OTHER: 1 },
  };
  const packing: CategoryOrder = {
    type: 'PACKING',
    categories: [documents, other],
    counts: { DOCUMENTS: 2, OTHER: 0 },
  };
  const stored = signal<CategoryOrder[] | null>(null);
  const orders = {
    orders: stored,
    load: vi.fn(() => {
      stored.set([shopping, packing]);
      return Promise.resolve();
    }),
    save: vi.fn<CategoryOrdersService['save']>(),
  };
  const navigateByUrl = vi.fn(() => Promise.resolve(true));
  const up = vi.fn();
  const show = vi.fn();

  beforeEach(() => {
    vi.clearAllMocks();
    stored.set(null);
    document.documentElement.dataset['platform'] = 'ios';
    TestBed.configureTestingModule({
      imports: [CategoriesPage],
      providers: [
        { provide: CategoryOrdersService, useValue: orders },
        { provide: Router, useValue: { navigateByUrl } },
        { provide: UpNavigation, useValue: { up } },
        { provide: ToastService, useValue: { show } },
      ],
    });
  });

  const render = async () => {
    const fixture = TestBed.createComponent(CategoriesPage);
    await fixture.whenStable();
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    const text = () => page.textContent?.replace(/\s+/g, ' ') ?? '';
    const names = () => [...page.querySelectorAll('.name')].map((n) => n.textContent?.trim());
    const button = (label: string) =>
      [...page.querySelectorAll('button')].find(
        (b) => b.textContent?.trim() === label || b.getAttribute('aria-label') === label,
      ) as HTMLButtonElement | undefined;
    const settle = async () => {
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    };
    return { page, text, names, button, settle };
  };

  it('should draw the header with the way back to the settings', async () => {
    const { page, button, settle } = await render();

    expect(page.querySelector('h1')?.textContent?.trim()).toBe('Kategorie');
    expect(button('Wstecz')?.textContent).toContain('Ustawienia');
    button('Wstecz')?.click();
    await settle();

    expect(up).toHaveBeenCalledWith('/settings');
  });

  it('should list the shopping categories with dots, counts and the help', async () => {
    const { page, text, names } = await render();

    expect(names()).toEqual(['Warzywa i owoce', 'Nabiał', 'Inne']);
    expect([...page.querySelectorAll('.count')].map((c) => c.textContent?.trim())).toEqual([
      '0',
      '3',
      '1',
    ]);
    expect((page.querySelector('.dot') as HTMLElement).style.background).toContain('oklch');
    expect(text()).toContain('Kolejność tutaj to kolejność grup na liście.');
    expect(text()).not.toContain('Usunięcie');
    expect(page.querySelector('input')).toBeNull();
    expect(text()).not.toContain('✕');
  });

  it('should dim the arrows at the edges', async () => {
    const { button } = await render();

    expect(button('Przesuń „Warzywa i owoce” wyżej')?.disabled).toBe(true);
    expect(button('Przesuń „Warzywa i owoce” niżej')?.disabled).toBe(false);
    expect(button('Przesuń „Inne” niżej')?.disabled).toBe(true);
  });

  it('should switch to the packing categories', async () => {
    const { button, names, settle } = await render();

    button('Pakowanie')?.click();
    await settle();

    expect(names()).toEqual(['Dokumenty', 'Inne']);
  });

  it('should move a category at once and save the whole order', async () => {
    let answer!: () => void;
    orders.save.mockReturnValue(new Promise((resolve) => (answer = resolve)));
    const { button, names, settle } = await render();

    button('Przesuń „Nabiał” wyżej')?.click();
    await settle();

    expect(names()).toEqual(['Nabiał', 'Warzywa i owoce', 'Inne']);
    expect(orders.save).toHaveBeenCalledWith('SHOPPING', [dairy, produce, other]);
    expect(button('Przesuń „Inne” wyżej')?.disabled).toBe(true);

    stored.set([{ ...shopping, categories: [dairy, produce, other] }, packing]);
    answer();
    await settle();

    expect(button('Przesuń „Inne” wyżej')?.disabled).toBe(false);
  });

  it('should put the order back and say why when saving fails', async () => {
    orders.save.mockRejectedValue(
      new HttpErrorResponse({ status: 400, error: { detail: 'Ułóż wszystkie kategorie.' } }),
    );
    const { button, names, settle } = await render();

    button('Przesuń „Nabiał” niżej')?.click();
    await settle();

    expect(names()).toEqual(['Warzywa i owoce', 'Nabiał', 'Inne']);
    expect(show).toHaveBeenCalledWith('Ułóż wszystkie kategorie.');
  });

  it('should say so when the categories do not load', async () => {
    orders.load.mockRejectedValueOnce(new HttpErrorResponse({ status: 500 }));
    await render();

    expect(show).toHaveBeenCalledOnce();
  });

  it('should show the stored order without network, locked, and load again once it is back', async () => {
    const connection = TestBed.inject(ConnectionService);
    connection.lost(Date.now());
    stored.set([shopping, packing]);
    const { page, names, button, settle } = await render();

    expect(names()).toEqual(['Warzywa i owoce', 'Nabiał', 'Inne']);
    expect(page.querySelector('app-offline-bar')?.textContent).toContain('Brak połączenia');
    expect(button('Przesuń „Nabiał” wyżej')?.disabled).toBe(true);
    expect(orders.load).not.toHaveBeenCalled();

    connection.reached();
    await settle();

    expect(orders.load).toHaveBeenCalledOnce();
    expect(button('Przesuń „Nabiał” wyżej')?.disabled).toBe(false);
  });
});
