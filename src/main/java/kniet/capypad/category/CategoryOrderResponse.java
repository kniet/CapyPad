package kniet.capypad.category;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kniet.capypad.note.NoteType;

/**
 * The order of the category groups on lists of one type.
 *
 * @param counts how many items each category holds on the lists of the type the person can reach, by category id
 */
public record CategoryOrderResponse(NoteType type, List<CategoryResponse> categories, Map<String, Integer> counts) {

    public CategoryOrderResponse {
        categories = List.copyOf(categories);
        counts = Collections.unmodifiableMap(new LinkedHashMap<>(counts));
    }

    static CategoryOrderResponse of(NoteType type, List<Category> order, Map<Category, Integer> counts) {
        Map<String, Integer> byId = new LinkedHashMap<>();
        counts.forEach((category, count) -> byId.put(category.name(), count));
        return new CategoryOrderResponse(
                type, order.stream().map(CategoryResponse::of).toList(), byId);
    }
}
