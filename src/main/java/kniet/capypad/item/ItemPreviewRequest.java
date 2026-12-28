package kniet.capypad.item;

/**
 * The body of previewing an add: the line as typed so far. It may arrive missing, which counts as blank. In the body
 * and not in the address, because addresses end up in the logs of the proxies on the way.
 */
public record ItemPreviewRequest(String content) {}
