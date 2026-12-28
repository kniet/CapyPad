package kniet.capypad.category;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import kniet.capypad.note.NoteType;

/**
 * The category one person, or their partner, chose by hand for an item content on lists of one type. Read and written
 * only through the native queries of {@link CategoryCorrectionRepository}.
 */
@Entity
@Table(name = "category_corrections")
@IdClass(CategoryCorrection.Key.class)
class CategoryCorrection {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "note_type", length = 20)
    private NoteType noteType;

    @Id
    @Column(name = "content_key", length = CorrectionKey.MAX_LENGTH)
    private String contentKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 40)
    private Category category;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CategoryCorrection() {}

    /** The composite key: one correction per person, note type and content key. */
    record Key(Long userId, NoteType noteType, String contentKey) implements Serializable {}
}
