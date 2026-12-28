package kniet.capypad.note;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import kniet.capypad.access.UserService;
import kniet.capypad.config.ApiProblemException;
import kniet.capypad.note.NoteService.NameProblem;
import kniet.capypad.notification.ChangeNotificationService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The notes of the logged-in person: the list, creating a note, renaming, sharing and deleting one. The items of a
 * note belong to {@code ItemController}.
 *
 * <p>Access is always resolved first: a note the person cannot reach answers 404, exactly like a note that does not
 * exist, before any validation message could tell anything about it.
 */
@RestController
public class NoteController {

    static final String TYPE_REQUIRED_MESSAGE = "Wybierz typ notatki.";
    static final String NAME_TOO_LONG_MESSAGE = "Nazwa może mieć najwyżej " + NoteService.MAX_NAME_LENGTH + " znaków.";
    static final String NAME_CONTROL_CHARACTER_MESSAGE = "Nazwa nie może zawierać znaków sterujących.";
    static final String RENAME_EMPTY_MESSAGE = "Wpisz nazwę notatki.";
    static final String SHARED_REQUIRED_MESSAGE = "Wybierz, czy lista ma być wspólna.";
    static final String NO_PARTNER_MESSAGE = "Połącz się z partnerem w Ustawieniach.";
    static final String NOT_OWNER_MESSAGE = "Listę może usunąć tylko jej właściciel.";

    private static final String NAME = "name";

    private final NoteService noteService;
    private final UserService userService;
    private final ChangeNotificationService changeNotificationService;

    /**
     * Package-private on purpose, like {@code ItemController}: SpotBugs takes {@link NoteService#delete} for a mutator
     * by its name and would report a public constructor storing the service as exposing internal state
     * (EI_EXPOSE_REP2).
     */
    NoteController(
            NoteService noteService, UserService userService, ChangeNotificationService changeNotificationService) {
        this.noteService = noteService;
        this.userService = userService;
        this.changeNotificationService = changeNotificationService;
    }

    /** The notes of the person, newest first, each with who sees it, its items in short and the partner's changes. */
    @GetMapping("/api/notes")
    public List<NoteSummaryResponse> list(Authentication authentication) {
        long userId = currentUserId(authentication);
        List<NoteResponse> notes = noteService.listFor(userId);
        Set<Long> changedNoteIds = changeNotificationService.changedNoteIdsFor(userId);
        Map<Long, List<PersonResponse>> peopleByNote = noteService.peopleByNoteFor(userId);
        Map<Long, NoteDigest> digests = noteService.digestsFor(userId);
        return notes.stream()
                .map(note -> NoteSummaryResponse.of(
                        note,
                        changedNoteIds.contains(note.id()),
                        peopleByNote.getOrDefault(note.id(), List.of()),
                        digests.getOrDefault(note.id(), NoteDigest.EMPTY)))
                .toList();
    }

    /** Creates a note; a blank name gives it the default name of its type. Invalid input never reaches the service. */
    @PostMapping("/api/notes")
    public ResponseEntity<NoteResponse> create(Authentication authentication, @RequestBody NoteCreateRequest request) {
        long userId = currentUserId(authentication);
        // An unknown type binds as null too (spring.jackson.datatype.enum), so it gets the same message.
        if (request.type() == null) {
            throw ApiProblemException.invalid("type", "TYPE_REQUIRED", TYPE_REQUIRED_MESSAGE);
        }
        NoteService.nameProblem(NoteService.trimName(request.name())).ifPresent(problem -> {
            throw nameRefused(problem, null);
        });
        NoteResponse note = noteService.create(userId, request.type(), request.name());
        return ResponseEntity.created(URI.create("/api/notes/" + note.id())).body(note);
    }

    @GetMapping("/api/notes/{noteId}")
    public NoteResponse note(Authentication authentication, @PathVariable long noteId) {
        return found(noteService.findFor(noteId, currentUserId(authentication)));
    }

    /** Gives the note the sent name; a name the service would refuse never reaches {@link NoteService#rename}. */
    @PatchMapping("/api/notes/{noteId}")
    public NoteResponse rename(
            Authentication authentication, @PathVariable long noteId, @RequestBody NoteRenameRequest request) {
        long userId = currentUserId(authentication);
        // Access before the message, so a note of someone else never answers with a validation message.
        found(noteService.findFor(noteId, userId));
        Optional<NameProblem> problem = NoteService.renameProblem(NoteService.trimName(request.name()));
        if (problem.isPresent()) {
            throw nameRefused(problem.get(), RENAME_EMPTY_MESSAGE);
        }
        // The note may have gone since the check above; the service then changes nothing.
        return found(noteService.rename(noteId, userId, request.name()));
    }

    /**
     * Switches the sharing of the note with the owner's partner and answers with the note as it is now: 409 when it is
     * switched on without a partner. A partner who switches it off answers with the note they can no longer reach, so
     * the app knows to leave it.
     */
    @PutMapping("/api/notes/{noteId}/sharing")
    public NoteResponse share(
            Authentication authentication, @PathVariable long noteId, @RequestBody NoteShareRequest request) {
        long userId = currentUserId(authentication);
        NoteResponse before = found(noteService.findFor(noteId, userId));
        if (request.shared() == null) {
            throw ApiProblemException.invalid("shared", "SHARED_REQUIRED", SHARED_REQUIRED_MESSAGE);
        }
        boolean shared = request.shared();
        return switch (noteService.changeSharing(noteId, userId, shared)) {
            case CHANGED -> new NoteResponse(before.id(), before.name(), before.type(), shared, before.owned());
            case NOT_FOUND -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            case NO_PARTNER -> throw ApiProblemException.refused(HttpStatus.CONFLICT, "NO_PARTNER", NO_PARTNER_MESSAGE);
        };
    }

    /** Deletes the note for both people; 404 for a note out of reach, 403 for the partner, who may not delete it. */
    @DeleteMapping("/api/notes/{noteId}")
    public ResponseEntity<Void> delete(Authentication authentication, @PathVariable long noteId) {
        return switch (noteService.delete(noteId, currentUserId(authentication))) {
            case DELETED -> ResponseEntity.noContent().build();
            case NOT_FOUND -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            case NOT_OWNER -> throw ApiProblemException.refused(HttpStatus.FORBIDDEN, "NOT_OWNER", NOT_OWNER_MESSAGE);
        };
    }

    private long currentUserId(Authentication authentication) {
        return userService.requireIdByGoogleSub(authentication.getName());
    }

    /** {@code emptyMessage} is the message of an empty name, which only a rename can send. */
    private static ApiProblemException nameRefused(NameProblem problem, String emptyMessage) {
        // No default branch: a new problem must get its own message, not a 500 from the service.
        String message =
                switch (problem) {
                    case TOO_LONG -> NAME_TOO_LONG_MESSAGE;
                    case CONTROL_CHARACTER -> NAME_CONTROL_CHARACTER_MESSAGE;
                    case EMPTY -> {
                        if (emptyMessage == null) {
                            throw new IllegalStateException("A new note has no empty name: " + problem);
                        }
                        yield emptyMessage;
                    }
                };
        return ApiProblemException.invalid(NAME, "NAME_" + problem.name(), message);
    }

    private static <T> T found(Optional<T> value) {
        return value.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
