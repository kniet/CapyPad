package kniet.capypad.notification;

import java.util.Set;
import kniet.capypad.note.Note;
import kniet.capypad.note.NoteAccess;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * Reads which notes of a person changed since their last visit. Deliberately a bare {@link Repository}, like
 * {@code NoteRepository}: the inherited finders of {@code JpaRepository} would bypass the access check.
 */
interface ChangeNotificationRepository extends Repository<Note, Long> {

    /**
     * Ids of the notes the person may reach where another person changed an item after the person's last visit, or at
     * all when the person has not visited the note yet. One query for all notes.
     */
    @Query(
            nativeQuery = true,
            value =
                    "SELECT n.id FROM notes n WHERE " + NoteAccess.VISIBLE_SQL
                            + """
                     AND EXISTS (SELECT 1 FROM note_changes c
                                 WHERE c.note_id = n.id
                                   AND c.user_id <> :userId
                                   AND NOT EXISTS (SELECT 1 FROM note_visits v
                                                   WHERE v.note_id = n.id AND v.user_id = :userId
                                                     AND v.last_visited_at >= c.last_changed_at))
                    """)
    Set<Long> findChangedNoteIds(long userId);
}
