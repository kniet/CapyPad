package kniet.capypad.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuthPropertiesTests {

    /** Base64 of exactly 32 bytes. */
    static final String SECRET = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";

    @Test
    void shouldTrimClientIdsAndDropBlankOnesWhenBound() {
        AuthProperties properties = new AuthProperties(List.of(" android ", "", "web"), SECRET, null, null);

        assertThat(properties.googleClientIds()).containsExactly("android", "web");
    }

    @Test
    void shouldFailWhenClientIdsAreMissing() {
        assertThatThrownBy(() -> new AuthProperties(null, SECRET, null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CAPYPAD_GOOGLE_CLIENT_IDS");
        assertThatThrownBy(() -> new AuthProperties(List.of(" "), SECRET, null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CAPYPAD_GOOGLE_CLIENT_IDS");
    }

    @Test
    void shouldFailWhenClientIdsAreUnresolvedPlaceholder() {
        assertThatThrownBy(() -> new AuthProperties(List.of("${CAPYPAD_GOOGLE_CLIENT_IDS}"), SECRET, null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CAPYPAD_GOOGLE_CLIENT_IDS");
    }

    @Test
    void shouldFailWhenSecretIsMissingOrUnresolvedPlaceholder() {
        for (String secret : Arrays.asList(null, " ", "${CAPYPAD_JWT_SECRET}")) {
            assertThatThrownBy(() -> new AuthProperties(List.of("web"), secret, null, null))
                    .as("secret %s", secret)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("CAPYPAD_JWT_SECRET is not set");
        }
    }

    @Test
    void shouldFailWithoutQuotingSecretWhenSecretIsNotBase64() {
        String secret = "not base64 at all: ł!";

        assertThatThrownBy(() -> new AuthProperties(List.of("web"), secret, null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not Base64")
                .hasNoCause()
                .message()
                .doesNotContain("ł")
                .doesNotContain("!");
    }

    @Test
    void shouldFailWhenSecretIsShorterThan32Bytes() {
        // Base64 of 31 bytes.
        String secret = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZQ==";

        assertThatThrownBy(() -> new AuthProperties(List.of("web"), secret, null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("shorter than 32 bytes");
    }

    @Test
    void shouldUseDefaultsWhenValidityAndJwkSetUriAreNotSet() {
        AuthProperties properties = new AuthProperties(List.of("web"), SECRET, null, null);

        assertThat(properties.tokenValidity()).isEqualTo(Duration.ofDays(30));
        assertThat(properties.googleJwkSetUri()).isEqualTo(URI.create("https://www.googleapis.com/oauth2/v3/certs"));
    }

    @Test
    void shouldFailWhenValidityIsNotPositive() {
        assertThatThrownBy(() -> new AuthProperties(List.of("web"), SECRET, Duration.ZERO, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("token-validity");
    }

    @Test
    void shouldDecodeSecretIntoHmacKeyWhenAsked() {
        AuthProperties properties = new AuthProperties(List.of("web"), " " + SECRET + " ", null, null);

        assertThat(properties.jwtKey().getAlgorithm()).isEqualTo("HmacSHA256");
        assertThat(properties.jwtKey().getEncoded()).hasSize(32);
    }

    @Test
    void shouldLeaveSecretOutWhenPrinted() {
        AuthProperties properties = new AuthProperties(List.of("web"), SECRET, null, null);

        assertThat(properties.toString()).doesNotContain(SECRET).contains("web");
    }
}
