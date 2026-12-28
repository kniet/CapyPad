package kniet.capypad.category;

import java.util.List;
import java.util.Optional;
import kniet.capypad.note.NoteAccess;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** Reads and writes the stored category orders; a bare {@link Repository}, like the other repositories. */
interface CategoryOrderRepository extends Repository<CategoryOrder, CategoryOrder.Key> {

    @Query(
            nativeQuery = true,
            value = "SELECT categories FROM category_orders WHERE user_id = :userId AND note_type = :noteType")
    Optional<String> findCategories(long userId, String noteType);

    /** Stores the order of the person for the note type, replacing an earlier one. */
    @Modifying
    @Query(
            nativeQuery = true,
            value =
                    """
                    INSERT INTO category_orders (user_id, note_type, categories) VALUES (:userId, :noteType, :categories)
                    ON CONFLICT (user_id, note_type) DO UPDATE SET categories = EXCLUDED.categories
                    """)
    int store(long userId, String noteType, String categories);

    /** The person's partner, or {@code null} when they have none. */
    @Query(nativeQuery = true, value = "SELECT partner_id FROM users WHERE id = :userId")
    Long findPartnerId(long userId);

    /** One category with how many items carry it. */
    interface CategoryCount {
        String getCategory();

        Long getCount();
    }

    /**
     * How many items each category holds on the notes of the type the person can reach (the owner's, and the
     * partner's shared ones), ticked off or not; a category without items is missing.
     */
    @Query(
            nativeQuery = true,
            value = "SELECT i.category AS category, COUNT(*) AS count FROM items i JOIN notes n ON n.id = i.note_id"
                    + " WHERE n.type = :noteType AND " + NoteAccess.VISIBLE_SQL
                    + " GROUP BY i.category")
    List<CategoryCount> countItems(long userId, String noteType);
}
