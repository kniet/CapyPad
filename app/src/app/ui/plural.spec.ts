import { plural } from './plural';

describe('plural', () => {
  const pozycja = (count: number) => plural(count, 'pozycję', 'pozycje', 'pozycji');

  it('should take the singular for one', () => {
    expect(pozycja(1)).toBe('pozycję');
  });

  it('should take the few form for 2–4 and 22–24, but not for 12–14', () => {
    expect([2, 3, 4, 22, 23, 24, 102].map(pozycja)).toEqual(Array(7).fill('pozycje'));
    expect([12, 13, 14, 112].map(pozycja)).toEqual(Array(4).fill('pozycji'));
  });

  it('should take the many form for 0, 5–21 and 25 up', () => {
    expect([0, 5, 11, 21, 25, 101].map(pozycja)).toEqual(Array(6).fill('pozycji'));
  });
});
