package kniet.capypad.note;

import java.util.List;

/**
 * A row of the note list.
 *
 * @param changed whether the partner changed an item (added, edited, ticked or deleted one) since the person last
 *     opened the note
 * @param people who sees the note, for the avatars of the row: the owner first, then the partner while it is shared
 * @param openCount items not ticked off yet
 * @param preview the contents of the first {@value NoteDigest#PREVIEW_SIZE} open items, in list order
 * @param contents the contents of all items, so the app can search them without asking again
 */
public record NoteSummaryResponse(
        long id,
        String name,
        NoteType type,
        boolean shared,
        boolean owned,
        boolean changed,
        List<PersonResponse> people,
        int itemCount,
        int openCount,
        List<String> preview,
        List<String> contents) {

    public NoteSummaryResponse {
        people = List.copyOf(people);
        preview = List.copyOf(preview);
        contents = List.copyOf(contents);
    }

    static NoteSummaryResponse of(NoteResponse note, boolean changed, List<PersonResponse> people, NoteDigest digest) {
        return new NoteSummaryResponse(
                note.id(),
                note.name(),
                note.type(),
                note.shared(),
                note.owned(),
                changed,
                people,
                digest.itemCount(),
                digest.openCount(),
                digest.preview(),
                digest.contents());
    }
}
