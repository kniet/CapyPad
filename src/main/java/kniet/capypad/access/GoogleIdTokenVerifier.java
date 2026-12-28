package kniet.capypad.access;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.jwk.source.RateLimitReachedException;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.DefaultResourceRetriever;
import java.net.MalformedURLException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

/**
 * Checks a Google ID token the app got from the native Google Sign-In: signed with one of Google's published keys
 * (RS256), issued by Google, meant for one of our {@link AuthProperties#googleClientIds} and not expired. Who may log
 * in is not decided here but by {@link AccountProvisioner}.
 */
@Component
public class GoogleIdTokenVerifier {

    /** Google issues its ID tokens under both forms of its issuer. */
    static final Set<String> ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");

    private static final Duration KEY_FETCH_CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration KEY_FETCH_READ_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration KEY_FETCH_INTERVAL = Duration.ofSeconds(30);

    private static final Logger LOG = LoggerFactory.getLogger(GoogleIdTokenVerifier.class);

    private final JwtDecoder decoder;

    @Autowired
    public GoogleIdTokenVerifier(AuthProperties properties) {
        this(
                NimbusJwtDecoder.withJwkSource(googleKeys(properties.googleJwkSetUri()))
                        .build(),
                properties.googleClientIds());
    }

    /** Checks the signature with {@code decoder} and the claims against {@code clientIds}. */
    GoogleIdTokenVerifier(NimbusJwtDecoder decoder, List<String> clientIds) {
        decoder.setJwtValidator(validator(clientIds));
        this.decoder = decoder;
    }

    /**
     * Google's keys, cached for 5 minutes. A token naming a key that is not cached makes it fetch them again, as the
     * key may be new, but at most twice in {@link #KEY_FETCH_INTERVAL}: anyone can send tokens with made-up keys. The
     * source Spring Security makes from the address alone has no such limit and waits up to 30 seconds for Google.
     */
    private static JWKSource<SecurityContext> googleKeys(URI jwkSetUri) {
        try {
            return JWKSourceBuilder.create(
                            jwkSetUri.toURL(),
                            new DefaultResourceRetriever(
                                    Math.toIntExact(KEY_FETCH_CONNECT_TIMEOUT.toMillis()),
                                    Math.toIntExact(KEY_FETCH_READ_TIMEOUT.toMillis()),
                                    JWKSourceBuilder.DEFAULT_HTTP_SIZE_LIMIT))
                    .refreshAheadCache(false)
                    .rateLimited(KEY_FETCH_INTERVAL.toMillis())
                    .build();
        } catch (MalformedURLException e) {
            throw new IllegalStateException("capypad.auth.google-jwk-set-uri is not a URL", e);
        }
    }

    /**
     * The identity the token carries, or empty when the token is malformed, badly signed, from another issuer, for
     * another client or expired, or names an unknown key right after the keys were fetched. When Google's
     * keys cannot be fetched the {@code JwtException} propagates: that is not the token's fault.
     */
    public Optional<GoogleIdentity> verify(String idToken) {
        Jwt jwt;
        try {
            jwt = decoder.decode(idToken);
        } catch (BadJwtException e) {
            LOG.info("Google ID token refused: {}", e.getMessage());
            return Optional.empty();
        } catch (JwtException e) {
            if (e.getCause() instanceof RateLimitReachedException) {
                LOG.info("Google ID token refused: unknown key, and the keys were fetched a moment ago");
                return Optional.empty();
            }
            throw e;
        }
        return Optional.of(new GoogleIdentity(
                jwt.getSubject(),
                jwt.getClaimAsString("email"),
                Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified")),
                jwt.getClaimAsString("name")));
    }

    static OAuth2TokenValidator<Jwt> validator(List<String> clientIds) {
        Set<String> audiences = Set.copyOf(clientIds);
        return new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(),
                check(
                        jwt -> jwt.getClaimAsString("iss") != null && ISSUERS.contains(jwt.getClaimAsString("iss")),
                        "iss"),
                check(jwt -> isForOneOf(audiences, jwt.getAudience()), "aud"),
                check(jwt -> isPresent(jwt.getSubject()), "sub"));
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean isForOneOf(Set<String> clientIds, List<String> audience) {
        return audience != null && audience.stream().anyMatch(clientIds::contains);
    }

    private static OAuth2TokenValidator<Jwt> check(Predicate<Jwt> test, String claim) {
        OAuth2Error error =
                new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "The " + claim + " claim is not valid", null);
        return jwt -> test.test(jwt) ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(error);
    }
}
