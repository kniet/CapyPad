package kniet.capypad.note;

/**
 * The body of renaming a note. The name may arrive missing; {@link NoteController} validates it
 * before {@link NoteService#rename} is called.
 */
public record NoteRenameRequest(String name) {}
