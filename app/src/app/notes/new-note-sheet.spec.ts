import { TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { ToastService } from '../ui/toast.service';
import { NewNoteSheet } from './new-note-sheet';
import { Note, NotesService } from './notes.service';

vi.mock('@capacitor/app', () => ({ App: { addListener: vi.fn(), exitApp: vi.fn() } }));

describe('NewNoteSheet', () => {
  const create = vi.fn<(type: string, name: string) => Promise<Note>>();
  const show = vi.fn();
  const created: Note = { id: 9, name: 'Mazury', type: 'PACKING', shared: false, owned: true };

  beforeEach(() => {
    vi.clearAllMocks();
    TestBed.configureTestingModule({
      imports: [NewNoteSheet],
      providers: [
        { provide: NotesService, useValue: { create } },
        { provide: ToastService, useValue: { show } },
      ],
    });
  });

  const render = async () => {
    const fixture = TestBed.createComponent(NewNoteSheet);
    const emitted: Note[] = [];
    let closed = 0;
    fixture.componentInstance.created.subscribe((note) => emitted.push(note));
    fixture.componentInstance.closed.subscribe(() => closed++);
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    const button = (label: string) =>
      [...page.querySelectorAll('button')].find(
        (b) => b.textContent?.trim() === label,
      ) as HTMLButtonElement;
    const settle = async () => {
      fixture.detectChanges();
      await fixture.whenStable();
    };
    return { page, button, settle, emitted, closed: () => closed };
  };

  it('should offer the type, an optional name and cancel', async () => {
    const { page, button, settle, closed } = await render();

    expect(page.querySelector('h2')?.textContent).toBe('Nowa lista');
    expect([...page.querySelectorAll('[role="radio"]')].map((r) => r.textContent?.trim())).toEqual([
      'Zakupy',
      'Pakowanie',
      'Podróże',
      'Rozrywka',
      'Inne',
    ]);
    expect(page.querySelector('input')?.placeholder).toBe('Nazwa (opcjonalnie)');
    button('Anuluj').click();
    await settle();
    expect(closed()).toBe(1);
  });

  it('should create a list of the chosen type with the typed name', async () => {
    create.mockResolvedValue(created);
    const { page, button, settle, emitted } = await render();

    button('Pakowanie').click();
    const input = page.querySelector('input') as HTMLInputElement;
    input.value = 'Mazury';
    input.dispatchEvent(new Event('input'));
    await settle();
    button('Utwórz listę').click();
    await settle();

    expect(create).toHaveBeenCalledWith('PACKING', 'Mazury');
    expect(emitted).toEqual([created]);
  });

  it('should send one request when create is tapped twice', async () => {
    create.mockReturnValue(new Promise(() => undefined));
    const { button, settle } = await render();

    button('Utwórz listę').click();
    button('Utwórz listę').click();
    await settle();

    expect(create).toHaveBeenCalledOnce();
    expect(button('Utwórz listę').disabled).toBe(true);
  });

  it('should say why and keep the typed name when the person has too many lists', async () => {
    const detail = 'Masz już 200 list. Usuń którąś, żeby dodać nową.';
    create.mockRejectedValue(new HttpErrorResponse({ status: 409, error: { detail } }));
    const { page, button, settle, emitted } = await render();
    const input = page.querySelector('input') as HTMLInputElement;
    input.value = 'Mazury';
    input.dispatchEvent(new Event('input'));
    await settle();

    button('Utwórz listę').click();
    await settle();
    await settle();

    expect(show).toHaveBeenCalledWith(detail);
    expect(emitted).toEqual([]);
    expect(input.value).toBe('Mazury');
    expect(button('Utwórz listę').disabled).toBe(false);
  });

  it('should show the backend message and allow another try when creating fails', async () => {
    create.mockRejectedValue(
      new HttpErrorResponse({
        status: 400,
        error: { detail: 'Nazwa może mieć najwyżej 60 znaków.' },
      }),
    );
    const { button, settle, emitted } = await render();

    button('Utwórz listę').click();
    await settle();
    await settle();

    expect(show).toHaveBeenCalledWith('Nazwa może mieć najwyżej 60 znaków.');
    expect(emitted).toEqual([]);
    expect(button('Utwórz listę').disabled).toBe(false);
  });
});
