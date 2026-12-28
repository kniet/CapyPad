package kniet.capypad.note;

/**
 * Rules for short text a person types: trimming that also removes no-break spaces, and detection of characters that
 * must not be stored. Shared by note names and item contents, so both follow one rule.
 */
public final class UserText {

    private static final int ZERO_WIDTH_NON_JOINER = 0x200C;
    private static final int ZERO_WIDTH_JOINER = 0x200D;

    private UserText() {}

    /**
     * The text without leading and trailing blanks, including the no-break spaces that {@link String#strip()} keeps;
     * {@code null} gives an empty string.
     */
    public static String trim(String raw) {
        if (raw == null) {
            return "";
        }
        int start = 0;
        int end = raw.length();
        while (start < end && isBlank(raw.codePointAt(start))) {
            start += Character.charCount(raw.codePointAt(start));
        }
        while (end > start && isBlank(raw.codePointBefore(end))) {
            end -= Character.charCount(raw.codePointBefore(end));
        }
        return raw.substring(start, end);
    }

    private static boolean isBlank(int codePoint) {
        return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint);
    }

    /**
     * Whether the text holds a control or an invisible format character (zero-width space, bidi override…). Such
     * text is refused: Postgres cannot store NUL in a text column, and format characters can make text look blank or
     * display differently from what is stored. The zero-width (non-)joiner stays allowed, because emoji sequences
     * depend on it.
     */
    public static boolean containsControlCharacter(String text) {
        return text.codePoints()
                .anyMatch(codePoint -> Character.isISOControl(codePoint)
                        || (Character.getType(codePoint) == Character.FORMAT
                                && codePoint != ZERO_WIDTH_NON_JOINER
                                && codePoint != ZERO_WIDTH_JOINER));
    }
}
