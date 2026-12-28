package kniet.capypad.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class AccessPropertiesTests {

    @Test
    void shouldAllowEmailWhenCaseAndWhitespaceDiffer() {
        AccessProperties properties = new AccessProperties(List.of("  Allowed@Example.com "));

        assertThat(properties.isAllowed(" ALLOWED@example.COM\t")).isTrue();
    }

    @Test
    void shouldDenyEmailWhenNotListed() {
        AccessProperties properties = new AccessProperties(List.of("allowed@example.com"));

        assertThat(properties.isAllowed("stranger@example.com")).isFalse();
    }

    @Test
    void shouldDenyWhenEmailIsNull() {
        AccessProperties properties = new AccessProperties(List.of("allowed@example.com"));

        assertThat(properties.isAllowed(null)).isFalse();
    }

    @Test
    void shouldFailWhenListIsEmpty() {
        assertThatThrownBy(() -> new AccessProperties(List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CAPYPAD_ALLOWED_EMAILS");
    }

    @Test
    void shouldFailWhenListHasOnlyBlankEntries() {
        assertThatThrownBy(() -> new AccessProperties(List.of("", "   ")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CAPYPAD_ALLOWED_EMAILS");
    }

    @Test
    void shouldFailWhenListIsUnresolvedPlaceholder() {
        assertThatThrownBy(() -> new AccessProperties(List.of("${CAPYPAD_ALLOWED_EMAILS}")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CAPYPAD_ALLOWED_EMAILS");
    }
}
