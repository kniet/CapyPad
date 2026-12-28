package kniet.capypad.category;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import kniet.capypad.note.NoteType;

/**
 * The order of the category groups one person sees on lists of one type, in the stored form of
 * {@link CategoryOrders}. Read and written only through the native queries of {@link CategoryOrderRepository}.
 */
@Entity
@Table(name = "category_orders")
@IdClass(CategoryOrder.Key.class)
class CategoryOrder {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "note_type", length = 20)
    private NoteType noteType;

    @Column(name = "categories", nullable = false, length = 1000)
    private String categories;

    protected CategoryOrder() {}

    /** The composite key: one order per person and note type. */
    record Key(Long userId, NoteType noteType) implements Serializable {}
}
