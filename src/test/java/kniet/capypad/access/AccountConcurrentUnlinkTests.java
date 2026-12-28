package kniet.capypad.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

import java.util.concurrent.atomic.AtomicBoolean;
import kniet.capypad.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The pair splits while a change of the avatar, or a login, of one of the two is under way: after it read the row and
 * before it writes it. The spied repository runs the split at exactly that moment, in a transaction of its own that
 * commits before the change goes on. A context of its own, because the spy replaces the repository bean.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class AccountConcurrentUnlinkTests {

    @MockitoSpyBean
    private UserRepository userRepository;

    @Autowired
    private AccountService accountService;

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private long aliceId;
    private long carolId;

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
    }

    @Test
    void shouldStaySplitWhenPairSplitsDuringAvatarChange() {
        AtomicBoolean split = new AtomicBoolean();
        doAnswer(invocation -> thenSplitOnce(invocation, split))
                .when(userRepository)
                .findById(anyLong());

        accountService.changeAvatar(carolId, Avatar.FOX);

        assertThat(split).isTrue();
        assertSplit();
        assertThat(jdbcTemplate.queryForObject("SELECT avatar FROM users WHERE id = ?", String.class, carolId))
                .isEqualTo("FOX");
    }

    @Test
    void shouldStaySplitWhenPairSplitsDuringLogin() {
        AtomicBoolean split = new AtomicBoolean();
        doAnswer(invocation -> thenSplitOnce(invocation, split))
                .when(userRepository)
                .findByGoogleSub(anyString());

        userService.recordLogin("sub-carol", "carol@example.com", "Karolina");

        assertThat(split).isTrue();
        assertSplit();
        assertThat(jdbcTemplate.queryForObject("SELECT display_name FROM users WHERE id = ?", String.class, carolId))
                .isEqualTo("Karolina");
    }

    /** Answers as the real repository does, but lets Alice split the pair before the caller sees the answer. */
    private Object thenSplitOnce(InvocationOnMock invocation, AtomicBoolean split) throws Throwable {
        Object found = Mockito.mockingDetails(userRepository)
                .getMockCreationSettings()
                .getDefaultAnswer()
                .answer(invocation);
        if (split.compareAndSet(false, true)) {
            TransactionTemplate other = new TransactionTemplate(transactionManager);
            other.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            other.executeWithoutResult(status -> accountService.unlink(aliceId));
        }
        return found;
    }

    private void assertSplit() {
        assertThat(jdbcTemplate.queryForList("SELECT partner_id FROM users", Long.class))
                .containsOnlyNulls();
        // Whole again: each can link anew.
        assertThat(accountService.link(aliceId, "carol@example.com")).isEqualTo(AccountService.LinkOutcome.LINKED);
    }
}
