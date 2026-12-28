package kniet.capypad.item;

import kniet.capypad.category.Category;

/**
 * The body of bringing a deleted item back: what the item held when it was deleted. The content may arrive blank,
 * too long or with a control character, the category missing, unknown (bound as {@code null}) or of the other note
 * type; {@link ItemController} refuses all of those with a message. A missing {@code done} counts as not ticked off.
 */
public record ItemRestoreRequest(String content, Category category, Boolean done) {}
