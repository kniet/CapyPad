package kniet.capypad.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

class TokenServiceTests {

    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private static final String SUB = "google-sub-123";

    private final AuthProperties properties =
            new AuthProperties(List.of("web"), AuthPropertiesTests.SECRET, Duration.ofDays(30), null);
    private final TokenService service = new TokenService(properties, clockAt(NOW));

    @Test
    void shouldIssueTokenWithSubjectIssuerAndThirtyDayExpiryWhenAsked() {
        TokenResponse issued = service.issue(SUB);

        Jwt jwt = decoderAt(NOW.plusSeconds(1)).decode(issued.token());
        assertThat(jwt.getSubject()).isEqualTo(SUB);
        assertThat(jwt.getClaimAsString("iss")).isEqualTo("capypad");
        assertThat(jwt.getIssuedAt()).isEqualTo(NOW);
        assertThat(jwt.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(30)));
        assertThat(issued.expiresAt()).isEqualTo(jwt.getExpiresAt());
        assertThat(jwt.getHeaders()).containsEntry("alg", "HS256");
    }

    @Test
    void shouldRefuseTokenWhenItHasExpired() {
        String token = service.issue(SUB).token();

        // Past the expiry and the default clock skew of 60 seconds.
        JwtDecoder later = decoderAt(NOW.plus(Duration.ofDays(30)).plusSeconds(61));

        assertThatThrownBy(() -> later.decode(token)).isInstanceOf(BadJwtException.class);
    }

    @Test
    void shouldRefuseTokenWhenSignedWithAnotherKey() {
        AuthProperties other = new AuthProperties(
                List.of("web"),
                Base64.getEncoder()
                        .encodeToString("another-key-of-at-least-32-bytes!".getBytes(StandardCharsets.UTF_8)),
                null,
                null);
        String token = new TokenService(other, clockAt(NOW)).issue(SUB).token();

        assertThatThrownBy(() -> decoderAt(NOW).decode(token)).isInstanceOf(BadJwtException.class);
    }

    @Test
    void shouldRefuseTokenWhenIssuerIsNotCapypad() {
        String token = encode(properties, MacAlgorithm.HS256, "someone-else");

        assertThatThrownBy(() -> decoderAt(NOW).decode(token)).isInstanceOf(BadJwtException.class);
    }

    @Test
    void shouldRefuseTokenWhenSignedWithOtherMacAlgorithm() {
        // HS512 needs a key of 64 bytes; the decoder under that same key still takes HS256 only.
        AuthProperties longKey = new AuthProperties(
                List.of("web"),
                "a2tra2tra2tra2tra2tra2tra2tra2tra2tra2tra2tra2tra2tra2tra2tra2tra2tra2tra2tra2tra2traw==",
                null,
                null);
        String token = encode(longKey, MacAlgorithm.HS512, TokenService.ISSUER);

        assertThatThrownBy(() -> TokenService.decoder(longKey, clockAt(NOW)).decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void shouldRefuseTokenWhenUnsigned() {
        Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
        String header = base64.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
        String payload = base64.encodeToString(("{\"iss\":\"capypad\",\"sub\":\"" + SUB + "\",\"exp\":"
                        + NOW.plusSeconds(3600).getEpochSecond() + "}")
                .getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> decoderAt(NOW).decode(header + "." + payload + "."))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void shouldRefuseTokenWhenSignedWithRsaKey() {
        // A Google ID token is RS256; it must never pass for one of ours, even with our issuer.
        Map<String, Object> claims = GoogleIdTokens.claims(SUB, "alice@example.com", true);
        claims.put("iss", TokenService.ISSUER);
        String token = new GoogleIdTokens().sign(claims);

        assertThatThrownBy(() -> decoderAt(NOW).decode(token)).isInstanceOf(BadJwtException.class);
    }

    private static String encode(AuthProperties keyHolder, MacAlgorithm algorithm, String issuer) {
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(keyHolder.jwtKey()));
        return encoder.encode(
                        JwtEncoderParameters.from(JwsHeader.with(algorithm).build(), claims(issuer)))
                .getTokenValue();
    }

    private static JwtClaimsSet claims(String issuer) {
        return JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(SUB)
                .issuedAt(NOW)
                .expiresAt(NOW.plusSeconds(3600))
                .build();
    }

    private JwtDecoder decoderAt(Instant instant) {
        return TokenService.decoder(properties, clockAt(instant));
    }

    private static Clock clockAt(Instant instant) {
        return Clock.fixed(instant, ZoneOffset.UTC);
    }
}
