package kniet.capypad.note;

import java.util.List;

/**
 * What the note list shows of a note's items: how many there are, how many are still open, the first open ones as a
 * preview, and every content, so the app can search the items without asking again.
 *
 * @param openCount items not ticked off yet
 * @param preview the contents of the first {@value #PREVIEW_SIZE} open items, in list order
 * @param contents the contents of all items, in list order, done or not
 */
public record NoteDigest(int itemCount, int openCount, List<String> preview, List<String> contents) {

    /** How many open items the row of the note list previews, as the design does. */
    public static final int PREVIEW_SIZE = 3;

    /** The digest of a note without items. */
    public static final NoteDigest EMPTY = new NoteDigest(0, 0, List.of(), List.of());

    public NoteDigest {
        preview = List.copyOf(preview);
        contents = List.copyOf(contents);
    }

    /** One item as the digest needs it. */
    public record Entry(String content, boolean done) {}

    /** The digest of the entries, which come in list order. */
    public static NoteDigest of(List<Entry> entries) {
        List<String> open = entries.stream()
                .filter(entry -> !entry.done())
                .map(Entry::content)
                .toList();
        return new NoteDigest(
                entries.size(),
                open.size(),
                open.subList(0, Math.min(PREVIEW_SIZE, open.size())),
                entries.stream().map(Entry::content).toList());
    }
}
