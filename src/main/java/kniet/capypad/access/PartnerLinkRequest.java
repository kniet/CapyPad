package kniet.capypad.access;

/**
 * The body of linking with a partner by their e-mail address. The address may arrive missing;
 * {@link AccountController} refuses a blank one before {@link AccountService#link} is called.
 */
public record PartnerLinkRequest(String email) {}
