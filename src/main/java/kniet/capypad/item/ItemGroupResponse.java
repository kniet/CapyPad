package kniet.capypad.item;

import java.util.List;
import kniet.capypad.category.Category;

/** The items of one category, oldest first. */
public record ItemGroupResponse(Category category, List<ItemResponse> items) {

    public ItemGroupResponse {
        items = List.copyOf(items);
    }
}
