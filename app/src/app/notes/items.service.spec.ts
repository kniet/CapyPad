import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../environments/environment';
import { OfflineStore } from '../offline/offline-store';
import { ItemsService } from './items.service';

vi.mock('@capacitor/preferences', () => ({
  Preferences: {
    get: () => Promise.resolve({ value: null }),
    set: () => Promise.resolve(),
    remove: () => Promise.resolve(),
  },
}));

describe('ItemsService', () => {
  let items: ItemsService;
  let store: OfflineStore;
  let backend: HttpTestingController;
  const url = `${environment.apiUrl}/api/notes/4/items`;
  const answer = {
    note: { id: 4, name: 'Weekend', type: 'SHOPPING', shared: true, owned: true },
    version: '7-a1',
    people: [{ name: 'Kuba', avatar: 'CAPY', viewer: true, owner: true }],
    categories: [{ id: 'DAIRY', name: 'Nabiał', hue: 235 }],
    groups: [
      {
        category: 'DAIRY',
        items: [
          {
            id: 9,
            content: 'Mleko',
            category: 'DAIRY',
            done: false,
            author: { name: 'Edytka', avatar: 'FOX', viewer: false },
            edited: false,
          },
        ],
      },
    ],
  };

  const later = (version: string, done: boolean) => ({
    ...answer,
    version,
    groups: [{ category: 'DAIRY', items: [{ ...answer.groups[0].items[0], done }] }],
  });
  const stored = () => store.lists().get(4);

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    items = TestBed.inject(ItemsService);
    store = TestBed.inject(OfflineStore);
    await store.open('ola');
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it('should store the loaded list with the avatars in lower case', async () => {
    const loading = items.load(4);
    const request = backend.expectOne({ method: 'GET', url });
    expect(request.request.headers.has('If-None-Match')).toBe(false);
    request.flush(answer);

    expect(await loading).toBe(true);
    expect(stored()?.people[0].avatar).toBe('capy');
    expect(stored()?.groups[0].items[0].author?.avatar).toBe('fox');
    expect(stored()?.version).toBe('7-a1');
  });

  const loadFirst = async () => {
    const loading = items.load(4);
    backend.expectOne({ method: 'GET', url }).flush(answer);
    await loading;
  };

  it('should send the stored version and keep the list when nothing changed', async () => {
    await loadFirst();
    const before = stored();

    const loading = items.load(4);
    const request = backend.expectOne({ method: 'GET', url });
    expect(request.request.headers.get('If-None-Match')).toBe('"7-a1"');
    request.flush(null, { status: 304, statusText: 'Not Modified' });

    expect(await loading).toBe(true);
    expect(stored()).toBe(before);
  });

  it('should drop a list loaded while a change of mine was on its way', async () => {
    await loadFirst();

    const loading = items.load(4);
    const ticking = items.setDone(4, 9, true);
    const get = backend.expectOne({ method: 'GET', url });
    backend.expectOne({ method: 'PATCH', url: `${url}/9` }).flush(later('8-a1', true));
    await ticking;
    get.flush(later('7-a1', false));

    expect(await loading).toBe(false);
    expect(stored()?.version).toBe('8-a1');
  });

  it('should drop a list loaded before an answer to a change of mine came back', async () => {
    await loadFirst();

    const ticking = items.setDone(4, 9, true);
    const loading = items.load(4);
    backend.expectOne({ method: 'GET', url }).flush(later('7-a1', false));
    expect(await loading).toBe(false);
    backend.expectOne({ method: 'PATCH', url: `${url}/9` }).flush(later('8-a1', true));
    await ticking;

    expect(stored()?.groups[0].items[0].done).toBe(true);
  });

  it('should drop an answer of mine older than the one already stored', async () => {
    await loadFirst();

    const first = items.setDone(4, 9, false);
    const second = items.setDone(4, 9, true);
    const requests = backend.match({ method: 'PATCH', url: `${url}/9` });
    requests[1].flush(later('9-a1', true));
    await second;
    requests[0].flush(later('8-a1', false));
    await first;

    expect(stored()?.version).toBe('9-a1');
  });

  it('should take a lower version from a fresh load, as after the backend was restored', async () => {
    await loadFirst();

    const loading = items.load(4);
    backend.expectOne({ method: 'GET', url }).flush(later('2-a1', true));

    expect(await loading).toBe(true);
    expect(stored()?.version).toBe('2-a1');
  });

  it('should forget a list that is gone', async () => {
    await loadFirst();

    const loading = items.load(4);
    backend.expectOne({ method: 'GET', url }).flush(null, { status: 404, statusText: 'Not Found' });

    await expect(loading).rejects.toMatchObject({ status: 404 });
    expect(stored()).toBeUndefined();
  });

  it('should forget a list the partner left by unsharing it', async () => {
    await loadFirst();

    const sharing = items.share(4, false);
    backend
      .expectOne({ method: 'PUT', url: `${environment.apiUrl}/api/notes/4/sharing` })
      .flush({ ...answer.note, shared: false, owned: false });
    await sharing;

    expect(stored()).toBeUndefined();
  });

  it('should tick an item off with a patch', async () => {
    const ticking = items.setDone(4, 9, true);
    const request = backend.expectOne({ method: 'PATCH', url: `${url}/9` });
    expect(request.request.body).toEqual({ done: true });
    request.flush(answer);

    expect((await ticking).note.id).toBe(4);
  });

  it('should switch sharing with a put', async () => {
    const sharing = items.share(4, false);
    const request = backend.expectOne({
      method: 'PUT',
      url: `${environment.apiUrl}/api/notes/4/sharing`,
    });
    expect(request.request.body).toEqual({ shared: false });
    request.flush({ ...answer.note, shared: false });

    expect((await sharing).shared).toBe(false);
  });

  it('should add the lines with the switches and map the list', async () => {
    const adding = items.add(4, ['Mleko', 'Chleb'], { merge: true, autoCategories: false });
    const request = backend.expectOne({ method: 'POST', url });
    expect(request.request.body).toEqual({
      content: 'Mleko\nChleb',
      merge: true,
      autoCategories: false,
    });
    request.flush({
      items: answer,
      added: [9],
      merged: [{ id: 3, content: 'Jajka', restored: true }],
    });

    const result = await adding;

    expect(result.added).toEqual([9]);
    expect(result.merged[0].restored).toBe(true);
    expect(result.items.people[0].avatar).toBe('capy');
  });

  it('should preview one line', async () => {
    const previewing = items.preview(4, 'jaj ko');
    // The whole address: what is typed must not be in it.
    const request = backend.expectOne({ method: 'POST', url: `${url}/preview` });
    expect(request.request.urlWithParams).toBe(`${url}/preview`);
    expect(request.request.body).toEqual({ content: 'jaj ko' });
    request.flush({ category: 'DAIRY', duplicate: null });

    expect(await previewing).toEqual({ category: 'DAIRY', duplicate: null });
  });

  it('should delete an item and bring it back', async () => {
    const removing = items.remove(4, 9);
    backend.expectOne({ method: 'DELETE', url: `${url}/9` }).flush(answer);
    expect((await removing).version).toBe('7-a1');

    const restoring = items.restore(4, { content: 'Mleko', category: 'DAIRY', done: true });
    const request = backend.expectOne({ method: 'POST', url: `${url}/restore` });
    expect(request.request.body).toEqual({ content: 'Mleko', category: 'DAIRY', done: true });
    request.flush(answer);
    expect((await restoring).groups[0].items[0].author?.avatar).toBe('fox');
  });

  it('should edit the content and the category with a patch', async () => {
    const editing = items.edit(4, 9, 'Mleko owsiane', 'DRINKS');
    const request = backend.expectOne({ method: 'PATCH', url: `${url}/9` });
    expect(request.request.body).toEqual({ content: 'Mleko owsiane', category: 'DRINKS' });
    request.flush(answer);

    expect((await editing).groups[0].items[0].author?.avatar).toBe('fox');
  });

  it('should clear the list with a delete of its items', async () => {
    const clearing = items.clear(4);
    backend.expectOne({ method: 'DELETE', url }).flush({ ...answer, groups: [] });

    expect((await clearing).groups).toEqual([]);
  });
});
