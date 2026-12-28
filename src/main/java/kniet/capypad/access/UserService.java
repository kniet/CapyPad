package kniet.capypad.access;

import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Keeps the {@code users} table in step with successful logins and looks people up by their address. */
@Service
public class UserService {

    private final UserRepository userRepository;
    private final AccessProperties accessProperties;
    private final Clock clock;

    public UserService(UserRepository userRepository, AccessProperties accessProperties, Clock clock) {
        this.userRepository = userRepository;
        this.accessProperties = accessProperties;
        this.clock = clock;
    }

    /**
     * Upserts the user by Google subject: a new subject creates a row, a known one gets its e-mail, name and
     * last login time refreshed. The e-mail is stored normalized to lower case.
     */
    @Transactional
    public User recordLogin(String googleSub, String email, String displayName) {
        Instant now = Instant.now(clock);
        String normalizedEmail = AccessProperties.normalize(email);
        return userRepository
                .findByGoogleSub(googleSub)
                .map(user -> {
                    user.refreshLogin(normalizedEmail, displayName, now);
                    return user;
                })
                .orElseGet(() -> userRepository.save(new User(googleSub, normalizedEmail, displayName, now)));
    }

    /**
     * Resolves the Google subject of the logged-in person to their {@code users.id}.
     *
     * @throws IllegalStateException when no user has been recorded for the subject
     */
    @Transactional(readOnly = true)
    public Long requireIdByGoogleSub(String googleSub) {
        return userRepository
                .findByGoogleSub(googleSub)
                .map(User::getId)
                .orElseThrow(() -> new IllegalStateException("No user recorded for the given Google subject"));
    }

    /**
     * Whether the person with this Google subject may still use the app: they have logged in, and the address of
     * their last login is still on the allow-list. Checked on every request, so taking an address off the list locks
     * its tokens out at once, not only at the next login.
     */
    @Transactional(readOnly = true)
    public boolean hasAccess(String googleSub) {
        return userRepository
                .findByGoogleSub(googleSub)
                .map(user -> accessProperties.isAllowed(user.getEmail()))
                .orElse(false);
    }
}
