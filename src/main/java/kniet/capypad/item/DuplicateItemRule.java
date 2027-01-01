package kniet.capypad.item;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kniet.capypad.category.ItemTextNormalizer;

/**
 * Decides whether the content of a new item repeats another item's content. Two contents repeat when they have the
 * same non-empty sequence of meaningful words, each pair of words sharing a lemma (compared without Polish letters, so "mydlo" repeats "mydło"), and their numbers do not
 * contradict each other. The result only drives a signal; the typed content is never changed.
 */
public final class DuplicateItemRule {

    /** A run of digits with an optional decimal part after a comma or a dot, as in "2", "3,2" or "2.50". */
    private static final Pattern NUMBER = Pattern.compile("[0-9]+(?:[.,][0-9]+)?");

    private DuplicateItemRule() {}

    /**
     * Returns whether {@code a} and {@code b} name the same thing. The relation is symmetric. Content made only of
     * numbers and units, such as "2 l", has no meaningful words and repeats nothing.
     */
    public static boolean isRepeat(String a, String b) {
        return Signature.of(a).repeats(Signature.of(b));
    }

    /**
     * The pre-normalized form of one item's content, so that a list of existing items can be normalized once and
     * compared against many new lines with the same rule as {@link #isRepeat(String, String)}.
     */
    public static final class Signature {

        private final List<Set<String>> words;

        /** The numbers of the content as values in ascending order, so equal lists mean equal multisets. */
        private final List<BigDecimal> numbers;

        private Signature(List<Set<String>> words, List<BigDecimal> numbers) {
            this.words = words;
            this.numbers = numbers;
        }

        /** Normalizes {@code content} into its words and numbers. */
        public static Signature of(String content) {
            Objects.requireNonNull(content, "content");
            return new Signature(ItemTextNormalizer.normalizeFolded(content), numbersOf(content));
        }

        /**
         * The content as one word, its text in any case and spacing, so only the same text repeats it. For lists
         * whose items do not name things ({@link kniet.capypad.note.NoteType#namesThings}).
         */
        public static Signature ofText(String content) {
            Objects.requireNonNull(content, "content");
            String text = Normalizer.normalize(content, Normalizer.Form.NFKC)
                    .strip()
                    .replaceAll("\\s+", " ")
                    .toLowerCase(Locale.ROOT);
            return new Signature(text.isEmpty() ? List.of() : List.of(Set.of(text)), List.of());
        }

        /** Returns whether this content and {@code other} name the same thing; symmetric. */
        public boolean repeats(Signature other) {
            Objects.requireNonNull(other, "other");
            return sameWords(other) && !contradictingNumbers(other);
        }

        private boolean sameWords(Signature other) {
            if (words.isEmpty() || words.size() != other.words.size()) {
                return false;
            }
            for (int i = 0; i < words.size(); i++) {
                if (Collections.disjoint(words.get(i), other.words.get(i))) {
                    return false;
                }
            }
            return true;
        }

        /** Numbers decide only when both sides carry some; one-sided numbers leave the decision to the words. */
        private boolean contradictingNumbers(Signature other) {
            return !numbers.isEmpty() && !other.numbers.isEmpty() && !numbers.equals(other.numbers);
        }

        private static List<BigDecimal> numbersOf(String content) {
            String text = Normalizer.normalize(content, Normalizer.Form.NFKC);
            List<BigDecimal> found = new ArrayList<>();
            Matcher matcher = NUMBER.matcher(text);
            while (matcher.find()) {
                // stripTrailingZeros makes "2,50" and "2.5" equal under equals(), not only under compareTo().
                found.add(new BigDecimal(matcher.group().replace(',', '.')).stripTrailingZeros());
            }
            Collections.sort(found);
            return List.copyOf(found);
        }
    }
}
