package kniet.capypad.access;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByGoogleSub(String googleSub);

    /**
     * The id of the user with this address, normalized by {@link AccessProperties#normalize}, without loading the row
     * into the persistence context.
     */
    @Query("SELECT u.id FROM User u WHERE u.email = :email")
    Optional<Long> findIdByEmail(String email);

    /** The partner of the user, without loading the row; empty for a user without one. */
    @Query("SELECT u.partnerId FROM User u WHERE u.id = :userId AND u.partnerId IS NOT NULL")
    Optional<Long> findPartnerId(long userId);

    /**
     * The users with these ids, locked for update in ascending id order, so two requests locking the same pair never
     * wait on each other in opposite order. On Postgres the lock is {@code FOR NO KEY UPDATE}: rows that reference the
     * users can still be inserted, so a change of a note never waits for it while holding the note.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id IN :ids ORDER BY u.id")
    List<User> findAllForUpdate(Collection<Long> ids);
}
