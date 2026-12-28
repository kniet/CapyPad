package kniet.capypad.access;

import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Lets in only verified addresses from {@link AccessProperties}, and records the login of those it lets in. A refused
 * account never reaches the database.
 */
@Service
public class AccountProvisioner {

    private static final Logger LOG = LoggerFactory.getLogger(AccountProvisioner.class);

    private final AccessProperties accessProperties;
    private final UserService userService;

    public AccountProvisioner(AccessProperties accessProperties, UserService userService) {
        this.accessProperties = accessProperties;
        this.userService = userService;
    }

    /**
     * The user recorded for {@code identity}, created on the first login; empty, with the reason logged, when the
     * address is not verified by Google or not on the allow-list.
     */
    public Optional<User> provision(GoogleIdentity identity) {
        if (!identity.emailVerified()) {
            return refuse(identity, "e-mail not verified by Google");
        }
        if (!accessProperties.isAllowed(identity.email())) {
            return refuse(identity, "e-mail not on capypad.access.allowed-emails");
        }
        User user = userService.recordLogin(identity.subject(), identity.email(), identity.name());
        LOG.info("Login succeeded for {} (sub {})", identity.email(), identity.subject());
        return Optional.of(user);
    }

    private static Optional<User> refuse(GoogleIdentity identity, String reason) {
        LOG.warn("Login refused, {}: {} (sub {})", reason, identity.email(), identity.subject());
        return Optional.empty();
    }
}
