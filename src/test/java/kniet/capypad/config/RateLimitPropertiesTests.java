package kniet.capypad.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class RateLimitPropertiesTests {

    @Test
    void shouldUseDefaultsWhenNothingIsSet() {
        RateLimitProperties bound = new Binder(new MapConfigurationPropertySource())
                .bindOrCreate("capypad.rate-limit", RateLimitProperties.class);

        assertThat(bound).isEqualTo(new RateLimitProperties(10, 600));
    }

    @Test
    void shouldRefuseWhenLimitIsNotPositive() {
        assertThatIllegalStateException().isThrownBy(() -> new RateLimitProperties(0, 600));
        assertThatIllegalStateException().isThrownBy(() -> new RateLimitProperties(10, -1));
    }
}
