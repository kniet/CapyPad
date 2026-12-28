package kniet.capypad.access;

/**
 * The logged-in person as the settings show them.
 *
 * @param name the display name, or the e-mail address when there is none
 * @param partner the partner, or {@code null} for a person without one
 */
public record AccountResponse(String name, String email, Avatar avatar, PartnerResponse partner) {

    static AccountResponse of(User user, User partner) {
        return new AccountResponse(
                Person.nameOf(user),
                user.getEmail(),
                user.getAvatar(),
                partner == null ? null : PartnerResponse.from(partner));
    }
}
