package kniet.capypad.access;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import javax.crypto.SecretKey;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

/**
 * The app's own bearer tokens: a JWT signed with HS256 under {@link AuthProperties#jwtKey()}, whose {@code sub} is the
 * Google {@code sub} of the person, so {@code Authentication#getName()} gives the controllers the same value the
 * Google login used to.
 */
@Service
public class TokenService {

    static final String ISSUER = "capypad";

    private final JwtEncoder encoder;
    private final Duration validity;
    private final Clock clock;

    public TokenService(AuthProperties properties, Clock clock) {
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(properties.jwtKey()));
        this.validity = properties.tokenValidity();
        this.clock = clock;
    }

    /** A token for the person with this Google subject, valid for {@link AuthProperties#tokenValidity()}. */
    public TokenResponse issue(String googleSub) {
        Instant now = Instant.now(clock);
        Instant expiresAt = now.plus(validity);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(googleSub)
                .issuedAt(now)
                .expiresAt(expiresAt)
                .build();
        String token = encoder.encode(JwtEncoderParameters.from(
                        JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new TokenResponse(token, expiresAt);
    }

    /**
     * The decoder of the tokens {@link #issue} hands out: only HS256 under the same key, only from {@link #ISSUER},
     * only before they expire by {@code clock}.
     */
    public static JwtDecoder decoder(AuthProperties properties, Clock clock) {
        SecretKey key = properties.jwtKey();
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        JwtTimestampValidator timestamps = new JwtTimestampValidator();
        timestamps.setClock(clock);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(timestamps, new JwtIssuerValidator(ISSUER)));
        return decoder;
    }
}
