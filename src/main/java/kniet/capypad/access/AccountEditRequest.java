package kniet.capypad.access;

/**
 * The body of changing the account. The avatar may arrive missing, and an unknown one arrives as {@code null};
 * {@link AccountController} refuses both before {@link AccountService#changeAvatar} is called.
 */
public record AccountEditRequest(Avatar avatar) {}
