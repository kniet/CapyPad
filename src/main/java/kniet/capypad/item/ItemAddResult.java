package kniet.capypad.item;

import java.util.List;

/**
 * The outcome of adding a submission.
 *
 * @param items the note with all its items after the add
 * @param added the identifiers of the items the submission stored, in line order
 * @param merged the items that lines repeating them were merged into, each once, in the order of the first line
 *     merged into it
 */
public record ItemAddResult(NoteItemsResponse items, List<Long> added, List<ItemMergeResponse> merged) {

    public ItemAddResult {
        added = added == null ? List.of() : List.copyOf(added);
        merged = merged == null ? List.of() : List.copyOf(merged);
    }
}
