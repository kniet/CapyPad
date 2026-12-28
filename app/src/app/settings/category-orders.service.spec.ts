import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../environments/environment';
import { OfflineStore } from '../offline/offline-store';
import { CategoryOrdersService, moved } from './category-orders.service';

vi.mock('@capacitor/preferences', () => ({
  Preferences: {
    get: () => Promise.resolve({ value: null }),
    set: () => Promise.resolve(),
    remove: () => Promise.resolve(),
  },
}));

describe('CategoryOrdersService', () => {
  let orders: CategoryOrdersService;
  let backend: HttpTestingController;
  const url = `${environment.apiUrl}/api/category-orders`;
  const dairy = { id: 'DAIRY', name: 'Nabiał', hue: 235 };
  const other = { id: 'OTHER', name: 'Inne', hue: null };

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    orders = TestBed.inject(CategoryOrdersService);
    backend = TestBed.inject(HttpTestingController);
    await TestBed.inject(OfflineStore).open('ola');
  });

  afterEach(() => backend.verify());

  it('should load the orders of both types with their counts', async () => {
    const loading = orders.load();
    backend
      .expectOne({ method: 'GET', url })
      .flush([{ type: 'SHOPPING', categories: [dairy, other], counts: { DAIRY: 3, OTHER: 0 } }]);

    await loading;

    expect(orders.orders()).toEqual([
      { type: 'SHOPPING', categories: [dairy, other], counts: { DAIRY: 3, OTHER: 0 } },
    ]);
  });

  it('should save the whole order of a type by category ids', async () => {
    const loading = orders.load();
    backend.expectOne({ method: 'GET', url }).flush([
      { type: 'SHOPPING', categories: [dairy, other], counts: {} },
      { type: 'PACKING', categories: [other], counts: {} },
    ]);
    await loading;

    const saving = orders.save('SHOPPING', [other, dairy]);
    const request = backend.expectOne({ method: 'PUT', url });
    expect(request.request.body).toEqual({ type: 'SHOPPING', categories: ['OTHER', 'DAIRY'] });
    request.flush({ type: 'SHOPPING', categories: [other, dairy], counts: { DAIRY: 3, OTHER: 0 } });

    await saving;

    expect(orders.orders()?.map((order) => order.categories)).toEqual([[other, dairy], [other]]);
  });

  describe('moved', () => {
    const order = ['a', 'b', 'c'];

    it('should swap a category with its neighbour', () => {
      expect(moved(order, 1, -1)).toEqual(['b', 'a', 'c']);
      expect(moved(order, 1, 1)).toEqual(['a', 'c', 'b']);
      expect(order).toEqual(['a', 'b', 'c']);
    });

    it('should give nothing when the category is already at the edge', () => {
      expect(moved(order, 0, -1)).toBeNull();
      expect(moved(order, 2, 1)).toBeNull();
    });
  });
});
