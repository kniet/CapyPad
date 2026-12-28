package kniet.capypad.category;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import kniet.capypad.note.NoteType;
import org.springframework.stereotype.Component;

/**
 * Assigns one category to the content of an item, within the category set of the note type. The dictionary
 * keywords are normalised once, in the constructor, so the first use of Morfologik happens when the bean is created
 * at startup: a broken dictionary stops the application instead of failing the first request.
 */
@Component
public final class CategoryAssigner {

    /**
     * A normalised keyword: its words as lemma sets, the same lemmas folded for typo matching ({@link Typos#fold}),
     * and the category it points to.
     */
    private record KeywordPattern(Category category, List<Set<String>> words, List<Set<String>> folded) {}

    /** A fuzzy match of a pattern: where it starts in the content and how many typos it took in all. */
    private record FuzzyMatch(int start, int typos) {}

    /** A content word for matching with typos: its folded lemmas, and whether the dictionary knows it. */
    private record TypedWord(Set<String> folded, boolean known) {}

    /** The patterns of every note type, in category-set order. */
    private final Map<NoteType, List<KeywordPattern>> patternsByType;

    public CategoryAssigner() {
        Map<NoteType, List<KeywordPattern>> patterns = new EnumMap<>(NoteType.class);
        for (NoteType type : NoteType.values()) {
            List<KeywordPattern> typePatterns = new ArrayList<>();
            for (Category category : Category.forType(type)) {
                for (String keyword : CategoryDictionary.keywords(category)) {
                    List<Set<String>> words = ItemTextNormalizer.normalize(keyword);
                    if (words.isEmpty()) {
                        throw new IllegalStateException(
                                "Keyword \"" + keyword + "\" of " + category + " has no meaningful words");
                    }
                    typePatterns.add(new KeywordPattern(category, words, folded(words)));
                }
            }
            patterns.put(type, List.copyOf(typePatterns));
        }
        this.patternsByType = Collections.unmodifiableMap(patterns);
    }

    /**
     * Returns the category of {@code content} in a note of {@code type}. Among the contiguous matches of the type's
     * keywords, the longest one wins; a tie goes to the earliest position in the content, then to the category that
     * comes first in the set.
     *
     * <p>Without any whole match, the first word of a multi-word keyword counts on its own, so "szczotka" finds
     * "szczotka do włosów". It does only when every such keyword of the type starting with that word points to the
     * same category: "woda" starts both "woda toaletowa" and "woda utleniona" on a packing list, so it stays in other.
     * The earliest word of the content that settles on one category wins.
     *
     * <p>Only when neither finds anything do typos count: a content word the dictionary does not know matches a keyword
     * word that is at most
     * {@link Typos#allowed} typos away from it, compared without diacritics; a word it knows is a word of its own and
     * matches only exactly ("paprykarz" is not "papryka" misspelt). The whole keywords are tried first, then
     * the first words of phrases, as above; among whole fuzzy matches the longest keyword wins, then the earliest
     * position, then the fewest typos, then the category that comes first in the set.
     *
     * <p>No match, or content without meaningful words, gives {@link Category#OTHER}.
     */
    public Category assign(NoteType type, String content) {
        Objects.requireNonNull(type, "type");
        List<Set<String>> words = ItemTextNormalizer.normalize(content);
        Category found = wholeMatch(type, words);
        if (found == Category.OTHER) {
            found = firstWordMatch(type, words);
        }
        if (found == Category.OTHER) {
            List<TypedWord> folded = typed(ItemTextNormalizer.words(content));
            found = fuzzyWholeMatch(type, folded);
            if (found == Category.OTHER) {
                found = fuzzyFirstWordMatch(type, folded);
            }
        }
        return found;
    }

    private static List<Set<String>> folded(List<Set<String>> words) {
        List<Set<String>> folded = new ArrayList<>(words.size());
        for (Set<String> word : words) {
            Set<String> lemmas = new TreeSet<>();
            for (String lemma : word) {
                lemmas.add(Typos.fold(lemma));
            }
            folded.add(Set.copyOf(lemmas));
        }
        return List.copyOf(folded);
    }

    /**
     * The content words for matching with typos: folded lemmas and the typos each may carry, none for a word the
     * dictionary knows, which is a word of its own and never a misspelt keyword.
     */
    private static List<TypedWord> typed(List<ItemTextNormalizer.Word> words) {
        List<TypedWord> typed = new ArrayList<>(words.size());
        for (ItemTextNormalizer.Word word : words) {
            Set<String> lemmas = new TreeSet<>();
            for (String lemma : word.lemmas()) {
                lemmas.add(Typos.fold(lemma));
            }
            typed.add(new TypedWord(Set.copyOf(lemmas), word.known()));
        }
        return List.copyOf(typed);
    }

    private Category fuzzyWholeMatch(NoteType type, List<TypedWord> words) {
        Category best = Category.OTHER;
        int bestLength = 0;
        FuzzyMatch bestMatch = null;
        // Patterns come in category-set order, so keeping only strictly better matches settles the last tie-break.
        for (KeywordPattern pattern : patternsByType.get(type)) {
            int length = pattern.folded().size();
            if (length < bestLength) {
                continue;
            }
            FuzzyMatch match = firstFuzzyMatch(pattern.folded(), words);
            if (match != null && (length > bestLength || isBetter(match, bestMatch))) {
                best = pattern.category();
                bestLength = length;
                bestMatch = match;
            }
        }
        return best;
    }

    private static boolean isBetter(FuzzyMatch match, FuzzyMatch best) {
        return best == null
                || match.start() < best.start()
                || (match.start() == best.start() && match.typos() < best.typos());
    }

    /** Like {@link #firstWordMatch}, with each content word matching first words at most its typos away. */
    private Category fuzzyFirstWordMatch(NoteType type, List<TypedWord> words) {
        for (TypedWord word : words) {
            Category found = null;
            boolean ambiguous = false;
            for (KeywordPattern pattern : patternsByType.get(type)) {
                if (pattern.folded().size() < 2 || typos(word, pattern.folded().getFirst()) == Typos.TOO_FAR) {
                    continue;
                }
                if (found == null) {
                    found = pattern.category();
                } else if (found != pattern.category()) {
                    ambiguous = true;
                    break;
                }
            }
            if (found != null && !ambiguous) {
                return found;
            }
        }
        return Category.OTHER;
    }

    /** The first position at which {@code pattern} matches {@code words} with typos, or {@code null}. */
    private static FuzzyMatch firstFuzzyMatch(List<Set<String>> pattern, List<TypedWord> words) {
        for (int start = 0; start + pattern.size() <= words.size(); start++) {
            int total = 0;
            for (int i = 0; i < pattern.size() && total != Typos.TOO_FAR; i++) {
                int typos = typos(words.get(start + i), pattern.get(i));
                total = typos == Typos.TOO_FAR ? Typos.TOO_FAR : total + typos;
            }
            if (total != Typos.TOO_FAR) {
                return new FuzzyMatch(start, total);
            }
        }
        return null;
    }

    /**
     * The fewest typos between a folded lemma of the content word and one of the keyword word, within what the
     * content lemma's length allows, or exactly for a known word; {@link Typos#TOO_FAR} when none is close enough.
     */
    private static int typos(TypedWord contentWord, Set<String> keywordWord) {
        int best = Typos.TOO_FAR;
        for (String typed : contentWord.folded()) {
            int limit = contentWord.known() ? 0 : Typos.allowed(typed.length());
            for (String known : keywordWord) {
                best = Math.min(best, Typos.distance(typed, known, limit));
            }
        }
        return best;
    }

    private Category wholeMatch(NoteType type, List<Set<String>> words) {
        Category best = Category.OTHER;
        int bestLength = 0;
        int bestStart = Integer.MAX_VALUE;
        // Patterns come in category-set order, so keeping only strictly better matches settles the last tie-break.
        for (KeywordPattern pattern : patternsByType.get(type)) {
            int length = pattern.words().size();
            if (length < bestLength) {
                continue;
            }
            int start = firstMatch(pattern.words(), words);
            if (start >= 0 && (length > bestLength || start < bestStart)) {
                best = pattern.category();
                bestLength = length;
                bestStart = start;
            }
        }
        return best;
    }

    /**
     * The category that the first word of the type's multi-word keywords points to, for the earliest content word
     * where that category is unambiguous; {@link Category#OTHER} when no word settles on one.
     */
    private Category firstWordMatch(NoteType type, List<Set<String>> words) {
        for (Set<String> word : words) {
            Category found = null;
            boolean ambiguous = false;
            for (KeywordPattern pattern : patternsByType.get(type)) {
                if (pattern.words().size() < 2
                        || Collections.disjoint(pattern.words().getFirst(), word)) {
                    continue;
                }
                if (found == null) {
                    found = pattern.category();
                } else if (found != pattern.category()) {
                    ambiguous = true;
                    break;
                }
            }
            if (found != null && !ambiguous) {
                return found;
            }
        }
        return Category.OTHER;
    }

    /** Returns the first position at which {@code pattern} matches {@code words} contiguously, or -1. */
    private static int firstMatch(List<Set<String>> pattern, List<Set<String>> words) {
        for (int start = 0; start + pattern.size() <= words.size(); start++) {
            if (matchesAt(pattern, words, start)) {
                return start;
            }
        }
        return -1;
    }

    private static boolean matchesAt(List<Set<String>> pattern, List<Set<String>> words, int start) {
        for (int i = 0; i < pattern.size(); i++) {
            if (Collections.disjoint(pattern.get(i), words.get(start + i))) {
                return false;
            }
        }
        return true;
    }
}
