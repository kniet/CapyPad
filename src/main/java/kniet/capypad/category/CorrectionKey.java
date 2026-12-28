package kniet.capypad.category;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import kniet.capypad.note.UserText;

/**
 * The form of an item content a correction is remembered under: its meaningful words ({@link ItemTextNormalizer}) in
 * order, each as its alphabetically first lemma, without diacritics, with "ł" as "l", joined by single spaces. So
 * "Mleka" and "mleko 2 l" share the key of "Mleko", while typos and a changed word order make another key. Content
 * without meaningful words, such as "2 l", falls back to the typed form as {@code N} in the design: lower case,
 * without diacritics, trimmed and with runs of blanks as one space.
 */
final class CorrectionKey {

    /** Longest key stored; the column limit, which an item content fits after normalizing. */
    static final int MAX_LENGTH = 100;

    private static final Pattern BLANKS = Pattern.compile("[\\s\\p{Z}]+");

    private CorrectionKey() {}

    /** The key of {@code content}; empty for blank content. */
    static String of(String content) {
        String trimmed = UserText.trim(content);
        List<Set<String>> words = ItemTextNormalizer.normalize(trimmed);
        String key = words.isEmpty()
                ? BLANKS.matcher(Typos.fold(trimmed)).replaceAll(" ").strip()
                : words.stream()
                        .map(lemmas -> Typos.fold(Collections.min(lemmas)))
                        .collect(Collectors.joining(" "));
        return key.length() > MAX_LENGTH ? key.substring(0, MAX_LENGTH) : key;
    }
}
