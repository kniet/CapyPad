package kniet.capypad.category;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** Reads and writes the remembered corrections; a bare {@link Repository}, like the other repositories. */
interface CategoryCorrectionRepository extends Repository<CategoryCorrection, CategoryCorrection.Key> {

    /**
     * The category remembered for the content by the person. Only their own row: what the partner corrected on a shared
     * note was stored for both, and what they corrected on a private one is not for this person to learn.
     */
    @Query(
            nativeQuery = true,
            value =
                    """
                    SELECT c.category FROM category_corrections c
                    WHERE c.user_id = :userId AND c.note_type = :noteType AND c.content_key = :contentKey
                    """)
    Optional<String> findCategory(long userId, String noteType, String contentKey);

    /** Stores the correction of the person, replacing an earlier one for the same content. */
    @Modifying
    @Query(
            nativeQuery = true,
            value =
                    """
                    INSERT INTO category_corrections (user_id, note_type, content_key, category, updated_at)
                    VALUES (:userId, :noteType, :contentKey, :category, :updatedAt)
                    ON CONFLICT (user_id, note_type, content_key)
                    DO UPDATE SET category = EXCLUDED.category, updated_at = EXCLUDED.updated_at
                    """)
    int store(long userId, String noteType, String contentKey, String category, Instant updatedAt);

    /**
     * Forgets the oldest corrections of the person, so that {@code limit} of them stay.
     *
     * @return the number of corrections forgotten
     */
    @Modifying
    @Query(
            nativeQuery = true,
            value =
                    """
                    DELETE FROM category_corrections c
                    WHERE c.user_id = :userId AND (c.note_type, c.content_key) IN (
                        SELECT o.note_type, o.content_key FROM category_corrections o
                        WHERE o.user_id = :userId
                        ORDER BY o.updated_at DESC, o.note_type, o.content_key
                        OFFSET :limit)
                    """)
    int forgetOldest(long userId, int limit);

    /** The person's partner, or {@code null} when they have none. */
    @Query(nativeQuery = true, value = "SELECT partner_id FROM users WHERE id = :userId")
    Long findPartnerId(long userId);
}
