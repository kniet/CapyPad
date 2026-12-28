/**
 * The Polish form of a noun after a number: `one` for 1, `few` for 2–4, 22–24, 32–34 and so on (but not 12–14),
 * `many` for everything else, as in "1 pozycję", "3 pozycje", "5 pozycji".
 */
export function plural(count: number, one: string, few: string, many: string): string {
  if (count === 1) {
    return one;
  }
  const lastDigit = count % 10;
  const lastTwo = count % 100;
  return lastDigit >= 2 && lastDigit <= 4 && (lastTwo < 12 || lastTwo > 14) ? few : many;
}
