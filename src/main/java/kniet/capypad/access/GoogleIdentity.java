package kniet.capypad.access;

/**
 * Who a verified Google ID token says the person is.
 *
 * @param subject the Google {@code sub}, stable for the account
 * @param email the {@code email} claim, or {@code null} when the token has none
 * @param emailVerified whether Google says the address belongs to the account
 * @param name the {@code name} claim, or {@code null}
 */
public record GoogleIdentity(String subject, String email, boolean emailVerified, String name) {}
