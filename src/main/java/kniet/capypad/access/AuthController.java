package kniet.capypad.access;

import jakarta.servlet.http.HttpServletRequest;
import kniet.capypad.config.ApiProblemException;
import kniet.capypad.config.ClientAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The login of the app, the only public route: a Google ID token in, the app's own bearer token out. Everything else
 * under {@code /api} takes that token.
 */
@RestController
public class AuthController {

    static final String ID_TOKEN_REQUIRED_MESSAGE = "Brak tokenu logowania Google.";
    static final String ID_TOKEN_INVALID_MESSAGE = "Nie udało się potwierdzić logowania Google. Spróbuj ponownie.";
    static final String ACCESS_DENIED_MESSAGE = "To konto Google nie ma dostępu do CapyPada.";

    private static final Logger LOG = LoggerFactory.getLogger(AuthController.class);

    private final GoogleIdTokenVerifier googleIdTokenVerifier;
    private final AccountProvisioner accountProvisioner;
    private final TokenService tokenService;

    AuthController(
            GoogleIdTokenVerifier googleIdTokenVerifier,
            AccountProvisioner accountProvisioner,
            TokenService tokenService) {
        this.googleIdTokenVerifier = googleIdTokenVerifier;
        this.accountProvisioner = accountProvisioner;
        this.tokenService = tokenService;
    }

    /**
     * Answers 400 without a token, 401 when Google's signature or claims do not hold, 403 when the account may not log
     * in; otherwise records the login and issues a token. A refusal is logged with the client's address; why it was
     * refused is logged where that was decided.
     */
    @PostMapping("/api/auth/google")
    public TokenResponse google(@RequestBody TokenCreateRequest request, HttpServletRequest httpRequest) {
        if (request.idToken() == null || request.idToken().isBlank()) {
            logRefusal("ID_TOKEN_REQUIRED", httpRequest);
            throw ApiProblemException.invalid("idToken", "ID_TOKEN_REQUIRED", ID_TOKEN_REQUIRED_MESSAGE);
        }
        GoogleIdentity identity = googleIdTokenVerifier
                .verify(request.idToken())
                .orElseThrow(() ->
                        refused(HttpStatus.UNAUTHORIZED, "ID_TOKEN_INVALID", ID_TOKEN_INVALID_MESSAGE, httpRequest));
        User user = accountProvisioner
                .provision(identity)
                .orElseThrow(() -> refused(HttpStatus.FORBIDDEN, "ACCESS_DENIED", ACCESS_DENIED_MESSAGE, httpRequest));
        return tokenService.issue(user.getGoogleSub());
    }

    private static ApiProblemException refused(
            HttpStatus status, String code, String message, HttpServletRequest request) {
        logRefusal(code, request);
        return ApiProblemException.refused(status, code, message);
    }

    /** The address alone, from the source the rate limit trusts: no token and nothing about the person. */
    private static void logRefusal(String code, HttpServletRequest request) {
        LOG.warn("Login refused ({}) from {}", code, ClientAddress.forLog(request.getRemoteAddr()));
    }
}
