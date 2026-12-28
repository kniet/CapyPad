package kniet.capypad.category;

import java.util.List;
import java.util.Objects;
import kniet.capypad.note.NoteType;

/**
 * A new order of every category of one note type. An unknown category name binds as {@code null}
 * (spring.jackson.datatype.enum) and is dropped here, so the order misses a category and {@link
 * CategoryOrderController} refuses it.
 */
public record CategoryOrderUpdateRequest(NoteType type, List<Category> categories) {

    public CategoryOrderUpdateRequest {
        categories = categories == null
                ? List.of()
                : List.copyOf(categories.stream().filter(Objects::nonNull).toList());
    }
}
