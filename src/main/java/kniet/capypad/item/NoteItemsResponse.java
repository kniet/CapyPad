package kniet.capypad.item;

import java.util.List;
import kniet.capypad.category.CategoryResponse;
import kniet.capypad.note.NoteResponse;
import kniet.capypad.note.PersonResponse;

/**
 * A note with its items grouped by category, as seen by a person who may reach it.
 *
 * @param version the version of what this answer shows, also sent as its {@code ETag}: the app sends it back in
 *     {@code If-None-Match} and gets 304 while nothing changed
 * @param people who can reach the note now or once it is shared: the owner first, then the owner's partner
 * @param groups the non-empty groups, in the category order of the pair
 * @param categories every category of the note type in the order of the pair, which feeds the group headings and
 *     the category choice of each item
 */
public record NoteItemsResponse(
        NoteResponse note,
        String version,
        List<PersonResponse> people,
        List<ItemGroupResponse> groups,
        List<CategoryResponse> categories) {

    public NoteItemsResponse {
        people = List.copyOf(people);
        groups = List.copyOf(groups);
        categories = List.copyOf(categories);
    }
}
