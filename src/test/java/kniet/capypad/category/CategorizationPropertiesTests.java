package kniet.capypad.category;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class CategorizationPropertiesTests {

    private static final String URL = "https://ai.example/v1";

    @Test
    void shouldFallBackToDefaultsWhenNothingIsSet() {
        CategorizationProperties properties = new CategorizationProperties(null, null, null, null);

        assertThat(properties.aiBaseUrl()).isEmpty();
        assertThat(properties.aiApiKey()).isEmpty();
        assertThat(properties.aiModel()).isEqualTo("@cf/google/gemma-4-26b-a4b-it");
        assertThat(properties.aiTimeout()).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void shouldFallBackToDefaultModelWhenModelIsBlank() {
        assertThat(new CategorizationProperties(URL, "key", "  ", null).aiModel())
                .isEqualTo("@cf/google/gemma-4-26b-a4b-it");
        assertThat(new CategorizationProperties(URL, "key", " local-model ", null).aiModel())
                .isEqualTo("local-model");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "${CAPYPAD_AI_BASE_URL}"})
    void shouldBeOffWhenBaseUrlIsMissingBlankOrUnresolvedPlaceholder(String baseUrl) {
        assertThat(new CategorizationProperties(baseUrl, "key", null, null).aiEnabled())
                .isFalse();
    }

    @Test
    void shouldBeOnWithoutKeyWhenOnlyBaseUrlIsSet() {
        CategorizationProperties properties =
                new CategorizationProperties(" http://localhost:11434/v1/ ", "${CAPYPAD_AI_API_KEY}", null, null);

        assertThat(properties.aiEnabled()).isTrue();
        assertThat(properties.aiBaseUrl()).isEqualTo("http://localhost:11434/v1");
        assertThat(properties.aiApiKey()).isEmpty();
    }

    @Test
    void shouldStripKeyWhenItHasSpacesAround() {
        assertThat(new CategorizationProperties(URL, " secret ", null, null).aiApiKey())
                .isEqualTo("secret");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "ai.example/v1",
                "ftp://ai.example/v1",
                "https:///v1",
                "https://ai.example/accounts/{account_id}/ai/v1",
                "https://ai.example/accounts/<account-id>/ai/v1"
            })
    void shouldRefuseBaseUrlWithoutRepeatingItWhenItIsNotHttpUrl(String baseUrl) {
        assertThatThrownBy(() -> new CategorizationProperties(baseUrl, "key", null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ai-base-url")
                .hasMessageNotContaining(baseUrl);
    }

    @Test
    void shouldRefuseTimeoutWhenItIsZeroOrNegative() {
        assertThatThrownBy(() -> new CategorizationProperties(URL, "key", null, Duration.ZERO))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ai-timeout");
        assertThatThrownBy(() -> new CategorizationProperties(URL, "key", null, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldKeepKeyAndAddressOutOfToStringWhenTheyAreSet() {
        assertThat(new CategorizationProperties("https://ai.example/accounts/abc123/v1", "secret", null, null)
                        .toString())
                .doesNotContain("secret")
                .doesNotContain("abc123")
                .contains("aiApiKey=***");
    }
}
