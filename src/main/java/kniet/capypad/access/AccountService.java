package kniet.capypad.access;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The account of a logged-in person: their avatar and their partner. A person has at most one partner, stored on both
 * rows; linking is immediate, without the other person confirming, since the app is for two people who trust each
 * other. Splitting a pair publishes {@link PartnersUnlinked}, so the notes the two shared follow.
 */
@Service
public class AccountService {

    /** Longest typed address, blanks around it included; no account has a longer one. */
    static final int MAX_EMAIL_LENGTH = User.MAX_EMAIL_LENGTH;

    private final UserRepository userRepository;
    private final AccessProperties accessProperties;
    private final ApplicationEventPublisher events;

    /**
     * Package-private on purpose, like {@code NoteService}: SpotBugs would report a public constructor storing the
     * repository as exposing internal state (EI_EXPOSE_REP2).
     */
    AccountService(UserRepository userRepository, AccessProperties accessProperties, ApplicationEventPublisher events) {
        this.userRepository = userRepository;
        this.accessProperties = accessProperties;
        this.events = events;
    }

    /** What linking with a partner did; only {@link #LINKED} means the two are a pair now. */
    public enum LinkOutcome {
        /** The two are partners now, or already were. */
        LINKED,
        /** The address is the person's own. */
        SELF,
        /** The person already has another partner. */
        ALREADY_PAIRED,
        /** The address is not on the allow-list. */
        NOT_ALLOWED,
        /** The address is allowed, but nobody has logged in with it yet. */
        NOT_REGISTERED,
        /** The other person already has a partner of their own. */
        PARTNER_TAKEN
    }

    /** Why a typed address is refused before it is looked up. */
    enum EmailProblem {
        EMPTY,
        TOO_LONG
    }

    /**
     * What is wrong with a typed partner address, or empty when it can be looked up. The length of the raw text is
     * checked first, so a huge one costs no further work.
     */
    static Optional<EmailProblem> emailProblem(String rawEmail) {
        if (rawEmail != null && rawEmail.length() > MAX_EMAIL_LENGTH) {
            return Optional.of(EmailProblem.TOO_LONG);
        }
        return typedEmail(rawEmail).isEmpty() ? Optional.of(EmailProblem.EMPTY) : Optional.empty();
    }

    /**
     * The typed address normalized like the allow-list, after dropping surrounding blanks including the no-break spaces
     * a pasted address can carry, which {@link String#trim()} keeps. One pass from each end, like {@code UserText.trim}
     * of the note package, which {@code access} does not depend on: a pattern anchored at the end of the text would
     * take quadratic time on a long run of blanks inside it.
     */
    static String typedEmail(String rawEmail) {
        if (rawEmail == null) {
            return "";
        }
        int start = 0;
        int end = rawEmail.length();
        // Every blank is a single char, so there are no surrogate pairs to keep together.
        while (start < end && isBlank(rawEmail.charAt(start))) {
            start++;
        }
        while (end > start && isBlank(rawEmail.charAt(end - 1))) {
            end--;
        }
        return AccessProperties.normalize(rawEmail.substring(start, end));
    }

    private static boolean isBlank(char character) {
        return Character.isWhitespace(character) || Character.isSpaceChar(character);
    }

    /** The account with its partner. */
    @Transactional(readOnly = true)
    public AccountResponse find(long userId) {
        User user = userRepository.findById(userId).orElseThrow();
        User partner = user.getPartnerId() == null
                ? null
                : userRepository.findById(user.getPartnerId()).orElseThrow();
        return AccountResponse.of(user, partner);
    }

    /** Draws the person as the given animal, for themselves and for their partner. */
    @Transactional
    public void changeAvatar(long userId, Avatar avatar) {
        Objects.requireNonNull(avatar, "avatar");
        userRepository.findById(userId).orElseThrow().setAvatar(avatar);
    }

    /**
     * Links the person with whoever logged in with the typed address. The rules are applied in this order, and the
     * first that matches decides: their own address is {@link LinkOutcome#SELF}; a person with a partner gets
     * {@link LinkOutcome#LINKED} when the address is that partner's and {@link LinkOutcome#ALREADY_PAIRED} otherwise; an
     * address off the allow-list is {@link LinkOutcome#NOT_ALLOWED}; an allowed address nobody has logged in with is
     * {@link LinkOutcome#NOT_REGISTERED}; a person who has another partner is {@link LinkOutcome#PARTNER_TAKEN}. Both
     * rows are locked first, in id order, so two links racing for the same person cannot both win.
     *
     * @throws IllegalArgumentException when the address has an {@link #emailProblem}
     */
    @Transactional
    public LinkOutcome link(long userId, String rawEmail) {
        emailProblem(rawEmail).ifPresent(problem -> {
            throw new IllegalArgumentException("Partner address refused: " + problem);
        });
        String email = typedEmail(rawEmail);
        Optional<Long> targetId = userRepository.findIdByEmail(email);
        List<Long> ids = new ArrayList<>(List.of(userId));
        targetId.filter(id -> id != userId).ifPresent(ids::add);
        List<User> locked = userRepository.findAllForUpdate(ids);
        User user = byId(locked, userId);
        if (user.getEmail().equals(email)) {
            return LinkOutcome.SELF;
        }
        if (user.getPartnerId() != null) {
            return targetId.filter(user.getPartnerId()::equals).isPresent()
                    ? LinkOutcome.LINKED
                    : LinkOutcome.ALREADY_PAIRED;
        }
        if (!accessProperties.isAllowed(email)) {
            return LinkOutcome.NOT_ALLOWED;
        }
        if (targetId.isEmpty()) {
            return LinkOutcome.NOT_REGISTERED;
        }
        User target = byId(locked, targetId.get());
        if (target.getPartnerId() != null) {
            return LinkOutcome.PARTNER_TAKEN;
        }
        user.setPartnerId(target.getId());
        target.setPartnerId(user.getId());
        return LinkOutcome.LINKED;
    }

    /**
     * Splits the person's pair, on both rows, and takes every shared note of the two back to its owner. A person without
     * a partner changes nothing.
     *
     * <p>Locks go in one order everywhere: the {@code users} rows, by id, then the {@code notes} rows, then the rest. The
     * notes are therefore closed before the partners are cleared: the lock on the users lets others go on inserting
     * rows that reference them, but clearing {@code partner_id}, a unique column, does not, and a change of a note
     * inserts such rows while it holds the note.
     */
    @Transactional
    public void unlink(long userId) {
        Optional<Long> partnerId = userRepository.findPartnerId(userId);
        if (partnerId.isEmpty()) {
            return;
        }
        List<User> locked = userRepository.findAllForUpdate(List.of(userId, partnerId.get()));
        User user = byId(locked, userId);
        // The pair may have split between the read and the lock; then there is nothing left to do.
        if (!partnerId.get().equals(user.getPartnerId())) {
            return;
        }
        User partner = byId(locked, partnerId.get());
        events.publishEvent(new PartnersUnlinked(user.getId(), partner.getId()));
        user.setPartnerId(null);
        partner.setPartnerId(null);
    }

    private static User byId(List<User> users, long id) {
        return users.stream()
                .filter(user -> user.getId() == id)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No user " + id));
    }
}
