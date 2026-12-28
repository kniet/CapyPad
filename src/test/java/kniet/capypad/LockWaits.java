package kniet.capypad;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Lets a test of two transactions go on exactly when the second one waits for a lock of the first, by asking Postgres
 * who waits instead of guessing with a sleep.
 */
public final class LockWaits {

    private static final Duration LIMIT = Duration.ofSeconds(10);

    private LockWaits() {}

    /** Returns once a transaction of this database waits for a lock; fails when none does for a long time. */
    public static void awaitBlocked(JdbcTemplate jdbcTemplate) {
        Instant deadline = Instant.now().plus(LIMIT);
        boolean blocked = false;
        while (!blocked && Instant.now().isBefore(deadline)) {
            // clock_timestamp-based views are cached within a transaction, so the snapshot is dropped each time.
            jdbcTemplate.execute("SELECT pg_stat_clear_snapshot()");
            Integer waiting = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM pg_stat_activity"
                            + " WHERE datname = current_database() AND wait_event_type = 'Lock'",
                    Integer.class);
            blocked = waiting != null && waiting > 0;
        }
        assertThat(blocked).as("The other transaction waits for a lock").isTrue();
    }
}
