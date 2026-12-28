package kniet.capypad.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ClientRateLimiterTests {

    private static final String CLIENT = "192.0.2.1";

    private final MovableClock clock = new MovableClock();

    @Test
    void shouldAllowMinutesWorthAtOnceAndThenTellTheWaitWhenClientSendsMore() {
        ClientRateLimiter limiter = new ClientRateLimiter(10, 100, clock);

        for (int i = 0; i < 10; i++) {
            assertThat(limiter.secondsToWait(CLIENT)).isZero();
        }

        // 10 a minute is one every 6 seconds.
        assertThat(limiter.secondsToWait(CLIENT)).isEqualTo(6);
        clock.advance(Duration.ofMillis(2_500));
        assertThat(limiter.secondsToWait(CLIENT)).isEqualTo(4);
    }

    @Test
    void shouldAllowAgainWhenClientWaitedAsLongAsTold() {
        ClientRateLimiter limiter = new ClientRateLimiter(10, 100, clock);
        exhaust(limiter, CLIENT);

        clock.advance(Duration.ofSeconds(6));

        assertThat(limiter.secondsToWait(CLIENT)).isZero();
        assertThat(limiter.secondsToWait(CLIENT)).isPositive();
    }

    @Test
    void shouldNotSaveUpMoreThanMinutesWorthWhenClientWasQuietForLong() {
        ClientRateLimiter limiter = new ClientRateLimiter(3, 100, clock);
        limiter.secondsToWait(CLIENT);
        clock.advance(Duration.ofDays(1));

        assertThat(List.of(limiter.secondsToWait(CLIENT), limiter.secondsToWait(CLIENT), limiter.secondsToWait(CLIENT)))
                .containsOnly(0L);
        assertThat(limiter.secondsToWait(CLIENT)).isPositive();
    }

    @Test
    void shouldKeepCountingWhenClockIsSetBack() {
        ClientRateLimiter limiter = new ClientRateLimiter(2, 100, clock);
        limiter.secondsToWait(CLIENT);
        clock.advance(Duration.ofHours(-1));

        assertThat(limiter.secondsToWait(CLIENT)).isZero();
        assertThat(limiter.secondsToWait(CLIENT)).isEqualTo(30);
    }

    @Test
    void shouldCountSeparatelyWhenAddressesDiffer() {
        ClientRateLimiter limiter = new ClientRateLimiter(1, 100, clock);
        exhaust(limiter, CLIENT);

        assertThat(limiter.secondsToWait("192.0.2.2")).isZero();
        assertThat(limiter.secondsToWait("2001:db8:0:1::1")).isZero();
        assertThat(limiter.secondsToWait("2001:db8:0:2::1")).isZero();
    }

    @Test
    void shouldCountTogetherWhenIpv6AddressesShareBlock() {
        ClientRateLimiter limiter = new ClientRateLimiter(1, 100, clock);
        exhaust(limiter, "2001:db8:0:1::1");

        assertThat(limiter.secondsToWait("2001:0DB8:0:1:ffff:ffff:ffff:ffff")).isPositive();
        assertThat(limiter.rememberedClients()).isOne();
    }

    @Test
    void shouldCountTogetherWhenIpv4AddressIsWrittenAsIpv6() {
        ClientRateLimiter limiter = new ClientRateLimiter(1, 100, clock);
        exhaust(limiter, CLIENT);

        assertThat(limiter.secondsToWait("::ffff:192.0.2.1")).isPositive();
    }

    @Test
    void shouldCountByTextWhenAddressIsNotOne() {
        ClientRateLimiter limiter = new ClientRateLimiter(1, 100, clock);

        assertThat(limiter.secondsToWait("a:b:not-an-address")).isZero();
        assertThat(limiter.secondsToWait("1:2")).isZero();
        assertThat(limiter.secondsToWait(null)).isZero();
        assertThat(limiter.secondsToWait(null)).isPositive();
    }

    @Test
    void shouldForgetOnlyClientsNotSeenLongestWhenManyAddressesCome() {
        ClientRateLimiter limiter = new ClientRateLimiter(1, 100, clock);
        exhaust(limiter, CLIENT);

        for (int i = 0; i < 5_000; i++) {
            limiter.secondsToWait("2001:db8:0:" + Integer.toHexString(i) + "::1");
            assertThat(limiter.secondsToWait(CLIENT)).isPositive();
        }

        assertThat(limiter.rememberedClients()).isEqualTo(100);
    }

    @Test
    void shouldAllowExactlyLimitWhenThreadsCompete() throws Exception {
        ClientRateLimiter limiter = new ClientRateLimiter(100, 100, clock);
        Callable<Long> request = () -> limiter.secondsToWait(CLIENT);

        try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
            long allowed = 0;
            for (var answer : threads.invokeAll(
                    Stream.generate(() -> request).limit(1_000).toList())) {
                allowed += answer.get() == 0 ? 1 : 0;
            }
            assertThat(allowed).isEqualTo(100);
        }
    }

    private static void exhaust(ClientRateLimiter limiter, String address) {
        while (limiter.secondsToWait(address) == 0) {
            // Until the first refusal.
        }
    }

    private static final class MovableClock extends Clock {

        private Instant now = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
