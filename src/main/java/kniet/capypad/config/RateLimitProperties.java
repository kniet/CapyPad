package kniet.capypad.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How many requests one client address may send per minute, all of them at once if it likes.
 *
 * @param loginPerMinute logins, the only thing a stranger can make the server work on; 10 when not set
 * @param generalPerMinute everything else; 600 when not set. Two people behind one address poll at most 40 times a
 *     minute (each an open list every 3 s, or the home screen every 5 s); the rest is for ticking and adding
 */
@ConfigurationProperties("capypad.rate-limit")
public record RateLimitProperties(@DefaultValue("10") int loginPerMinute, @DefaultValue("600") int generalPerMinute) {

    public RateLimitProperties {
        if (loginPerMinute < 1 || generalPerMinute < 1) {
            throw new IllegalStateException("The capypad.rate-limit values must be positive");
        }
    }
}
