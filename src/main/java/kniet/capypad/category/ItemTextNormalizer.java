package kniet.capypad.category;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import morfologik.stemming.WordData;
import morfologik.stemming.polish.PolishStemmer;

/**
 * Reduces short Polish item content to its sequence of meaningful words, each as the set of its possible lemmas.
 * This is the shared basis for matching an item against the category dictionary and for detecting repeated
 * items. The typed content itself is never changed; the result is used for matching only.
 */
public final class ItemTextNormalizer {

    /** Anything that is neither a letter, a digit nor a hyphen separates words; "coca-cola" stays one word. */
    private static final Pattern WORD_SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}-]+");

    private static final Pattern EDGE_HYPHENS = Pattern.compile("^-+|-+$");

    private static final Pattern DIGIT = Pattern.compile("\\p{N}");

    /** Unit words that carry a quantity rather than the item, as in "2 l" or "3 szt". */
    private static final Set<String> UNIT_WORDS = Set.of("l", "ml", "g", "dag", "kg", "szt", "op", "opak", "x");

    /** The Morfologik tag prefix of nouns, which are preferred over other readings of the same word. */
    private static final String NOUN_TAG = "subst";

    private static final Pattern TAG_SEPARATOR = Pattern.compile("[+|]");

    private ItemTextNormalizer() {}

    /**
     * Returns the meaningful words of {@code content} in order, each as its set of lemmas. The content is brought to
     * NFKC form and lower case, split into words, and stripped of words containing a digit and of unit words. Each
     * remaining word maps to its noun lemmas when Morfologik knows any, otherwise to all its lemmas, and to the word
     * itself when the dictionary does not know it. An empty list means the content has no meaningful words.
     */
    public static List<Set<String>> normalize(String content) {
        return words(content).stream().map(Word::lemmas).toList();
    }

    /**
     * Like {@link #normalize}, with every lemma in lower case without diacritics and with "ł" as "l", so a word typed
     * without Polish letters ("mydlo") shares a lemma with the same word typed with them ("mydło").
     */
    public static List<Set<String>> normalizeFolded(String content) {
        return words(content).stream()
                .map(word -> word.lemmas().stream().map(Typos::fold).collect(Collectors.toUnmodifiableSet()))
                .toList();
    }

    /**
     * A meaningful word: its lemmas, as {@link #normalize} gives them, and whether the dictionary knows it. A known
     * word is a word of its own, not a misspelling of another: "paprykarz" is not "papryka" with two typos.
     */
    record Word(Set<String> lemmas, boolean known) {}

    /** The meaningful words of {@code content} as {@link #normalize} finds them, each with whether it is known. */
    static List<Word> words(String content) {
        Objects.requireNonNull(content, "content");
        String text = Normalizer.normalize(content, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        // PolishStemmer is not thread-safe; a new instance is cheap because the dictionary itself is shared.
        PolishStemmer stemmer = new PolishStemmer();
        List<Word> words = new ArrayList<>();
        for (String token : WORD_SEPARATOR.split(text)) {
            String word = EDGE_HYPHENS.matcher(token).replaceAll("");
            if (isMeaningful(word)) {
                Set<String> lemmas = lemmas(stemmer, word);
                words.add(new Word(lemmas, !stemmer.lookup(word).isEmpty()));
            }
        }
        return List.copyOf(words);
    }

    private static boolean isMeaningful(String word) {
        return !word.isEmpty() && !DIGIT.matcher(word).find() && !UNIT_WORDS.contains(word);
    }

    private static Set<String> lemmas(PolishStemmer stemmer, String word) {
        Set<String> nounLemmas = new LinkedHashSet<>();
        Set<String> allLemmas = new LinkedHashSet<>();
        // The list returned by lookup() is reused by the next call, so lemmas are copied to String right away.
        for (WordData data : stemmer.lookup(word)) {
            String lemma = data.getStem().toString();
            allLemmas.add(lemma);
            if (isNounTag(data.getTag())) {
                nounLemmas.add(lemma);
            }
        }
        if (!nounLemmas.isEmpty()) {
            return Set.copyOf(nounLemmas);
        }
        if (!allLemmas.isEmpty()) {
            return Set.copyOf(allLemmas);
        }
        return Set.of(word);
    }

    private static boolean isNounTag(CharSequence tag) {
        if (tag == null) {
            return false;
        }
        for (String reading : TAG_SEPARATOR.split(tag)) {
            if (reading.startsWith(NOUN_TAG)) {
                return true;
            }
        }
        return false;
    }
}
