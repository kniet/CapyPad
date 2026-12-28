import { capitalized, lastFragment, splitDraft } from './draft';

describe('draft', () => {
  it('should split at commas and line breaks and capitalize each item', () => {
    expect(splitDraft('mleko, chleb\n jajka ,,\n')).toEqual(['Mleko', 'Chleb', 'Jajka']);
  });

  it('should keep a comma between digits inside the item', () => {
    expect(splitDraft('mleko 3,2%, ser 0,5 kg')).toEqual(['Mleko 3,2%', 'Ser 0,5 kg']);
    expect(splitDraft('jajka,2 bułki')).toEqual(['Jajka', '2 bułki']);
  });

  it('should give nothing for a blank draft', () => {
    expect(splitDraft(' , \n ')).toEqual([]);
  });

  it('should take the last fragment as typed', () => {
    expect(lastFragment('mleko, jaj')).toBe('jaj');
    expect(lastFragment('mleko,\nser 3,2')).toBe('ser 3,2');
    expect(lastFragment('mleko, ')).toBe('');
  });

  it('should capitalize only the first letter', () => {
    expect(capitalized('żółty ser')).toBe('Żółty ser');
    expect(capitalized('')).toBe('');
  });
});
