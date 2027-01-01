package kniet.capypad.item;

import kniet.capypad.category.Category;

/**
 * The body of adding items: one item per line, and the person's switches from the app's settings. It may arrive
 * missing; {@link ItemController} validates it before {@link ItemService} is called.
 *
 * @param merge whether a line repeating an item is merged into it ("Scalaj duplikaty"); on when missing
 * @param autoCategories whether the rule assigns categories ("Automatyczne kategorie"); on when missing, otherwise
 *     every new item goes to other
 * @param category the category the person picked for every line, or {@code null} to leave it to the switches above
 */
public record ItemCreateRequest(String content, Boolean merge, Boolean autoCategories, Category category) {

    boolean merging() {
        return merge == null || merge;
    }

    boolean categorizing() {
        return autoCategories == null || autoCategories;
    }
}
