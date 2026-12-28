package kniet.capypad.item;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import kniet.capypad.note.NoteType;

/**
 * Items an add stored with automatic categories in {@link kniet.capypad.category.Category#OTHER}, because neither the
 * person's corrections nor the dictionary recognised them; {@link ItemAutoCategorizer} asks the model about them after
 * the add commits.
 *
 * @param people the owner of the note and their partner, if any, whose budget the model is asked on
 * @param items each item with the content it was stored with, in line order
 */
record ItemsLeftInOther(long noteId, NoteType type, Set<Long> people, List<Entry> items) {

    ItemsLeftInOther {
        Objects.requireNonNull(type, "type");
        people = Set.copyOf(people);
        items = List.copyOf(items);
    }

    /** One item and the content the model is asked about. */
    record Entry(long itemId, String content) {}
}
