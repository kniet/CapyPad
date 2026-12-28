package kniet.capypad.access;

import kniet.capypad.config.ApiProblemException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The account of the logged-in person, as the settings show it: the avatar and the partner. A single resource under
 * {@code /api/account}, since every person has exactly one.
 */
@RestController
public class AccountController {

    static final String AVATAR_REQUIRED_MESSAGE = "Wybierz awatar.";
    static final String EMAIL_REQUIRED_MESSAGE = "Wpisz adres e-mail.";
    static final String EMAIL_TOO_LONG_MESSAGE =
            "Adres może mieć najwyżej " + AccountService.MAX_EMAIL_LENGTH + " znaków.";
    static final String SELF_MESSAGE = "To Twój własny adres.";
    static final String ALREADY_PAIRED_MESSAGE = "Masz już partnera. Najpierw się rozłącz.";
    static final String NOT_ALLOWED_MESSAGE = "Ten adres nie ma dostępu do CapyPad.";
    static final String NOT_REGISTERED_MESSAGE = "Ta osoba musi najpierw raz zalogować się do CapyPad.";
    static final String PARTNER_TAKEN_MESSAGE = "Ta osoba jest już połączona z kimś innym.";

    private final AccountService accountService;
    private final UserService userService;

    /** Package-private on purpose, like {@code NoteController}: SpotBugs EI_EXPOSE_REP2. */
    AccountController(AccountService accountService, UserService userService) {
        this.accountService = accountService;
        this.userService = userService;
    }

    @GetMapping("/api/account")
    public AccountResponse account(Authentication authentication) {
        return accountService.find(currentUserId(authentication));
    }

    /** Changes the avatar; a missing or unknown animal answers 400. */
    @PatchMapping("/api/account")
    public AccountResponse edit(Authentication authentication, @RequestBody AccountEditRequest request) {
        long userId = currentUserId(authentication);
        // An unknown animal binds as null too (spring.jackson.datatype.enum), so it gets the same message.
        if (request.avatar() == null) {
            throw ApiProblemException.invalid("avatar", "AVATAR_REQUIRED", AVATAR_REQUIRED_MESSAGE);
        }
        accountService.changeAvatar(userId, request.avatar());
        return accountService.find(userId);
    }

    /**
     * Links the person with the owner of the sent address and answers with the account, partner included. Linking
     * with the present partner again succeeds; every other refusal answers 422 for an address that cannot be a partner
     * and 409 when one of the two already has another partner.
     */
    @PutMapping("/api/account/partner")
    public AccountResponse link(Authentication authentication, @RequestBody PartnerLinkRequest request) {
        long userId = currentUserId(authentication);
        AccountService.emailProblem(request.email()).ifPresent(problem -> {
            throw switch (problem) {
                case EMPTY -> ApiProblemException.invalid("email", "EMAIL_REQUIRED", EMAIL_REQUIRED_MESSAGE);
                case TOO_LONG -> ApiProblemException.invalid("email", "EMAIL_TOO_LONG", EMAIL_TOO_LONG_MESSAGE);
            };
        });
        return switch (accountService.link(userId, request.email())) {
            case LINKED -> accountService.find(userId);
            case SELF -> throw unprocessable("SELF", SELF_MESSAGE);
            case NOT_ALLOWED -> throw unprocessable("NOT_ALLOWED", NOT_ALLOWED_MESSAGE);
            case NOT_REGISTERED -> throw unprocessable("NOT_REGISTERED", NOT_REGISTERED_MESSAGE);
            case ALREADY_PAIRED ->
                throw ApiProblemException.refused(HttpStatus.CONFLICT, "ALREADY_PAIRED", ALREADY_PAIRED_MESSAGE);
            case PARTNER_TAKEN ->
                throw ApiProblemException.refused(HttpStatus.CONFLICT, "PARTNER_TAKEN", PARTNER_TAKEN_MESSAGE);
        };
    }

    /** Splits the pair; shared notes go back to their owners. Answers 204 also for a person without a partner. */
    @DeleteMapping("/api/account/partner")
    public ResponseEntity<Void> unlink(Authentication authentication) {
        accountService.unlink(currentUserId(authentication));
        return ResponseEntity.noContent().build();
    }

    private long currentUserId(Authentication authentication) {
        return userService.requireIdByGoogleSub(authentication.getName());
    }

    private static ApiProblemException unprocessable(String code, String message) {
        return ApiProblemException.refused(HttpStatus.UNPROCESSABLE_CONTENT, code, message);
    }
}
