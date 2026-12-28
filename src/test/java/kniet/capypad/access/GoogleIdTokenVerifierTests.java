package kniet.capypad.access;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class GoogleIdTokenVerifierTests {

    private final GoogleIdTokens google = new GoogleIdTokens();
    private final GoogleIdTokenVerifier verifier = google.verifier(List.of("android-client", GoogleIdTokens.CLIENT_ID));

    @Test
    void shouldReturnIdentityWhenTokenIsValid() {
        String token = google.sign(GoogleIdTokens.claims("sub-1", "alice@example.com", true));

        assertThat(verifier.verify(token))
                .contains(new GoogleIdentity("sub-1", "alice@example.com", true, "Name of sub-1"));
    }

    @Test
    void shouldAcceptIssuerWithoutSchemeWhenGoogleUsesIt() {
        Map<String, Object> claims = GoogleIdTokens.claims("sub-1", "alice@example.com", true);
        claims.put("iss", "accounts.google.com");

        assertThat(verifier.verify(google.sign(claims))).isPresent();
    }

    @Test
    void shouldAcceptTokenWhenAudienceListHoldsOneOfOurClients() {
        Map<String, Object> claims = GoogleIdTokens.claims("sub-1", "alice@example.com", true);
        claims.put("aud", List.of("someone-else", "android-client"));

        assertThat(verifier.verify(google.sign(claims))).isPresent();
    }

    @Test
    void shouldReportUnverifiedWhenEmailVerifiedIsFalseOrMissing() {
        Map<String, Object> missing = GoogleIdTokens.claims("sub-1", "alice@example.com", true);
        missing.remove("email_verified");

        assertThat(verifier.verify(google.sign(GoogleIdTokens.claims("sub-1", "alice@example.com", false))))
                .hasValueSatisfying(
                        identity -> assertThat(identity.emailVerified()).isFalse());
        assertThat(verifier.verify(google.sign(missing)))
                .hasValueSatisfying(
                        identity -> assertThat(identity.emailVerified()).isFalse());
    }

    @Test
    void shouldReturnIdentityWithoutEmailWhenClaimIsMissing() {
        // The allow-list, not the verifier, refuses such an account.
        String token = google.sign(GoogleIdTokens.claims("sub-1", null, true));

        assertThat(verifier.verify(token))
                .hasValueSatisfying(identity -> assertThat(identity.email()).isNull());
    }

    @Test
    void shouldRefuseWhenAudienceIsAnotherClient() {
        Map<String, Object> claims = GoogleIdTokens.claims("sub-1", "alice@example.com", true);
        claims.put("aud", "client-of-another-app");

        assertThat(verifier.verify(google.sign(claims))).isEmpty();
    }

    @Test
    void shouldRefuseWhenIssuerIsNotGoogle() {
        Map<String, Object> claims = GoogleIdTokens.claims("sub-1", "alice@example.com", true);
        claims.put("iss", "https://accounts.google.com.evil.test");

        assertThat(verifier.verify(google.sign(claims))).isEmpty();
    }

    @Test
    void shouldRefuseWhenIssuerIsMissing() {
        Map<String, Object> claims = GoogleIdTokens.claims("sub-1", "alice@example.com", true);
        claims.remove("iss");

        assertThat(verifier.verify(google.sign(claims))).isEmpty();
    }

    @Test
    void shouldRefuseWhenTokenHasExpired() {
        Map<String, Object> claims = GoogleIdTokens.claims("sub-1", "alice@example.com", true);
        claims.put("iat", Instant.now().minusSeconds(7200));
        claims.put("exp", Instant.now().minusSeconds(3600));

        assertThat(verifier.verify(google.sign(claims))).isEmpty();
    }

    @Test
    void shouldRefuseWhenSubjectIsMissing() {
        Map<String, Object> claims = GoogleIdTokens.claims("sub-1", "alice@example.com", true);
        claims.remove("sub");

        assertThat(verifier.verify(google.sign(claims))).isEmpty();
    }

    @Test
    void shouldRefuseWhenSignedByAnotherKey() {
        String token = new GoogleIdTokens().sign(GoogleIdTokens.claims("sub-1", "alice@example.com", true));

        assertThat(verifier.verify(token)).isEmpty();
    }

    @Test
    void shouldRefuseWhenTokenIsMalformed() {
        assertThat(verifier.verify("not-a-jwt")).isEmpty();
    }

    @Test
    void shouldRefuseWhenTokenIsUnsigned() {
        Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
        String header = base64.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
        String payload = base64.encodeToString(("{\"iss\":\"https://accounts.google.com\",\"aud\":\""
                        + GoogleIdTokens.CLIENT_ID + "\",\"sub\":\"sub-1\",\"email\":\"alice@example.com\","
                        + "\"email_verified\":true,\"exp\":"
                        + Instant.now().plusSeconds(3600).getEpochSecond() + "}")
                .getBytes(StandardCharsets.UTF_8));

        assertThat(verifier.verify(header + "." + payload + ".")).isEmpty();
    }

    /** Google's key address served locally: the verifier the app uses, with its own fetching and limits. */
    @Test
    void shouldFetchKeysAtMostTwiceWhenManyTokensNameUnknownKey() throws Exception {
        AtomicInteger fetches = new AtomicInteger();
        HttpServer keys = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        keys.createContext("/", exchange -> {
            fetches.incrementAndGet();
            byte[] body = google.publishedKeys().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        keys.start();
        try {
            GoogleIdTokenVerifier fetching = new GoogleIdTokenVerifier(new AuthProperties(
                    List.of(GoogleIdTokens.CLIENT_ID),
                    Base64.getEncoder().encodeToString(new byte[AuthProperties.MIN_SECRET_BYTES]),
                    null,
                    URI.create("http://127.0.0.1:" + keys.getAddress().getPort() + "/certs")));
            Map<String, Object> claims = GoogleIdTokens.claims("sub-1", "alice@example.com", true);

            for (int i = 0; i < 20; i++) {
                assertThat(fetching.verify(google.sign(claims, "made-up-" + i))).isEmpty();
            }

            assertThat(fetches).hasValue(2);
            assertThat(fetching.verify(google.sign(claims))).isPresent();
        } finally {
            keys.stop(0);
        }
    }
}
