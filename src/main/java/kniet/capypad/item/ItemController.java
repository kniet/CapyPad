package kniet.capypad.item;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import kniet.capypad.access.UserService;
import kniet.capypad.category.Category;
import kniet.capypad.config.ApiProblemException;
import kniet.capypad.item.ItemService.BatchProblem;
import kniet.capypad.note.NoteResponse;
import kniet.capypad.note.NoteService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The items of a note, grouped by category: listing them, previewing and adding a submission of one item per line,
 * editing the content and category of one item, deleting one and bringing a deleted one back.
 *
 * <p>An add merges a line that repeats an item into that item rather than storing it, unless the person switched
 * merging off; the answer says which items were added and which were merged into. The app splits what the person
 * typed at commas and line breaks and sends one line per item.
 *
 * <p>Opening a note records a visit, which the change flag of the note list compares new items with. The GET does not
 * record it, so that no GET changes the database: the app posts the visit once the items are shown. Every change
 * that answers with the whole list of items records the visit itself, with the instant taken before it read the
 * list, so an item the partner adds in between still counts as a change.
 *
 * <p>Access is always resolved first: a note or item the person cannot reach answers 404 on every route, before any
 * validation message could tell anything about it. An item the partner deletes between the moment an edit or a
 * delete reads it and the moment the change is flushed answers the same 404, as an item deleted earlier would: see
 * {@link #itemGoneDuringChange}.
 */
@RestController
public class ItemController {

    private static final Logger LOG = LoggerFactory.getLogger(ItemController.class);

    static final String EMPTY_MESSAGE = "Wpisz co najmniej jedną pozycję.";
    static final String TOO_MANY_LINES_MESSAGE =
            "Jednorazowo można dodać najwyżej " + ItemService.MAX_LINES_PER_BATCH + " pozycji.";
    static final String TOO_LONG_MESSAGE_FORMAT =
            "Pozycja %d: może mieć najwyżej " + ItemService.MAX_CONTENT_LENGTH + " znaków.";
    static final String CONTROL_CHARACTER_MESSAGE_FORMAT = "Pozycja %d: nie może zawierać znaków sterujących.";

    static final String EDIT_EMPTY_MESSAGE = "Wpisz treść pozycji.";
    static final String EDIT_TOO_LONG_MESSAGE =
            "Pozycja może mieć najwyżej " + ItemService.MAX_CONTENT_LENGTH + " znaków.";
    static final String EDIT_CONTROL_CHARACTER_MESSAGE = "Pozycja nie może zawierać znaków sterujących.";
    static final String CATEGORY_INVALID_MESSAGE = "Wybierz kategorię tej notatki.";

    private static final String CONTENT = "content";

    private final ItemService itemService;
    private final NoteService noteService;
    private final UserService userService;
    private final Clock clock;

    /**
     * Package-private on purpose: SpotBugs takes {@link ItemService#addAll} for a mutator by its name and would
     * report a public constructor storing the service as exposing internal state (EI_EXPOSE_REP2).
     */
    ItemController(ItemService itemService, NoteService noteService, UserService userService, Clock clock) {
        this.itemService = itemService;
        this.noteService = noteService;
        this.userService = userService;
        this.clock = clock;
    }

    /**
     * The note with its items; a note of someone else answers exactly like a note that does not exist, whatever
     * {@code If-None-Match} says. The answer carries its version as the {@code ETag}; sent back in
     * {@code If-None-Match} while nothing changed, it gets 304 without reading the items, which keeps polling an open
     * list cheap. Nothing is cached on the way: the app keeps the last answer itself.
     */
    @GetMapping("/api/notes/{noteId}/items")
    public ResponseEntity<NoteItemsResponse> items(
            Authentication authentication,
            @PathVariable long noteId,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        long userId = currentUserId(authentication);
        String current = found(itemService.versionFor(noteId, userId));
        if (matches(ifNoneMatch, current)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(etag(current))
                    .cacheControl(CacheControl.noStore())
                    .build();
        }
        NoteItemsResponse items = found(itemService.listFor(noteId, userId));
        return ResponseEntity.ok()
                .eTag(etag(items.version()))
                .cacheControl(CacheControl.noStore())
                .body(items);
    }

    /** Whether {@code If-None-Match} names the version, strong or weak, or is {@code *}. */
    static boolean matches(String ifNoneMatch, String version) {
        if (ifNoneMatch == null) {
            return false;
        }
        String wanted = etag(version);
        for (String tag : ifNoneMatch.split(",")) {
            String trimmed = tag.trim();
            if (trimmed.equals("*") || trimmed.equals(wanted) || trimmed.equals("W/" + wanted)) {
                return true;
            }
        }
        return false;
    }

    private static String etag(String version) {
        return "\"" + version + "\"";
    }

    /** Records that the person has seen the items of the note as they are now. */
    @PostMapping("/api/notes/{noteId}/visits")
    public ResponseEntity<Void> visit(Authentication authentication, @PathVariable long noteId) {
        long userId = currentUserId(authentication);
        // Taken before the access check reads anything, so it never runs ahead of what the person saw.
        Instant seenAt = Instant.now(clock);
        found(noteService.findFor(noteId, userId));
        noteService.recordVisit(noteId, userId, seenAt);
        return ResponseEntity.noContent().build();
    }

    /**
     * Adds one item per non-blank line, merging a line that repeats an item into it unless {@code merge} is off, and
     * answers with what was added and what was merged. Invalid input never reaches {@link ItemService#add}.
     */
    @PostMapping("/api/notes/{noteId}/items")
    public ItemAddResult add(
            Authentication authentication, @PathVariable long noteId, @RequestBody ItemCreateRequest request) {
        long userId = currentUserId(authentication);
        // Taken before the list is read, so an item the partner adds in between still counts as a change.
        Instant seenAt = Instant.now(clock);
        // Access before the message, so a note of someone else never answers with a validation message.
        NoteResponse note = found(noteService.findFor(noteId, userId));
        requirePickable(note, request.category());
        String rawContent = request.content();
        ItemService.batchProblem(rawContent).ifPresent(problem -> {
            throw contentRefused(problem);
        });
        ItemAddResult result = found(itemService.add(
                noteId, userId, rawContent, request.merging(), request.categorizing(), request.category()));
        noteService.recordVisit(noteId, userId, seenAt);
        return result;
    }

    /**
     * What adding {@code content} as one line would do: its category and the item it would merge into. Changes
     * nothing, so the app may ask as the person types. A POST only to keep the typed text out of the address, which
     * proxies write to their logs.
     */
    @PostMapping("/api/notes/{noteId}/items/preview")
    public ItemPreviewResponse preview(
            Authentication authentication, @PathVariable long noteId, @RequestBody ItemPreviewRequest request) {
        long userId = currentUserId(authentication);
        requirePickable(found(noteService.findFor(noteId, userId)), request.category());
        return found(itemService.preview(noteId, userId, request.content(), request.category()));
    }

    /**
     * Deprecated: the same preview with the text in the address. Only the installed apps up to 0.2.2 use it; remove it
     * once none of them is left.
     */
    @GetMapping("/api/notes/{noteId}/items/preview")
    public ItemPreviewResponse previewByQuery(
            Authentication authentication, @PathVariable long noteId, @RequestParam(defaultValue = "") String content) {
        long userId = currentUserId(authentication);
        return found(itemService.preview(noteId, userId, content));
    }

    /**
     * Brings a deleted item back with the content, category and state it had: the undo of a delete. A missing,
     * unknown or other type's category, and content the edit would refuse, answer 400 with a message.
     */
    @PostMapping("/api/notes/{noteId}/items/restore")
    public NoteItemsResponse restore(
            Authentication authentication, @PathVariable long noteId, @RequestBody ItemRestoreRequest request) {
        long userId = currentUserId(authentication);
        Instant seenAt = Instant.now(clock);
        NoteResponse note = found(noteService.findFor(noteId, userId));
        Category category = request.category();
        if (category == null || !category.belongsTo(note.type())) {
            throw ApiProblemException.invalid("category", "CATEGORY_INVALID", CATEGORY_INVALID_MESSAGE);
        }
        String rawContent = request.content();
        ItemService.contentProblem(rawContent).ifPresent(problem -> {
            throw editRefused(problem);
        });
        NoteItemsResponse restored =
                found(itemService.restore(noteId, userId, rawContent, category, Boolean.TRUE.equals(request.done())));
        noteService.recordVisit(noteId, userId, seenAt);
        return restored;
    }
    /**
     * Ticks the item off or back on when the body carries {@code done} alone. Otherwise stores the content and the
     * category of an item, and then {@code done} when it comes along. A missing or unknown category, or one of the
     * other note type, answers 400 with a message; so does content the add would refuse. Neither reaches
     * {@link ItemService#edit}.
     */
    @PatchMapping("/api/notes/{noteId}/items/{itemId}")
    public NoteItemsResponse edit(
            Authentication authentication,
            @PathVariable long noteId,
            @PathVariable long itemId,
            @RequestBody ItemEditRequest request) {
        long userId = currentUserId(authentication);
        Instant seenAt = Instant.now(clock);
        if (request.onlyTicks()) {
            // The service resolves access itself and ticks nothing out of reach.
            NoteItemsResponse ticked = found(itemService.setDone(noteId, itemId, userId, request.done()));
            noteService.recordVisit(noteId, userId, seenAt);
            return ticked;
        }
        // Both the note and the item are resolved before the category or the content is looked at, so an item out
        // of reach answers 404 whatever comes with it, never 400.
        NoteItemsResponse current = found(itemService.listFor(noteId, userId));
        if (!contains(current, itemId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        // An unknown value binds as null (spring.jackson.datatype.enum). A category of the other note type is refused
        // here rather than by catching the service's guard, so no other IllegalArgumentException from inside the
        // service can turn into a 400.
        Category category = request.category();
        if (category == null || !category.belongsTo(current.note().type())) {
            throw ApiProblemException.invalid("category", "CATEGORY_INVALID", CATEGORY_INVALID_MESSAGE);
        }
        String rawContent = request.content();
        ItemService.contentProblem(rawContent).ifPresent(problem -> {
            throw editRefused(problem);
        });
        NoteItemsResponse updated =
                found(itemService.edit(noteId, itemId, userId, rawContent, category, request.done()));
        noteService.recordVisit(noteId, userId, seenAt);
        return updated;
    }

    /** Deletes the item at once; the only refusal is the 404 for an item out of reach. */
    @DeleteMapping("/api/notes/{noteId}/items/{itemId}")
    public NoteItemsResponse delete(
            Authentication authentication, @PathVariable long noteId, @PathVariable long itemId) {
        long userId = currentUserId(authentication);
        Instant seenAt = Instant.now(clock);
        // The service resolves access itself and deletes nothing out of reach.
        NoteItemsResponse updated = found(itemService.delete(noteId, itemId, userId));
        noteService.recordVisit(noteId, userId, seenAt);
        return updated;
    }

    /** Deletes every item of the note at once, for both people; the only refusal is the 404 for a note out of reach. */
    @DeleteMapping("/api/notes/{noteId}/items")
    public NoteItemsResponse clear(Authentication authentication, @PathVariable long noteId) {
        long userId = currentUserId(authentication);
        Instant seenAt = Instant.now(clock);
        // The service resolves access itself and deletes nothing out of reach.
        NoteItemsResponse cleared = found(itemService.clear(noteId, userId));
        noteService.recordVisit(noteId, userId, seenAt);
        return cleared;
    }

    /**
     * An item deleted by the partner after an edit or a delete read it: the update or delete then hits no row,
     * which Hibernate reports, at the flush, as an optimistic locking failure. It answers the same 404 as an item
     * deleted earlier, carrying nothing of the exception.
     *
     * <p>Mapped here rather than in {@link ItemService}: the failure comes from inside its transaction, which is then
     * marked for rollback, so the service cannot turn it into an empty result.
     *
     * <p>It relies on items having no {@code @Version}: a row that is gone is the only way to get this failure. With a
     * version column, two edits of the same item would fail here too and would need a 409, not this 404. The resolved
     * exception is logged, since nothing else records it.
     */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> itemGoneDuringChange(ObjectOptimisticLockingFailureException exception) {
        LOG.info(
                "{} {} was deleted during a change; answering 404",
                exception.getPersistentClassName(),
                exception.getIdentifier());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ProblemDetail.forStatus(HttpStatus.NOT_FOUND));
    }

    private long currentUserId(Authentication authentication) {
        return userService.requireIdByGoogleSub(authentication.getName());
    }

    private static <T> T found(Optional<T> value) {
        return value.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Refuses a category picked for new items that the type of the note does not have; none picked is fine. */
    private static void requirePickable(NoteResponse note, Category picked) {
        if (picked != null && !picked.belongsTo(note.type())) {
            throw ApiProblemException.invalid("category", "CATEGORY_INVALID", CATEGORY_INVALID_MESSAGE);
        }
    }

    private static boolean contains(NoteItemsResponse items, long itemId) {
        return items.groups().stream().flatMap(group -> group.items().stream()).anyMatch(item -> item.id() == itemId);
    }

    /** The refusal of a submission of the add, naming the line at fault where there is one. */
    private static ApiProblemException contentRefused(BatchProblem problem) {
        // No default branch: a new problem must get its own message, not a 500 from the service.
        String message =
                switch (problem.kind()) {
                    case EMPTY -> EMPTY_MESSAGE;
                    case TOO_MANY_LINES -> TOO_MANY_LINES_MESSAGE;
                    case TOO_LONG -> TOO_LONG_MESSAGE_FORMAT.formatted(problem.lineNumber());
                    case CONTROL_CHARACTER -> CONTROL_CHARACTER_MESSAGE_FORMAT.formatted(problem.lineNumber());
                };
        return ApiProblemException.invalid(CONTENT, problem.kind().name(), message);
    }

    /** The refusal of the content of one edited item. */
    private static ApiProblemException editRefused(BatchProblem problem) {
        // No default branch: a new problem must get its own message, not a 500 from the service.
        String message =
                switch (problem.kind()) {
                    case EMPTY -> EDIT_EMPTY_MESSAGE;
                    case TOO_LONG -> EDIT_TOO_LONG_MESSAGE;
                    case CONTROL_CHARACTER -> EDIT_CONTROL_CHARACTER_MESSAGE;
                    case TOO_MANY_LINES ->
                        throw new IllegalStateException("The content of one item has no line count: " + problem);
                };
        return ApiProblemException.invalid(CONTENT, problem.kind().name(), message);
    }
}
