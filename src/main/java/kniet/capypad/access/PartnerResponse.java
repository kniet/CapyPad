package kniet.capypad.access;

/** The partner as the settings show them. */
public record PartnerResponse(String name, String email, Avatar avatar) {

    static PartnerResponse from(User partner) {
        return new PartnerResponse(Person.nameOf(partner), partner.getEmail(), partner.getAvatar());
    }
}
