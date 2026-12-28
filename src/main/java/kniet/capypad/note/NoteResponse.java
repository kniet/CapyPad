package kniet.capypad.note;

/**
 * A note as seen by a person who may reach it.
 *
 * @param shared whether the owner's partner sees the note too
 * @param owned whether the person looking is the owner, the only one who may delete it
 */
public record NoteResponse(long id, String name, NoteType type, boolean shared, boolean owned) {

    static NoteResponse from(Note note, long viewerId) {
        return new NoteResponse(
                note.getId(), note.getName(), note.getType(), note.isShared(), note.getOwnerId() == viewerId);
    }
}
