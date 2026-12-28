package kniet.capypad.access;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.DynamicUpdate;

/**
 * A person who has logged in at least once, identified by the Google {@code sub} claim.
 *
 * <p>{@link DynamicUpdate}: a login and a change of the avatar read the row without the lock that linking and splitting
 * take, so they may write only the columns they changed. Writing all of them would bring back a partner who was
 * unlinked in the meantime.
 */
@Entity
@DynamicUpdate
@Table(name = "users")
public class User {

    /** Longest address, matching the {@code VARCHAR(320)} column. */
    static final int MAX_EMAIL_LENGTH = 320;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "google_sub", nullable = false, unique = true)
    private String googleSub;

    @Column(name = "email", nullable = false, unique = true, length = MAX_EMAIL_LENGTH)
    private String email;

    @Column(name = "display_name")
    private String displayName;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "last_login_at", nullable = false)
    private Instant lastLoginAt;

    /** The partner, stored on both rows of the pair; {@code null} for a person without one. */
    @Column(name = "partner_id")
    private Long partnerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "avatar", nullable = false, length = 10)
    private Avatar avatar = Avatar.CAPY;

    protected User() {}

    User(String googleSub, String email, String displayName, Instant loggedInAt) {
        this.googleSub = googleSub;
        this.email = email;
        this.displayName = displayName;
        this.createdAt = loggedInAt;
        this.lastLoginAt = loggedInAt;
    }

    /** Refreshes the profile data Google may have changed since the previous login. */
    void refreshLogin(String email, String displayName, Instant loggedInAt) {
        this.email = email;
        this.displayName = displayName;
        this.lastLoginAt = loggedInAt;
    }

    public Long getId() {
        return id;
    }

    public String getGoogleSub() {
        return googleSub;
    }

    public String getEmail() {
        return email;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }

    public Long getPartnerId() {
        return partnerId;
    }

    public Avatar getAvatar() {
        return avatar;
    }

    /** Sets or clears the partner on this row only; {@link AccountService} keeps both rows of a pair in step. */
    void setPartnerId(Long partnerId) {
        this.partnerId = partnerId;
    }

    void setAvatar(Avatar avatar) {
        this.avatar = avatar;
    }
}
