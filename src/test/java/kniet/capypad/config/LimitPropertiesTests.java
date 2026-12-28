package kniet.capypad.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class LimitPropertiesTests {

    @Test
    void shouldUseDefaultsWhenNothingIsSet() {
        LimitProperties bound =
                new Binder(new MapConfigurationPropertySource()).bindOrCreate("capypad.limits", LimitProperties.class);

        assertThat(bound).isEqualTo(new LimitProperties(1000, 200, 2000, 300, 1000));
    }

    @Test
    void shouldRefuseWhenLimitIsNotPositive() {
        assertThatIllegalStateException().isThrownBy(() -> new LimitProperties(0, 200, 2000, 300, 1000));
        assertThatIllegalStateException().isThrownBy(() -> new LimitProperties(1000, -1, 2000, 300, 1000));
        assertThatIllegalStateException().isThrownBy(() -> new LimitProperties(1000, 200, 0, 300, 1000));
        assertThatIllegalStateException().isThrownBy(() -> new LimitProperties(1000, 200, 2000, 0, 1000));
        assertThatIllegalStateException().isThrownBy(() -> new LimitProperties(1000, 200, 2000, 300, 0));
    }
}
