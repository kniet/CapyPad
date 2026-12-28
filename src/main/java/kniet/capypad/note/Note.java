package kniet.capypad.note;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * A shopping or packing list. Its owner always sees it; while it is {@link #isShared() shared}, so does the owner's
 * partner. {@link NoteAccess} holds that rule for the queries. The owner is a plain identifier, with no relation to
 * the {@code access} entities.
 */
@Entity
@Table(name = "notes")
public class Note {

    /** Longest note name, matching the {@code VARCHAR(100)} column. */
    public static final int MAX_NAME_LENGTH = 100;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Set at creation; {@link NoteRepository#rename} changes it, see {@link #shared}. */
    @Column(name = "name", nullable = false, length = MAX_NAME_LENGTH, updatable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20, updatable = false)
    private NoteType type;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "owner_id", nullable = false, updatable = false)
    private Long ownerId;

    /**
     * Changed only by the queries of {@link NoteRepository}, like the name and the version, so a loaded entity can never
     * write back a value another transaction has changed since: a note closed meanwhile must stay closed.
     */
    @Column(name = "shared", nullable = false, updatable = false)
    private boolean shared;

    /**
     * Moves forward with every change of the note or its items. Only the queries of {@link NoteRepository} write it,
     * so a loaded entity never writes back a value it read earlier.
     */
    @Column(name = "version", nullable = false, insertable = false, updatable = false)
    private long version;

    protected Note() {}

    Note(String name, NoteType type, long ownerId, Instant createdAt) {
        this.name = name;
        this.type = type;
        this.ownerId = ownerId;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public NoteType getType() {
        return type;
    }

    public Long getOwnerId() {
        return ownerId;
    }

    public boolean isShared() {
        return shared;
    }
}
