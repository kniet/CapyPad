/** A line break, or a comma unless it sits between two digits, as in "3,2 kg". */
const SEPARATOR = /\r?\n|(?<!\d),|,(?!\d)/;

/** The text with its first letter in upper case, as `add` in the design stores items. */
export function capitalized(text: string): string {
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/** The items of what the person typed: split at commas and line breaks, trimmed, blank ones dropped, capitalized. */
export function splitDraft(draft: string): string[] {
  return draft
    .split(SEPARATOR)
    .map((part) => part.trim())
    .filter((part) => part.length > 0)
    .map(capitalized);
}

/** The fragment being typed, after the last separator, trimmed: what the hint above the field is about. */
export function lastFragment(draft: string): string {
  return (draft.split(SEPARATOR).pop() ?? '').trim();
}
