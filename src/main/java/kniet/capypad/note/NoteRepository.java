package kniet.capypad.note;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import kniet.capypad.access.Avatar;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * Note queries, always narrowed by {@link NoteAccess} to the notes the given person may reach. Deliberately a bare
 * {@link Repository}: the inherited finders of {@code JpaRepository} would bypass the access check.
 */
public interface NoteRepository extends Repository<Note, Long> {

    Note save(Note note);

    /** Notes the person may reach, newest first; notes created at the same instant go by descending id. */
    @Query("SELECT n FROM Note n WHERE " + NoteAccess.VISIBLE + " ORDER BY n.createdAt DESC, n.id DESC")
    List<Note> findAllVisible(long userId);

    /** The note, only when the person may reach it. */
    @Query("SELECT n FROM Note n WHERE n.id = :noteId AND " + NoteAccess.VISIBLE)
    Optional<Note> findByIdVisible(long noteId, long userId);

    /**
     * Deletes the note, only when the person owns it. Its items and visits go with it through the {@code ON DELETE
     * CASCADE} of their foreign keys. A bulk delete rather than removing a loaded entity, so a note that a concurrent
     * request deleted first gives 0 instead of a failed optimistic check.
     *
     * @return the number of notes deleted, 0 or 1
     */
    @Modifying
    @Query("DELETE FROM Note n WHERE n.id = :noteId AND n.ownerId = :ownerId")
    int deleteOwned(long noteId, long ownerId);

    /** Names of all notes the person may reach, of every type. */
    @Query("SELECT n.name FROM Note n WHERE " + NoteAccess.VISIBLE)
    Set<String> findNamesVisible(long userId);

    /**
     * Locks the row of the note until the end of the transaction, so changes of its items that read them first go one
     * after the other. {@code NO KEY}, because {@code FOR UPDATE} would also hold up rows that reference the note.
     *
     * @return the id, or empty when the note does not exist
     */
    @Query(nativeQuery = true, value = "SELECT id FROM notes WHERE id = :noteId FOR NO KEY UPDATE")
    Optional<Long> lockById(long noteId);

    /**
     * Locks the row of the note like {@link #lockById}, only when the person may reach it. A transaction that waited
     * here for a change of the sharing decides by the state after that change.
     *
     * @return the id, or empty when the note does not exist or the person may not reach it
     */
    @Query(
            nativeQuery = true,
            value = "SELECT n.id FROM notes n WHERE n.id = :noteId AND " + NoteAccess.VISIBLE_SQL
                    + " FOR NO KEY UPDATE OF n")
    Optional<Long> lockVisible(long noteId, long userId);

    /**
     * Locks the {@code users} row of the owner until the end of the transaction, with the lock linking and splitting a
     * pair take ({@code UserRepository.findAllForUpdate}). Always taken before the lock of a note, never after.
     */
    @Query(nativeQuery = true, value = "SELECT id FROM users WHERE id = :ownerId FOR NO KEY UPDATE")
    Optional<Long> lockOwner(long ownerId);

    /** The owner of the note, who never changes, only when the person may reach the note. */
    @Query("SELECT n.ownerId FROM Note n WHERE n.id = :noteId AND " + NoteAccess.VISIBLE)
    Optional<Long> findOwnerIdVisible(long noteId, long userId);

    /** How many notes the person owns. */
    @Query("SELECT COUNT(n) FROM Note n WHERE n.ownerId = :ownerId")
    long countOwnedBy(long ownerId);

    /** Gives the note a new name and moves its version forward; clears the context, so the note is read afresh. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Note n SET n.name = :name, n.version = n.version + 1 WHERE n.id = :noteId")
    int rename(long noteId, String name);

    /**
     * Opens or closes the note and moves its version forward; clears the context, so the note is read afresh.
     *
     * @return the number of notes changed, 0 when the note already was in that state
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Note n SET n.shared = :shared, n.version = n.version + 1"
            + " WHERE n.id = :noteId AND n.shared <> :shared")
    int changeSharing(long noteId, boolean shared);

    /** Moves the version of the note forward; any change of the note or its items calls it. */
    @Modifying
    @Query("UPDATE Note n SET n.version = n.version + 1 WHERE n.id = :noteId")
    int bumpVersion(long noteId);

    /** The version of the note, only when the person may reach it. */
    @Query("SELECT n.version FROM Note n WHERE n.id = :noteId AND " + NoteAccess.VISIBLE)
    Optional<Long> findVersionVisible(long noteId, long userId);

    /** Whether the person has a partner, so a note of theirs can be shared. */
    @Query("SELECT COUNT(u) > 0 FROM User u WHERE u.id = :userId AND u.partnerId IS NOT NULL")
    boolean hasPartner(long userId);

    /** Closes every note of the given owners to their partners; used when a pair splits. */
    @Modifying
    @Query(
            "UPDATE Note n SET n.shared = FALSE, n.version = n.version + 1 WHERE n.ownerId IN :ownerIds AND n.shared = TRUE")
    int unshareOwnedBy(Collection<Long> ownerIds);

    /**
     * Moves the person's last visit of the note forward to the given instant, only when the person may reach the note.
     * The row is created at the first visit; an existing one changes only when the instant is later than the stored
     * one, so an older instant never moves the visit back.
     *
     * @return the number of rows written, 0 or 1
     */
    @Modifying
    @Query(
            nativeQuery = true,
            value =
                    """
                    INSERT INTO note_visits (note_id, user_id, last_visited_at)
                    SELECT n.id, :userId, :at FROM notes n
                    WHERE n.id = :noteId AND """
                            + NoteAccess.VISIBLE_SQL
                            + """
                    ON CONFLICT (note_id, user_id) DO UPDATE SET last_visited_at = EXCLUDED.last_visited_at
                    WHERE note_visits.last_visited_at < EXCLUDED.last_visited_at
                    """)
    int markVisited(long noteId, long userId, Instant at);

    /**
     * Records that the person changed an item of the note at the given instant, only when the person may reach the
     * note. One row per note and person, moved forward only, like {@link #markVisited}.
     *
     * @return the number of rows written, 0 or 1
     */
    @Modifying
    @Query(
            nativeQuery = true,
            value =
                    """
                    INSERT INTO note_changes (note_id, user_id, last_changed_at)
                    SELECT n.id, :userId, :at FROM notes n
                    WHERE n.id = :noteId AND """
                            + NoteAccess.VISIBLE_SQL
                            + """
                    ON CONFLICT (note_id, user_id) DO UPDATE SET last_changed_at = EXCLUDED.last_changed_at
                    WHERE note_changes.last_changed_at < EXCLUDED.last_changed_at
                    """)
    int markChanged(long noteId, long userId, Instant at);

    /**
     * The items of every note the person may reach, by note id and in list order within a note: oldest first, and
     * items of one submission by ascending id, as the note page lists them. One query for the whole note list.
     */
    @Query("SELECT new kniet.capypad.note.NoteRepository$ItemRow(i.noteId, i.content, i.done)"
            + " FROM Item i JOIN Note n ON n.id = i.noteId WHERE " + NoteAccess.VISIBLE
            + " ORDER BY i.noteId, i.createdAt ASC, i.id ASC")
    List<ItemRow> findItemsOfVisibleNotes(long userId);

    /** An item next to its note, with what the note list needs of it. */
    record ItemRow(long noteId, String content, boolean done) {}

    /**
     * The owner of the note and the owner's current partner, whether the note is shared or not, only when the person
     * may reach the note; otherwise empty. They are who can have written its items.
     */
    @Query("SELECT new kniet.capypad.note.NoteRepository$PersonRow(n.id, n.ownerId, u.id, u.displayName, u.email,"
            + " u.avatar) FROM Note n, User u WHERE n.id = :noteId AND " + NoteAccess.VISIBLE
            + " AND (u.id = n.ownerId OR u.partnerId = n.ownerId)")
    List<PersonRow> findPeopleOfNote(long noteId, long userId);

    /**
     * For every note the person may reach, the people who see it: the owner, and the owner's partner while the note
     * is shared. In one query for all the notes, by note id.
     */
    @Query("SELECT new kniet.capypad.note.NoteRepository$PersonRow(n.id, n.ownerId, u.id, u.displayName, u.email,"
            + " u.avatar) FROM Note n, User u WHERE " + NoteAccess.VISIBLE
            + " AND (u.id = n.ownerId OR (n.shared = TRUE AND u.partnerId = n.ownerId)) ORDER BY n.id")
    List<PersonRow> findPeopleOfVisibleNotes(long userId);

    /**
     * A person next to a note, with what {@code users} holds about them. The join goes by identifiers, since the
     * entities of {@code note} and {@code access} have no relation to each other.
     */
    record PersonRow(long noteId, long ownerId, long userId, String displayName, String email, Avatar avatar) {

        boolean owner() {
            return userId == ownerId;
        }
    }
}
