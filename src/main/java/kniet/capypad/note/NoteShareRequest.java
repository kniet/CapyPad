package kniet.capypad.note;

/**
 * The body of switching the sharing of a note with the owner's partner. The flag may arrive missing;
 * {@link NoteController} refuses that before {@link NoteService#changeSharing} is called.
 */
public record NoteShareRequest(Boolean shared) {}
