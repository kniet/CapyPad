package kniet.capypad.category;

import java.util.Optional;
import kniet.capypad.note.NoteType;

/**
 * The third categorization layer: a language model that picks a category for content the corrections and the
 * dictionary leave in {@link Category#OTHER}. Tests replace it, so no test ever calls the real model.
 */
public interface CategoryClassifier {

    /** Whether the layer is on; when it is off, {@link #classify} sends nothing and finds nothing. */
    boolean enabled();

    /**
     * A category of {@code type} other than {@link Category#OTHER} for {@code content}, or empty when the model is
     * off, fails, times out, or picks nothing usable. Never throws for a failure of the model.
     */
    Optional<Category> classify(NoteType type, String content);
}
