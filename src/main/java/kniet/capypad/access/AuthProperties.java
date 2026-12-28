package kniet.capypad.access;

import java.net.URI;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How the app logs people in: the Google clients whose ID tokens it accepts, and the key and lifetime of the tokens it
 * issues in return. Startup fails on a missing or unresolved value, like {@link AccessProperties}: the binder passes an
 * unset {@code ${...}} placeholder through as its literal text.
 *
 * @param googleClientIds the OAuth client IDs (Android, iOS, web) one of which must be the {@code aud} of a Google ID
 *     token
 * @param jwtSecret the Base64-encoded HMAC key, at least {@value #MIN_SECRET_BYTES} bytes, that signs the app's own
 *     tokens
 * @param tokenValidity how long an issued token stays valid; 30 days when not set
 * @param googleJwkSetUri where Google publishes the keys of its ID tokens; Google's own address when not set
 */
@ConfigurationProperties("capypad.auth")
public record AuthProperties(
        List<String> googleClientIds, String jwtSecret, Duration tokenValidity, URI googleJwkSetUri) {

    static final int MIN_SECRET_BYTES = 32;
    static final Duration DEFAULT_TOKEN_VALIDITY = Duration.ofDays(30);
    static final URI GOOGLE_JWK_SET_URI = URI.create("https://www.googleapis.com/oauth2/v3/certs");

    public AuthProperties {
        List<String> clientIds = googleClientIds == null
                ? List.of()
                : googleClientIds.stream()
                        .map(String::trim)
                        .filter(id -> !id.isEmpty())
                        .toList();
        if (clientIds.isEmpty() || clientIds.stream().anyMatch(id -> id.startsWith("${"))) {
            throw new IllegalStateException(
                    "CAPYPAD_GOOGLE_CLIENT_IDS is not set; no Google ID token could be accepted without it");
        }
        googleClientIds = List.copyOf(clientIds);
        jwtSecret = requireSecret(jwtSecret);
        tokenValidity = tokenValidity == null ? DEFAULT_TOKEN_VALIDITY : tokenValidity;
        if (tokenValidity.isZero() || tokenValidity.isNegative()) {
            throw new IllegalStateException("capypad.auth.token-validity must be positive");
        }
        googleJwkSetUri = googleJwkSetUri == null ? GOOGLE_JWK_SET_URI : googleJwkSetUri;
    }

    /** The HMAC-SHA256 key decoded from {@link #jwtSecret}. */
    SecretKey jwtKey() {
        return new SecretKeySpec(Base64.getDecoder().decode(jwtSecret), "HmacSHA256");
    }

    /** Leaves the secret out, so the properties can show up in a log or a failure report without it. */
    @Override
    public String toString() {
        return "AuthProperties[googleClientIds=" + googleClientIds + ", jwtSecret=***, tokenValidity=" + tokenValidity
                + ", googleJwkSetUri=" + googleJwkSetUri + "]";
    }

    private static String requireSecret(String secret) {
        String trimmed = secret == null ? "" : secret.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("${")) {
            throw new IllegalStateException(
                    "CAPYPAD_JWT_SECRET is not set; generate one with: openssl rand -base64 32");
        }
        byte[] key;
        try {
            key = Base64.getDecoder().decode(trimmed);
        } catch (IllegalArgumentException e) {
            // The message of the exception quotes a character of the secret, so it is not passed on.
            throw new IllegalStateException(
                    "CAPYPAD_JWT_SECRET is not Base64; generate one with: openssl rand -base64 32", null);
        }
        if (key.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("CAPYPAD_JWT_SECRET is shorter than " + MIN_SECRET_BYTES
                    + " bytes; generate one with: openssl rand -base64 32");
        }
        return trimmed;
    }
}
