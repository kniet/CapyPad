package kniet.capypad.item;

import kniet.capypad.category.Category;

/**
 * The body of changing one item: either {@code done} alone, which ticks the item off or back on, or the new content
 * and the chosen category, optionally with {@code done}. The content may arrive blank, too long or with a control
 * character; the category missing, unknown (bound as {@code null}) or of the other note type. {@link ItemController}
 * refuses all of those with a message.
 */
public record ItemEditRequest(String content, Category category, Boolean done) {

    /**
     * Whether the body only ticks the item: no content and no category. An unknown category binds as {@code null}, so
     * it counts as missing here.
     */
    boolean onlyTicks() {
        return done != null && content == null && category == null;
    }
}
