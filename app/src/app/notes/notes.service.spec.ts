import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../environments/environment';
import { OfflineStore } from '../offline/offline-store';
import { NoteItems } from './items.service';
import { NotesService } from './notes.service';

vi.mock('@capacitor/preferences', () => ({
  Preferences: {
    get: () => Promise.resolve({ value: null }),
    set: () => Promise.resolve(),
    remove: () => Promise.resolve(),
  },
}));

describe('NotesService', () => {
  let notes: NotesService;
  let backend: HttpTestingController;
  const url = `${environment.apiUrl}/api/notes`;

  let store: OfflineStore;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    notes = TestBed.inject(NotesService);
    backend = TestBed.inject(HttpTestingController);
    store = TestBed.inject(OfflineStore);
    await store.open('ola');
  });

  afterEach(() => backend.verify());

  it('should load the summaries with the avatars in lower case', async () => {
    const loading = notes.load();
    backend.expectOne({ method: 'GET', url }).flush([
      {
        id: 7,
        name: 'Weekend',
        type: 'SHOPPING',
        shared: true,
        owned: true,
        changed: true,
        people: [
          { name: 'Kuba', avatar: 'CAPY', viewer: true },
          { name: 'Edytka', avatar: 'FOX', viewer: false },
        ],
        itemCount: 2,
        openCount: 1,
        preview: ['mleko'],
        contents: ['mleko', 'chleb'],
      },
    ]);
    await loading;

    const [first] = notes.summaries() ?? [];
    expect(first.name).toBe('Weekend');
    expect(first.people.map((p) => p.avatar)).toEqual(['capy', 'fox']);
    expect(first.contents).toEqual(['mleko', 'chleb']);
  });

  const row = (id: number, patch: object = {}) => ({
    id,
    name: `Lista ${id}`,
    type: 'SHOPPING',
    shared: true,
    owned: true,
    changed: false,
    people: [],
    itemCount: 2,
    openCount: 2,
    preview: ['Mleko', 'Ser'],
    contents: ['Mleko', 'Ser'],
    ...patch,
  });
  const list = (id: number): NoteItems => ({
    note: { id, name: `Lista ${id}`, type: 'SHOPPING', shared: true, owned: true },
    version: '1-a',
    people: [],
    categories: [],
    groups: [
      {
        category: 'DAIRY',
        items: ['Mleko', 'Ser'].map((content, index) => ({
          id: id * 10 + index,
          content,
          category: 'DAIRY',
          done: false,
          author: null,
          edited: false,
        })),
      },
    ],
  });
  const loadRows = async (...rows: object[]) => {
    const loading = notes.load();
    backend.expectOne({ method: 'GET', url }).flush(rows);
    return loading;
  };

  it('should count the unsent ticks in, on the rows of their lists only', async () => {
    await loadRows(row(1), row(2));
    store.putAnswer(list(1));
    store.putAnswer(list(2));

    store.tick({ noteId: 1, itemId: 10, done: true });

    expect(notes.summaries()?.map((summary) => summary.openCount)).toEqual([1, 2]);
    expect(notes.summaries()?.[0].preview).toEqual(['Ser']);
  });

  it('should forget the lists that are no longer among the summaries, with their ticks', async () => {
    await loadRows(row(1), row(2));
    store.putAnswer(list(1));
    store.putAnswer(list(2));
    store.tick({ noteId: 2, itemId: 20, done: true });

    await loadRows(row(1));

    expect([...store.lists().keys()]).toEqual([1]);
    expect(store.unsent().size).toBe(0);
  });

  it('should drop summaries asked for before a list was created', async () => {
    const loading = notes.load();
    const creating = notes.create('SHOPPING', 'Nowa');
    const request = backend.expectOne({ method: 'GET', url });
    backend.expectOne({ method: 'POST', url }).flush(row(3));
    await creating;
    store.putAnswer(list(3));
    request.flush([]);

    expect(await loading).toBeNull();
    expect(store.lists().has(3)).toBe(true);
  });

  it('should clear the change badge once the list is visited', async () => {
    await loadRows(row(1, { changed: true }));

    const visiting = notes.visit(1);
    backend.expectOne(`${url}/1/visits`).flush(null, { status: 204, statusText: 'No Content' });
    await visiting;

    expect(notes.summaries()?.[0].changed).toBe(false);
  });

  it('should create a list with a trimmed name or none at all', async () => {
    const creating = notes.create('PACKING', '   ');
    const request = backend.expectOne({ method: 'POST', url });
    expect(request.request.body).toEqual({ type: 'PACKING', name: '' });
    request.flush({ id: 3, name: 'Nowy wyjazd', type: 'PACKING', shared: false, owned: true });

    expect((await creating).name).toBe('Nowy wyjazd');
  });

  it('should record the visit', async () => {
    const visiting = notes.visit(3);
    backend
      .expectOne({ method: 'POST', url: `${url}/3/visits` })
      .flush(null, { status: 204, statusText: 'No Content' });
    await visiting;
  });

  it('should rename a list with a trimmed name and delete it', async () => {
    const renaming = notes.rename(3, '  Mazury 2  ');
    const request = backend.expectOne({ method: 'PATCH', url: `${url}/3` });
    expect(request.request.body).toEqual({ name: 'Mazury 2' });
    request.flush({ id: 3, name: 'Mazury 2', type: 'PACKING', shared: false, owned: true });
    expect((await renaming).name).toBe('Mazury 2');

    const deleting = notes.remove(3);
    backend
      .expectOne({ method: 'DELETE', url: `${url}/3` })
      .flush(null, { status: 204, statusText: 'No Content' });
    await deleting;
  });
});
