package kniet.capypad.item;

import java.util.List;
import java.util.Optional;
import kniet.capypad.category.Category;
import kniet.capypad.note.NoteAccess;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * Item queries, always narrowed by {@link NoteAccess} to the notes the given person may reach. Deliberately a bare
 * {@link Repository}, like {@code NoteRepository}: the inherited finders of {@code JpaRepository} would bypass the
 * access check.
 */
public interface ItemRepository extends Repository<Item, Long> {

    Item save(Item item);

    /** Removes the item; callers pass only an item found by {@link #findByIdVisible}, so access is checked. */
    void delete(Item item);

    /**
     * Removes every item of the note; callers have checked access and hold the note. Clears the context, so the items
     * are read afresh.
     *
     * @return the number of items removed
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM Item i WHERE i.noteId = :noteId")
    int deleteAllOf(long noteId);

    /**
     * Items of the note, only when the person may reach it; oldest first, and items of one submission, which share
     * their creation instant, in line order by ascending id.
     */
    @Query("SELECT i FROM Item i JOIN Note n ON n.id = i.noteId WHERE i.noteId = :noteId AND " + NoteAccess.VISIBLE
            + " ORDER BY i.createdAt ASC, i.id ASC")
    List<Item> findAllVisible(long noteId, long userId);

    /** How many items the note has, ticked off or not; callers have checked access and hold the note. */
    @Query("SELECT COUNT(i) FROM Item i WHERE i.noteId = :noteId")
    long countByNoteId(long noteId);

    /** The item, only when it belongs to the note and the person may reach that note. */
    @Query("SELECT i FROM Item i JOIN Note n ON n.id = i.noteId WHERE i.id = :itemId AND i.noteId = :noteId AND "
            + NoteAccess.VISIBLE)
    Optional<Item> findByIdVisible(long itemId, long noteId, long userId);

    /**
     * Moves the item to {@code category} only while it is still in {@code other} with a category nobody picked and
     * still has {@code content}; returns the number of items moved, 0 or 1. Called by the background categorization,
     * which acts for nobody, so there is no access check.
     */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE Item i SET i.category = :category WHERE i.id = :itemId AND i.category = :other"
            + " AND i.categorySetByUser = FALSE AND i.content = :content")
    int moveFromOther(long itemId, String content, Category category, Category other);
}
