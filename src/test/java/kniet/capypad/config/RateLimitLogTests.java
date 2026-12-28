package kniet.capypad.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class RateLimitLogTests {

    private static final String CLIENT = "192.0.2.1";

    private final Clock clock = mock(Clock.class);
    private final RateLimitLog log = new RateLimitLog(clock);

    @Test
    void shouldNameAddressOncePerLimitWhenItKeepsSending(CapturedOutput output) {
        for (int i = 0; i < 1_000; i++) {
            log.refused("general", CLIENT);
            log.refused("login", CLIENT);
        }

        assertThat(output.toString())
                .containsOnlyOnce("Rate limit exceeded (general) by " + CLIENT)
                .containsOnlyOnce("Rate limit exceeded (login) by " + CLIENT);
    }

    @Test
    void shouldNameAddressAgainWhenMinuteHasPassed(CapturedOutput output) {
        log.refused("login", CLIENT);
        when(clock.millis()).thenReturn(59_999L);
        log.refused("login", CLIENT);
        assertThat(entries(output)).isEqualTo(1);

        when(clock.millis()).thenReturn(60_000L);
        log.refused("login", CLIENT);
        assertThat(entries(output)).isEqualTo(2);
    }

    @Test
    void shouldNameBlockOnceWhenIpv6ClientChangesAddress(CapturedOutput output) {
        log.refused("login", "2001:db8:0:1::1");
        log.refused("login", "2001:db8:0:1::2");

        assertThat(entries(output)).isEqualTo(1);
    }

    @Test
    void shouldStopNamingWhenFloodComesFromManyAddresses(CapturedOutput output) {
        for (int i = 0; i < 1_000; i++) {
            log.refused("general", "198.51.100." + i);
        }

        assertThat(entries(output)).isEqualTo(RateLimitLog.MAX_ENTRIES + 1);
        assertThat(output.toString()).containsOnlyOnce("the others are not logged this minute");
    }

    private static long entries(CapturedOutput output) {
        return output.toString()
                .lines()
                .filter(line -> line.contains("Rate limit exceeded"))
                .count();
    }
}
