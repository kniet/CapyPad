package kniet.capypad.config;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Counts requests per client address with a token bucket: a client may send a minute's worth at once, then as many as
 * flow back over time.
 *
 * <p>An IPv6 client counts as its /64 block, because one connection usually owns a whole block and could take a new
 * address for every request. At most {@code maxClients} clients are remembered; beyond that the one not seen for the
 * longest time is forgotten, so an attacker with many addresses can neither fill the memory nor lock others out.
 */
class ClientRateLimiter {

    private static final long MILLIS_PER_MINUTE = 60_000;
    private static final int IPV6_BLOCK_BYTES = 8;
    /** Only literals: any other text would make {@link InetAddress} ask the DNS. */
    private static final Pattern IPV6_LITERAL = Pattern.compile("[0-9a-fA-F:.]*:[0-9a-fA-F:.]*");

    private final int perMinute;
    private final Clock clock;
    private final Map<String, Bucket> buckets;

    ClientRateLimiter(int perMinute, int maxClients, Clock clock) {
        this.perMinute = perMinute;
        this.clock = clock;
        this.buckets = new LeastRecentlySeen(maxClients);
    }

    /** Counts a request of the client at {@code address}: 0 when it may go on, otherwise the seconds to wait. */
    long secondsToWait(String address) {
        String client = clientOf(address);
        long now = clock.millis();
        synchronized (buckets) {
            Bucket bucket = buckets.computeIfAbsent(client, key -> new Bucket(perMinute, now));
            // A clock set back must not take tokens away.
            long elapsed = Math.max(0, now - bucket.updatedAt);
            bucket.tokens = Math.min(perMinute, bucket.tokens + (double) elapsed * perMinute / MILLIS_PER_MINUTE);
            bucket.updatedAt = now;
            if (bucket.tokens >= 1) {
                bucket.tokens--;
                return 0;
            }
            double millisToWait = (1 - bucket.tokens) * MILLIS_PER_MINUTE / perMinute;
            return Math.max(1, (long) Math.ceil(millisToWait / 1000));
        }
    }

    int rememberedClients() {
        synchronized (buckets) {
            return buckets.size();
        }
    }

    /** Whom {@code address} counts as: the /64 block of an IPv6 address, otherwise the address. */
    static String clientOf(String address) {
        if (address == null || !IPV6_LITERAL.matcher(address).matches()) {
            return String.valueOf(address);
        }
        try {
            InetAddress parsed = InetAddress.getByName(address);
            return parsed instanceof Inet6Address
                    ? HexFormat.of().formatHex(parsed.getAddress(), 0, IPV6_BLOCK_BYTES) + "/64"
                    // An IPv4 address written as IPv6 (::ffff:192.0.2.1).
                    : parsed.getHostAddress();
        } catch (UnknownHostException notAnAddress) {
            return address;
        }
    }

    private static final class Bucket {

        private double tokens;
        private long updatedAt;

        Bucket(double tokens, long updatedAt) {
            this.tokens = tokens;
            this.updatedAt = updatedAt;
        }
    }

    private static final class LeastRecentlySeen extends LinkedHashMap<String, Bucket> {

        private static final long serialVersionUID = 1L;

        private final int maxClients;

        LeastRecentlySeen(int maxClients) {
            super(16, 0.75f, true);
            this.maxClients = maxClients;
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bucket> eldest) {
            return size() > maxClients;
        }
    }
}
