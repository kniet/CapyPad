package kniet.capypad.access;

/**
 * Published inside the transaction that splits a pair, so what depended on the pair (the shared notes) can follow
 * before it commits. Both {@code users} rows are locked by then, but still name each other. The two ids are the people
 * who were partners.
 */
public record PartnersUnlinked(long firstId, long secondId) {}
