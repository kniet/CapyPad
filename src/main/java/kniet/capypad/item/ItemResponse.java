package kniet.capypad.item;

import kniet.capypad.category.Category;
import kniet.capypad.note.PersonResponse;

/**
 * An item as shown on the note page.
 *
 * @param author the person who wrote the current content: whoever last changed it, or whoever added the item; {@code
 *     null} when that person is neither the owner nor the owner's current partner (a former partner), so the item
 *     then simply shows no author
 * @param edited whether the author changed the content rather than added the item
 * @param done whether the item is ticked off
 */
public record ItemResponse(
        long id, String content, Category category, PersonResponse author, boolean edited, boolean done) {

    /** The item shown under {@code shownCategory}, which may differ from its stored category. */
    static ItemResponse from(Item item, Category shownCategory, PersonResponse author) {
        return new ItemResponse(
                item.getId(),
                item.getContent(),
                shownCategory,
                author,
                item.getContentEditedBy() != null,
                item.isDone());
    }
}
