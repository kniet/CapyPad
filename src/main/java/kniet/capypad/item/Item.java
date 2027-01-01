package kniet.capypad.item;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import kniet.capypad.category.Category;

/**
 * One entry of a note, with the category it is grouped under. The note and the author are plain identifiers, with no
 * relation to the {@code note} and {@code access} entities, like the owner of {@code Note}.
 */
@Entity
@Table(name = "items")
public class Item {

    /** Longest item content, matching the {@code VARCHAR(100)} column. */
    public static final int MAX_CONTENT_LENGTH = 100;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "note_id", nullable = false, updatable = false)
    private Long noteId;

    @Column(name = "content", nullable = false, length = MAX_CONTENT_LENGTH)
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 40)
    private Category category;

    /** Whether a person picked the category, rather than the rule assigning it. */
    @Column(name = "category_set_by_user", nullable = false)
    private boolean categorySetByUser;

    @Column(name = "created_by", nullable = false, updatable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * The person who last changed the content, or {@code null} while it is still the content the item was added with.
     * A change of the category alone leaves it as it is.
     */
    @Column(name = "content_edited_by")
    private Long contentEditedBy;

    /** Whether the item is ticked off: in the basket, or packed. */
    @Column(name = "done", nullable = false)
    private boolean done;

    protected Item() {}

    /** A new item whose category was assigned by the rule. */
    Item(long noteId, String content, Category category, long createdBy, Instant createdAt) {
        this.noteId = noteId;
        this.content = content;
        this.category = category;
        this.categorySetByUser = false;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    /** A new item whose category the person picked while adding it. */
    static Item categorized(long noteId, String content, Category category, long createdBy, Instant createdAt) {
        Item item = new Item(noteId, content, category, createdBy, createdAt);
        item.categorySetByUser = true;
        return item;
    }

    /** An item brought back after a delete, with the category and the state it had. */
    static Item restored(
            long noteId,
            String content,
            Category category,
            boolean categorySetByUser,
            boolean done,
            long createdBy,
            Instant createdAt) {
        Item item = new Item(noteId, content, category, createdBy, createdAt);
        item.categorySetByUser = categorySetByUser;
        item.done = done;
        return item;
    }

    /**
     * Replaces the content and the category in one step. The caller decides whether the category counts as set by
     * the user, since an edit may keep a picked category, pick a new one or let the rule assign it again.
     */
    void revise(String content, Category category, boolean categorySetByUser) {
        this.content = content;
        this.category = category;
        this.categorySetByUser = categorySetByUser;
    }

    public Long getId() {
        return id;
    }

    public String getContent() {
        return content;
    }

    public Category getCategory() {
        return category;
    }

    public boolean isCategorySetByUser() {
        return categorySetByUser;
    }

    public boolean isDone() {
        return done;
    }

    /** Ticks the item off or back on; the caller records the change only when the state really changed. */
    void setDone(boolean done) {
        this.done = done;
    }

    /** Records that the person changed the content; the caller calls it only when the content really changed. */
    void recordContentEditBy(long userId) {
        this.contentEditedBy = userId;
    }

    /** The person who last changed the content, or {@code null} when nobody has since the item was added. */
    public Long getContentEditedBy() {
        return contentEditedBy;
    }

    /** The person whose words the content is: whoever last changed it, or whoever added the item. */
    public Long getContentAuthor() {
        return contentEditedBy != null ? contentEditedBy : createdBy;
    }
}
