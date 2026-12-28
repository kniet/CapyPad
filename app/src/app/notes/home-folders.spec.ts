import { folders, listCount, matches, normalize, previewOf, statusOf } from './home-folders';
import { NoteSummary } from './notes.service';

const note = (patch: Partial<NoteSummary>): NoteSummary => ({
  id: 1,
  name: 'Tydzień',
  type: 'SHOPPING',
  shared: false,
  owned: true,
  changed: false,
  people: [],
  itemCount: 0,
  openCount: 0,
  preview: [],
  contents: [],
  ...patch,
});

describe('home folders', () => {
  it('should normalize like the design: case, accents, ł and spaces', () => {
    expect(normalize('  Żółty  Ser ')).toBe('zolty ser');
    expect(normalize('Łódź')).toBe('lodz');
  });

  it('should match by list name or item content, ignoring case and accents', () => {
    const weekend = note({ name: 'Weekend', contents: ['Żółty ser', 'mleko'] });

    expect(matches(weekend, '')).toBe(true);
    expect(matches(weekend, 'week')).toBe(true);
    expect(matches(weekend, 'zolty')).toBe(true);
    expect(matches(weekend, 'chleb')).toBe(false);
  });

  it('should group shopping and trips in that order, leaving out empty groups', () => {
    const shop = note({ id: 1, type: 'SHOPPING' });
    const trip = note({ id: 2, type: 'PACKING', name: 'Mazury' });

    expect(folders([trip, shop], '').map((f) => [f.name, f.notes.length])).toEqual([
      ['Zakupy', 1],
      ['Wyjazdy', 1],
    ]);
    expect(folders([trip, shop], 'mazury').map((f) => f.name)).toEqual(['Wyjazdy']);
    expect(folders([trip, shop], 'nic')).toEqual([]);
  });

  it('should say what is left, all done or empty', () => {
    expect(statusOf(note({ itemCount: 5, openCount: 3 }))).toEqual({
      text: '3 do kupienia',
      open: true,
    });
    expect(statusOf(note({ type: 'PACKING', itemCount: 2, openCount: 2 })).text).toBe(
      '2 do spakowania',
    );
    expect(statusOf(note({ itemCount: 2, openCount: 0 }))).toEqual({
      text: 'Wszystko gotowe',
      open: false,
    });
    expect(statusOf(note({}))).toEqual({ text: 'Pusta', open: false });
  });

  it('should preview the open items after a dot', () => {
    expect(previewOf(note({ openCount: 4, preview: ['mleko', 'ser', 'chleb'] }))).toBe(
      '· mleko, ser, chleb',
    );
    expect(previewOf(note({}))).toBe('');
  });

  it('should count lists in Polish', () => {
    expect(listCount(1)).toBe('1 lista');
    expect(listCount(3)).toBe('3 listy');
    expect(listCount(5)).toBe('5 list');
    expect(listCount(12)).toBe('12 list');
    expect(listCount(22)).toBe('22 listy');
    expect(listCount(0)).toBe('0 list');
  });
});
