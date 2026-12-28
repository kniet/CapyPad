package kniet.capypad.note;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kniet.capypad.LockWaits;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.AccountService;
import kniet.capypad.access.UserService;
import kniet.capypad.category.Category;
import kniet.capypad.item.ItemService;
import kniet.capypad.note.NoteService.ShareOutcome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Changes of one note that overlap a change of its sharing or a split of the pair. The first transaction stays open in
 * the test's thread until the second one, in another thread, waits for a lock of it; then the first commits.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class NoteConcurrentSharingTests {

    @Autowired
    private NoteService noteService;

    @Autowired
    private ItemService itemService;

    @Autowired
    private UserService userService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final ExecutorService otherThread = Executors.newSingleThreadExecutor();

    private long aliceId;
    private long carolId;
    private long noteId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        aliceId = userService
                .recordLogin("sub-alice", "alice@example.com", "Alice")
                .getId();
        carolId = userService
                .recordLogin("sub-carol", "carol@example.com", "Carol")
                .getId();
        accountService.link(aliceId, "carol@example.com");
        noteId = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy").id();
    }

    @AfterEach
    void stopThread() {
        otherThread.shutdownNow();
    }

    @Test
    void shouldStayUnsharedWhenOwnerRenamesDuringUnsharing() throws Exception {
        noteService.changeSharing(noteId, aliceId, true);
        long version = version();

        NoteResponse renamed = overlap(
                        () -> noteService.changeSharing(noteId, carolId, false),
                        () -> noteService.rename(noteId, aliceId, "Weekend"))
                .orElseThrow();

        assertThat(renamed.shared()).isFalse();
        assertThat(renamed.name()).isEqualTo("Weekend");
        assertThat(isShared()).isFalse();
        // One step for each of the two changes.
        assertThat(version()).isEqualTo(version + 2);
    }

    @Test
    void shouldNotRenameWhenPartnerLosesNoteMeanwhile() throws Exception {
        noteService.changeSharing(noteId, aliceId, true);

        assertThat(overlap(
                        () -> noteService.changeSharing(noteId, aliceId, false),
                        () -> noteService.rename(noteId, carolId, "Moja")))
                .isEmpty();

        assertThat(isShared()).isFalse();
        assertThat(noteService.findFor(noteId, aliceId).orElseThrow().name()).isEqualTo("Zakupy");
    }

    @Test
    void shouldStayUnsharedWhenOwnerRenamesDuringSplit() throws Exception {
        noteService.changeSharing(noteId, aliceId, true);

        overlap(this::unlinkByCarol, () -> noteService.rename(noteId, aliceId, "Weekend"));

        assertThat(isShared()).isFalse();
    }

    @Test
    void shouldRefuseSharingWhenPairSplitsMeanwhile() throws Exception {
        ShareOutcome outcome = overlap(this::unlinkByCarol, () -> noteService.changeSharing(noteId, aliceId, true));

        assertThat(outcome).isEqualTo(ShareOutcome.NO_PARTNER);
        assertThat(isShared()).isFalse();
    }

    @Test
    void shouldCloseNoteWhenPairSplitsWhileItIsBeingShared() throws Exception {
        overlap(() -> noteService.changeSharing(noteId, aliceId, true), this::unlinkByCarol);

        assertThat(isShared()).isFalse();
        assertThat(accountService.find(aliceId).partner()).isNull();
    }

    @Test
    void shouldNotDeadlockWhenPairSplitsDuringChangesOfSharedNote() throws Exception {
        noteService.changeSharing(noteId, aliceId, true);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // The split waits for the note while it holds both people. The changes that follow insert rows referencing
        // both of them: an item, a change of the note, and a correction for each.
        Future<Boolean> split = transaction.execute(status -> {
            noteService.lockForChange(noteId);
            Future<Boolean> waiting = otherThread.submit(this::unlinkByCarol);
            LockWaits.awaitBlocked(jdbcTemplate);
            long itemId = itemService
                    .add(noteId, aliceId, "mleko", true, true)
                    .orElseThrow()
                    .added()
                    .getFirst();
            itemService
                    .edit(noteId, itemId, aliceId, "mleko", Category.DRINKS, true)
                    .orElseThrow();
            return waiting;
        });
        split.get(20, TimeUnit.SECONDS);

        assertThat(isShared()).isFalse();
        assertThat(accountService.find(carolId).partner()).isNull();
        assertThat(jdbcTemplate.queryForList(
                        "SELECT user_id FROM category_corrections WHERE category = 'DRINKS'", Long.class))
                .containsExactlyInAnyOrder(aliceId, carolId);
    }

    private Boolean unlinkByCarol() {
        accountService.unlink(carolId);
        return true;
    }

    /** Runs {@code first} and commits it only once {@code second} waits for it; answers with the second's result. */
    private <T> T overlap(Callable<?> first, Callable<T> second) throws Exception {
        Future<T> running = new TransactionTemplate(transactionManager).execute(status -> {
            try {
                first.call();
            } catch (Exception failed) {
                throw new IllegalStateException(failed);
            }
            Future<T> waiting = otherThread.submit(second);
            LockWaits.awaitBlocked(jdbcTemplate);
            return waiting;
        });
        return running.get(20, TimeUnit.SECONDS);
    }

    private boolean isShared() {
        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject("SELECT shared FROM notes WHERE id = ?", Boolean.class, noteId));
    }

    private long version() {
        return jdbcTemplate.queryForObject("SELECT version FROM notes WHERE id = ?", Long.class, noteId);
    }
}
