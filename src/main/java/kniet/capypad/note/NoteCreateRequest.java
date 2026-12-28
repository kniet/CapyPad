package kniet.capypad.note;

/**
 * The body of creating a note. Either field may arrive missing, and an unknown type arrives as {@code null};
 * {@link NoteController} validates them before {@link NoteService} is called.
 */
public record NoteCreateRequest(String name, NoteType type) {}
