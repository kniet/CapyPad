package kniet.capypad.category;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import kniet.capypad.config.LimitProperties;
import kniet.capypad.note.NoteType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Categorizes item content in layers: first the person's corrections, the category chosen by hand for the same content
 * ({@link CorrectionKey}) on lists of the type; then the dictionary rule of {@link CategoryAssigner}.
 *
 * <p>Each person has corrections of their own, and only those are ever read for them. A correction made on a shared note
 * is stored for both people of the pair, so both get it, the newest winning, and each keeps it after a split. One made
 * on a private note is stored for its author alone: the partner must not learn from a category what is on it.
 */
@Service
public class CategoryCorrectionService {

    private final CategoryCorrectionRepository categoryCorrectionRepository;
    private final CategoryAssigner categoryAssigner;
    private final LimitProperties limits;
    private final Clock clock;

    CategoryCorrectionService(
            CategoryCorrectionRepository categoryCorrectionRepository,
            CategoryAssigner categoryAssigner,
            LimitProperties limits,
            Clock clock) {
        this.categoryCorrectionRepository = categoryCorrectionRepository;
        this.categoryAssigner = categoryAssigner;
        this.limits = limits;
        this.clock = clock;
    }

    /** The category of {@code content} on a list of {@code type} for the person: their correction, or the rule. */
    @Transactional(readOnly = true)
    public Category categorize(long userId, NoteType type, String content) {
        Objects.requireNonNull(type, "type");
        return correction(userId, type, content).orElseGet(() -> categoryAssigner.assign(type, content));
    }

    /**
     * Whether the person has a correction for {@code content} on lists of {@code type}, so the category
     * {@link #categorize} gives is their choice, even when it is {@link Category#OTHER}.
     */
    @Transactional(readOnly = true)
    public boolean remembers(long userId, NoteType type, String content) {
        Objects.requireNonNull(type, "type");
        return correction(userId, type, content).isPresent();
    }

    private Optional<Category> correction(long userId, NoteType type, String content) {
        String key = CorrectionKey.of(content);
        if (key.isEmpty()) {
            return Optional.empty();
        }
        // A stored name no longer in the enum is skipped rather than failing the add.
        return categoryCorrectionRepository
                .findCategory(userId, type.name(), key)
                .flatMap(CategoryCorrectionService::known)
                .filter(category -> category.belongsTo(type));
    }

    private static Optional<Category> known(String name) {
        try {
            return Optional.of(Category.valueOf(name));
        } catch (IllegalArgumentException unknown) {
            return Optional.empty();
        }
    }

    /**
     * Remembers {@code category} for {@code content} on lists of {@code type}: for the person, and for
     * their partner too when it was chosen on a note the two share. Blank content remembers nothing. Beyond
     * {@link LimitProperties#correctionsPerPerson} the oldest corrections are forgotten.
     *
     * @param onSharedNote whether the note the category was chosen on is shared
     * @throws IllegalArgumentException when the category is not in the category set of the type
     */
    @Transactional
    public void remember(long userId, NoteType type, String content, Category category, boolean onSharedNote) {
        Objects.requireNonNull(category, "category");
        if (!category.belongsTo(type)) {
            throw new IllegalArgumentException(category + " does not belong to " + type);
        }
        String key = CorrectionKey.of(content);
        if (key.isEmpty()) {
            return;
        }
        Instant now = Instant.now(clock);
        Long partnerId = onSharedNote ? categoryCorrectionRepository.findPartnerId(userId) : null;
        List<Long> people = partnerId == null
                ? List.of(userId)
                : Stream.of(userId, partnerId).sorted().toList();
        // By id, so both people correcting the same content at once do not wait for each other's row.
        for (long personId : people) {
            categoryCorrectionRepository.store(personId, type.name(), key, category.name(), now);
            categoryCorrectionRepository.forgetOldest(personId, limits.correctionsPerPerson());
        }
    }
}
