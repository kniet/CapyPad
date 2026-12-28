package kniet.capypad.item;

/**
 * An item that a line of an add was merged into, instead of storing the line as a new item.
 *
 * @param id the item
 * @param content the item's content, as the toast names it
 * @param restored whether the merge brought the item back onto the list from the ticked off ones
 */
public record ItemMergeResponse(long id, String content, boolean restored) {}
