package kniet.capypad.item;

import kniet.capypad.category.Category;

/**
 * What adding one line would do, for the hint above the field: the category the rule assigns it, and the item it
 * would be merged into.
 *
 * @param category the category the rule assigns within the note type; {@link Category#OTHER} when it recognises
 *     nothing
 * @param duplicate the first item of the note the line repeats, or {@code null} when it repeats none
 */
public record ItemPreviewResponse(Category category, Duplicate duplicate) {

    /** An item the previewed line repeats, and whether it is ticked off, so a merge would bring it back. */
    public record Duplicate(long id, String content, boolean done) {}
}
