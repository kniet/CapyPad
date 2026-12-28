package kniet.capypad.config;

import java.time.Clock;
import java.util.HashSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Logs who goes over the limits of {@link RequestRateFilter}, without letting a flood fill the log: an address is named
 * once a minute per limit, and at most {@value #MAX_ENTRIES} of them a minute, because a flood may come from many
 * addresses.
 */
class RateLimitLog {

    static final int MAX_ENTRIES = 20;

    private static final long WINDOW_MILLIS = 60_000;
    private static final Logger LOG = LoggerFactory.getLogger(RateLimitLog.class);

    private final Clock clock;
    /** Whom this minute's entries name; never more than {@link #MAX_ENTRIES}. */
    private final Set<String> named = new HashSet<>();

    private long windowStart;
    private boolean silenced;

    RateLimitLog(Clock clock) {
        this.clock = clock;
        this.windowStart = clock.millis();
    }

    /** Notes a refused request of the client at {@code address} over the limit called {@code limit}. */
    synchronized void refused(String limit, String address) {
        long now = clock.millis();
        // A clock set back starts a new window too, instead of silencing the log until it catches up.
        if (now < windowStart || now - windowStart >= WINDOW_MILLIS) {
            windowStart = now;
            named.clear();
            silenced = false;
        }
        String client = limit + ' ' + ClientRateLimiter.clientOf(address);
        if (silenced || named.contains(client)) {
            return;
        }
        if (named.size() == MAX_ENTRIES) {
            silenced = true;
            LOG.warn("Rate limit exceeded by more than {} clients, the others are not logged this minute", MAX_ENTRIES);
            return;
        }
        named.add(client);
        LOG.warn("Rate limit exceeded ({}) by {}", limit, ClientAddress.forLog(address));
    }
}
