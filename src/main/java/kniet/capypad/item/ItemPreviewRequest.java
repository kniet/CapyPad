package kniet.capypad.item;

import kniet.capypad.category.Category;

/**
 * The body of previewing an add: the line as typed so far. It may arrive missing, which counts as blank. In the body
 * and not in the address, because addresses end up in the logs of the proxies on the way.
 *
 * @param category the category the person picked for the line, or {@code null} to leave it to the rule
 */
public record ItemPreviewRequest(String content, Category category) {}
