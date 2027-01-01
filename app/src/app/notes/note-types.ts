import { NoteType } from './notes.service';

/** What the app says about a type of list. */
export interface NoteTypeInfo {
  type: NoteType;
  /** The name in the choice of a type. */
  label: string;
  /** The name of its group on the home screen. */
  folder: string;
  /** What the open items still are, as in "3 do kupienia". */
  open: string;
  /** The last group, of the ticked items. */
  done: string;
  placeholder: string;
  empty: string;
  /**
   * Whether the backend places new items on its own, by the dictionary and the AI model. Elsewhere nothing guesses: the
   * person picks the category above the field, or the type has none.
   */
  guesses: boolean;
}

/** Every type, in the order of the home screen and of the choice of a type. */
export const NOTE_TYPES: readonly NoteTypeInfo[] = [
  {
    type: 'SHOPPING',
    label: 'Zakupy',
    folder: 'Zakupy',
    open: 'do kupienia',
    done: 'W koszyku',
    placeholder: 'Dodaj produkt, np. mleko, chleb',
    empty:
      'Lista jest pusta. Wpisz coś poniżej, a Capypad sam przypisze kategorię. Kilka pozycji rozdziel przecinkami.',
    guesses: true,
  },
  {
    type: 'PACKING',
    label: 'Pakowanie',
    folder: 'Wyjazdy',
    open: 'do spakowania',
    done: 'Spakowane',
    placeholder: 'Dodaj rzecz, np. ładowarka',
    empty:
      'Lista jest pusta. Wpisz coś poniżej, a Capypad sam przypisze kategorię. Kilka pozycji rozdziel przecinkami.',
    guesses: true,
  },
  {
    type: 'TRAVEL',
    label: 'Podróże',
    folder: 'Podróże',
    open: 'do odwiedzenia',
    done: 'Odwiedzone',
    placeholder: 'Dodaj miejsce, np. Lizbona',
    empty: 'Lista jest pusta. Wpisz miejsce poniżej. Kilka pozycji rozdziel przecinkami.',
    guesses: false,
  },
  {
    type: 'ENTERTAINMENT',
    label: 'Rozrywka',
    folder: 'Rozrywka',
    open: 'do nadrobienia',
    done: 'Ukończone',
    placeholder: 'Dodaj tytuł, np. Diuna',
    empty:
      'Lista jest pusta. Wybierz kategorię i wpisz tytuł poniżej. Kilka pozycji rozdziel przecinkami.',
    guesses: false,
  },
  {
    type: 'OTHER',
    label: 'Inne',
    folder: 'Inne',
    open: 'do zrobienia',
    done: 'Zrobione',
    placeholder: 'Dodaj pozycję',
    empty: 'Lista jest pusta. Wpisz coś poniżej. Kilka pozycji rozdziel przecinkami.',
    guesses: false,
  },
];

export function noteTypeInfo(type: NoteType): NoteTypeInfo {
  return NOTE_TYPES.find((info) => info.type === type) ?? NOTE_TYPES[NOTE_TYPES.length - 1];
}
