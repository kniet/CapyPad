package kniet.capypad.note;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import kniet.capypad.access.PartnersUnlinked;
import kniet.capypad.config.ApiProblemException;
import kniet.capypad.config.LimitProperties;
import kniet.capypad.note.NoteRepository.PersonRow;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates, renames, shares and deletes notes, records their visits and reads them, with who sees them, on behalf of
 * the people who may reach them: the owner, and the owner's partner while the note is shared ({@link NoteAccess}).
 *
 * <p>Transactions take their locks in one order, so that none waits for another in a circle: the {@code users} rows by
 * id, then the {@code notes} rows, then items, visits, changes and corrections. A change of a note or its items
 * therefore begins with {@link #findForChange}.
 */
@Service
public class NoteService {

    /** Longest note name allowed, after trimming; the column limit of {@link Note#MAX_NAME_LENGTH}. */
    public static final int MAX_NAME_LENGTH = Note.MAX_NAME_LENGTH;

    /** The owner first, then the partner. */
    private static final Comparator<PersonRow> OWNER_FIRST = Comparator.comparing(row -> !row.owner());

    private final NoteRepository noteRepository;
    private final LimitProperties limits;
    private final Clock clock;

    /**
     * Package-private on purpose, like {@code ItemService}: SpotBugs takes {@link NoteRepository#deleteOwned} for a
     * mutator by its name and would report a public constructor storing the repository as exposing internal state
     * (EI_EXPOSE_REP2).
     */
    NoteService(NoteRepository noteRepository, LimitProperties limits, Clock clock) {
        this.noteRepository = noteRepository;
        this.limits = limits;
        this.clock = clock;
    }

    /**
     * Creates a note owned by its creator, not shared. The name is trimmed; a blank or missing name is replaced by the
     * first free default name among the names of all notes the creator may reach, of every type, including notes their
     * partner shares with them.
     *
     * <p>The creator's row is locked first, so notes created at once are counted one after the other and cannot
     * exceed the limit together.
     *
     * @throws IllegalArgumentException when the trimmed name is longer than {@link #MAX_NAME_LENGTH} or contains
     *     a control character
     * @throws ApiProblemException 409 when the person already owns {@link LimitProperties#notesPerOwner} notes
     */
    @Transactional
    public NoteResponse create(long userId, NoteType type, String rawName) {
        Objects.requireNonNull(type, "type");
        String name = trimName(rawName);
        nameProblem(name).ifPresent(problem -> {
            throw new IllegalArgumentException("Note name refused: " + problem);
        });
        noteRepository.lockOwner(userId);
        if (noteRepository.countOwnedBy(userId) >= limits.notesPerOwner()) {
            throw ApiProblemException.refused(
                    HttpStatus.CONFLICT, "NOTE_LIMIT", "Możesz mieć najwyżej " + limits.notesPerOwner() + " list.");
        }
        if (name.isEmpty()) {
            name = NoteNames.defaultName(type, noteRepository.findNamesVisible(userId));
        }
        Note note = noteRepository.save(new Note(name, type, userId, Instant.now(clock)));
        return NoteResponse.from(note, userId);
    }

    /**
     * Gives the note a new name typed by the owner or the partner it is shared with; the type stays. The name is
     * trimmed like at creation, but a blank one is refused instead of replaced by a default name: renaming means typing
     * a name. For a person who may not reach the note, or a note that does not exist, the result is empty and nothing
     * changes; access is resolved before the name is checked, so such a person never learns why a name would be
     * refused.
     *
     * @throws IllegalArgumentException when the trimmed name has a {@link #renameProblem}
     */
    @Transactional
    public Optional<NoteResponse> rename(long noteId, long userId, String rawName) {
        if (noteRepository.lockVisible(noteId, userId).isEmpty()) {
            return Optional.empty();
        }
        String name = trimName(rawName);
        renameProblem(name).ifPresent(problem -> {
            throw new IllegalArgumentException("Note name refused: " + problem);
        });
        noteRepository.rename(noteId, name);
        return findFor(noteId, userId);
    }

    /** What deleting a note did. */
    public enum DeleteOutcome {
        DELETED,
        /** The note does not exist, or the person may not reach it: told apart from nothing else. */
        NOT_FOUND,
        /** The partner sees the note but only its owner may delete it. */
        NOT_OWNER
    }

    /**
     * Deletes the note for good, with its items and visits, for both people at once; only the owner may do it. Asking
     * for confirmation is the job of the app, not of this method.
     */
    @Transactional
    public DeleteOutcome delete(long noteId, long userId) {
        Optional<Note> found = noteRepository.findByIdVisible(noteId, userId);
        if (found.isEmpty()) {
            return DeleteOutcome.NOT_FOUND;
        }
        if (found.get().getOwnerId() != userId) {
            return DeleteOutcome.NOT_OWNER;
        }
        // A concurrent request may have deleted it since the read; then it is gone all the same.
        return noteRepository.deleteOwned(noteId, userId) == 1 ? DeleteOutcome.DELETED : DeleteOutcome.NOT_FOUND;
    }

    /** What switching the sharing of a note did. */
    public enum ShareOutcome {
        CHANGED,
        /** The note does not exist, or the person may not reach it. */
        NOT_FOUND,
        /** Sharing was switched on, but the owner has no partner to share with. */
        NO_PARTNER
    }

    /**
     * Opens the note to the owner's partner or closes it again; the owner and the partner may both do it, so the
     * partner can also leave a note. Switching off is always allowed; switching on needs the owner to have a partner,
     * so a note never waits shared for whoever becomes the partner later. Setting the state the note already has
     * changes nothing and still answers {@link ShareOutcome#CHANGED}.
     *
     * <p>The owner's row is locked first, as splitting a pair does, so the two go one after the other: a note is either
     * shared before the split, which then closes it, or finds no partner after it.
     */
    @Transactional
    public ShareOutcome changeSharing(long noteId, long userId, boolean shared) {
        Optional<Long> ownerId = noteRepository.findOwnerIdVisible(noteId, userId);
        if (ownerId.isEmpty()) {
            return ShareOutcome.NOT_FOUND;
        }
        noteRepository.lockOwner(ownerId.get());
        // Resolved again under the locks: the pair may have split while this waited.
        if (noteRepository.lockVisible(noteId, userId).isEmpty()) {
            return ShareOutcome.NOT_FOUND;
        }
        if (shared && !noteRepository.hasPartner(ownerId.get())) {
            return ShareOutcome.NO_PARTNER;
        }
        noteRepository.changeSharing(noteId, shared);
        return ShareOutcome.CHANGED;
    }

    /** A split pair takes every shared note back to its owner, inside the transaction that split it. */
    @EventListener
    void onPartnersUnlinked(PartnersUnlinked event) {
        noteRepository.unshareOwnedBy(List.of(event.firstId(), event.secondId()));
    }

    /** Why a typed name is refused; the controller maps each one to a field message. */
    enum NameProblem {
        /** Only for a rename: a blank name at creation gets a default name instead. */
        EMPTY,
        TOO_LONG,
        CONTROL_CHARACTER
    }

    /**
     * What is wrong with an already trimmed new name of an existing note, or empty when it can be stored: the problems
     * of {@link #nameProblem}, and {@link NameProblem#EMPTY} for a blank name.
     */
    static Optional<NameProblem> renameProblem(String trimmedName) {
        if (trimmedName.isEmpty()) {
            return Optional.of(NameProblem.EMPTY);
        }
        return nameProblem(trimmedName);
    }

    /**
     * What is wrong with an already trimmed name of a new note, or empty when it can be stored. A blank name has no
     * problem: it gets a default name instead, so this never answers {@link NameProblem#EMPTY}.
     */
    static Optional<NameProblem> nameProblem(String trimmedName) {
        if (trimmedName.length() > MAX_NAME_LENGTH) {
            return Optional.of(NameProblem.TOO_LONG);
        }
        if (UserText.containsControlCharacter(trimmedName)) {
            return Optional.of(NameProblem.CONTROL_CHARACTER);
        }
        return Optional.empty();
    }

    /** The name trimmed by {@link UserText#trim(String)}; {@code null} gives an empty name. */
    static String trimName(String rawName) {
        return UserText.trim(rawName);
    }

    /**
     * Records that the person saw the note's items as they were at {@code seenAt}. The caller takes {@code seenAt}
     * from the clock before it reads the items it shows, not when the visit is saved: an item added between that
     * read and this call then stays newer than the visit, so it is still reported as a change. The visit is set to
     * the earlier of {@code seenAt} and now, so it never runs ahead of the clock, and only when that is later than
     * the stored visit, so it never moves back. For a person who may not reach the note nothing changes and nothing
     * is thrown.
     */
    @Transactional
    public void recordVisit(long noteId, long userId, Instant seenAt) {
        Objects.requireNonNull(seenAt, "seenAt");
        Instant now = Instant.now(clock);
        Instant visit = seenAt.isAfter(now) ? now : seenAt;
        noteRepository.markVisited(noteId, userId, visit);
    }

    /**
     * Records that the person changed an item of the note just now: added, edited, ticked or deleted one. The change
     * badge of the other person compares it with their last visit, and the version of the note moves forward. The
     * caller has already checked access and holds the note ({@link #findForChange}); for a person who may not reach the
     * note no change is recorded.
     */
    @Transactional
    public void recordChange(long noteId, long userId) {
        noteRepository.markChanged(noteId, userId, Instant.now(clock));
        noteRepository.bumpVersion(noteId);
    }

    /**
     * The note, held for the rest of the caller's transaction, or empty when it does not exist or the person may not
     * reach it. Every change of the items begins with it, before it writes anything else: changes of one note then go
     * one after the other, each reading what the previous one stored, and none waits for the note while holding rows
     * the holder needs.
     */
    @Transactional
    public Optional<NoteResponse> findForChange(long noteId, long userId) {
        return noteRepository.lockVisible(noteId, userId).flatMap(id -> findFor(id, userId));
    }

    /**
     * Holds the note like {@link #findForChange}, for a change nobody made by hand, which has no person to check access
     * for.
     */
    @Transactional
    public void lockForChange(long noteId) {
        noteRepository.lockById(noteId);
    }

    /**
     * Moves the version of the note forward for a change nobody made by hand, such as an item the model moved out of
     * Inne: a polling app sees it, while no change badge lights up.
     */
    @Transactional
    public void bumpVersion(long noteId) {
        noteRepository.bumpVersion(noteId);
    }

    /**
     * The version of the note, which moves forward with every change of its name, its sharing or its items; empty
     * when the person may not reach the note.
     */
    @Transactional(readOnly = true)
    public Optional<Long> versionOf(long noteId, long userId) {
        return noteRepository.findVersionVisible(noteId, userId);
    }

    /**
     * For every note the person may reach that has items, by note id, what the note list shows of them. Notes without
     * items are missing; they take {@link NoteDigest#EMPTY}. One query for all the notes.
     */
    @Transactional(readOnly = true)
    public Map<Long, NoteDigest> digestsFor(long userId) {
        Map<Long, List<NoteDigest.Entry>> entries = noteRepository.findItemsOfVisibleNotes(userId).stream()
                .collect(Collectors.groupingBy(
                        NoteRepository.ItemRow::noteId,
                        Collectors.mapping(
                                row -> new NoteDigest.Entry(row.content(), row.done()), Collectors.toList())));
        Map<Long, NoteDigest> digests = new LinkedHashMap<>();
        entries.forEach((noteId, noteEntries) -> digests.put(noteId, NoteDigest.of(noteEntries)));
        return digests;
    }

    /** Notes the person may reach, newest first. */
    @Transactional(readOnly = true)
    public List<NoteResponse> listFor(long userId) {
        return noteRepository.findAllVisible(userId).stream()
                .map(note -> NoteResponse.from(note, userId))
                .toList();
    }

    /** The note, or empty when it does not exist or the person may not reach it. */
    @Transactional(readOnly = true)
    public Optional<NoteResponse> findFor(long noteId, long userId) {
        return noteRepository.findByIdVisible(noteId, userId).map(note -> NoteResponse.from(note, userId));
    }

    /**
     * Who can have written the note's items, by person id: its owner and the owner's current partner, whether the note
     * is shared or not, so items keep their author when sharing is switched off. Empty when the person may not reach
     * the note. A former partner is not among them, so their items show no author.
     */
    @Transactional(readOnly = true)
    public Map<Long, PersonResponse> authorsFor(long noteId, long userId) {
        return noteRepository.findPeopleOfNote(noteId, userId).stream()
                .collect(Collectors.toMap(PersonRow::userId, row -> toResponse(row, userId)));
    }

    /**
     * For every note the person may reach, by note id, who sees it: the owner first, then the partner while the note
     * is shared. One query for all the notes, so the note list does not ask once per row.
     */
    @Transactional(readOnly = true)
    public Map<Long, List<PersonResponse>> peopleByNoteFor(long userId) {
        Map<Long, List<PersonRow>> rows = noteRepository.findPeopleOfVisibleNotes(userId).stream()
                .collect(Collectors.groupingBy(
                        PersonRow::noteId, LinkedHashMap::new, Collectors.toCollection(ArrayList::new)));
        Map<Long, List<PersonResponse>> people = new LinkedHashMap<>();
        rows.forEach((noteId, noteRows) -> people.put(
                noteId,
                noteRows.stream()
                        .sorted(OWNER_FIRST)
                        .map(row -> toResponse(row, userId))
                        .toList()));
        return people;
    }

    private static PersonResponse toResponse(PersonRow row, long viewerId) {
        return PersonResponse.of(row.displayName(), row.email(), row.avatar(), row.userId() == viewerId, row.owner());
    }
}
