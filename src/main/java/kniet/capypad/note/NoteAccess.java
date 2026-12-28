package kniet.capypad.note;

/**
 * The one rule of who may reach a note, as query fragments for every repository that reads notes or their items: the
 * owner always, and the owner's partner while the note is shared. Both fragments expect the note under the alias
 * {@code n} and the person as the parameter {@code :userId}.
 */
public final class NoteAccess {

    /** The rule in JPQL. */
    public static final String VISIBLE =
            """
            (n.ownerId = :userId
             OR (n.shared = TRUE
                 AND EXISTS (SELECT o.id FROM User o WHERE o.id = n.ownerId AND o.partnerId = :userId)))
            """;

    /** The same rule in SQL, for the native queries. */
    public static final String VISIBLE_SQL =
            """
            (n.owner_id = :userId
             OR (n.shared
                 AND EXISTS (SELECT 1 FROM users o WHERE o.id = n.owner_id AND o.partner_id = :userId)))
            """;

    private NoteAccess() {}
}
