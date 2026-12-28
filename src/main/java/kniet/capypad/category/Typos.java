package kniet.capypad.category;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * How many typos a typed word may carry and still match a dictionary word, and how many it does carry. Words are
 * compared without diacritics, so a word typed without Polish letters is not a typo at all.
 */
final class Typos {

    /** Longest word that must match exactly: one typo in four letters already makes another word. */
    static final int EXACT_UP_TO = 4;

    /** Longest word that may carry one typo; a longer one may carry two. */
    static final int ONE_TYPO_UP_TO = 7;

    /** Returned by {@link #distance} for words further apart than the limit it was given. */
    static final int TOO_FAR = Integer.MAX_VALUE;

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    private Typos() {}

    /** The typos allowed in a typed word of {@code length} letters: 0, 1 or 2. */
    static int allowed(int length) {
        if (length <= EXACT_UP_TO) {
            return 0;
        }
        return length <= ONE_TYPO_UP_TO ? 1 : 2;
    }

    /** {@code word} in lower case, without diacritics and with "ł" as "l". */
    static String fold(String word) {
        String text = Normalizer.normalize(word, Normalizer.Form.NFD);
        return MARKS.matcher(text).replaceAll("").toLowerCase(Locale.ROOT).replace('ł', 'l');
    }

    /**
     * The optimal string alignment distance between {@code a} and {@code b}: insertions, deletions, substitutions
     * and swaps of two neighbouring letters each count as one typo. Returns {@link #TOO_FAR} as soon as the distance
     * is known to exceed {@code limit}.
     */
    static int distance(String a, String b, int limit) {
        if (Math.abs(a.length() - b.length()) > limit) {
            return TOO_FAR;
        }
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) {
            d[i][0] = i;
        }
        for (int j = 0; j <= b.length(); j++) {
            d[0][j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            int rowMin = Integer.MAX_VALUE;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                int value = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    value = Math.min(value, d[i - 2][j - 2] + 1);
                }
                d[i][j] = value;
                rowMin = Math.min(rowMin, value);
            }
            if (rowMin > limit) {
                return TOO_FAR;
            }
        }
        int result = d[a.length()][b.length()];
        return result > limit ? TOO_FAR : result;
    }
}
