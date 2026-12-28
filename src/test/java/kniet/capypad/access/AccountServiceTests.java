package kniet.capypad.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.AccountService.EmailProblem;
import kniet.capypad.access.AccountService.LinkOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class AccountServiceTests {

    @Autowired
    private AccountService accountService;

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long aliceId;
    private long bobId;
    private long carolId;
    private long daveId;

    @BeforeEach
    void setUp() {
        // Notes reference users as owners and go first, with their items and visits.
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        // On the allow-list of the test profile: Alice, Carol and Dave; Bob is not.
        aliceId = userService
                .recordLogin("sub-alice", "alice@example.com", "Alice")
                .getId();
        bobId = userService.recordLogin("sub-bob", "bob@example.com", "Bob").getId();
        carolId = userService
                .recordLogin("sub-carol", "carol@example.com", "Carol")
                .getId();
        daveId = userService.recordLogin("sub-dave", "dave@example.com", null).getId();
    }

    @Test
    void shouldLinkBothWaysWhenAddressAllowedAndRegistered() {
        // Pasted with a no-break space and in other case: still the same address.
        assertThat(accountService.link(aliceId, " Carol@Example.com\u00a0")).isEqualTo(LinkOutcome.LINKED);

        assertThat(partnerOf(aliceId)).isEqualTo(carolId);
        assertThat(partnerOf(carolId)).isEqualTo(aliceId);
        AccountResponse alice = accountService.find(aliceId);
        assertThat(alice.partner()).isEqualTo(new PartnerResponse("Carol", "carol@example.com", Avatar.CAPY));
        assertThat(accountService.find(carolId).partner().name()).isEqualTo("Alice");
    }

    @Test
    void shouldNamePartnerByEmailWhenDisplayNameMissing() {
        accountService.link(aliceId, "dave@example.com");

        assertThat(accountService.find(aliceId).partner().name()).isEqualTo("dave@example.com");
    }

    @Test
    void shouldAnswerLinkedAgainWhenAddressIsPresentPartner() {
        accountService.link(aliceId, "carol@example.com");

        assertThat(accountService.link(aliceId, "carol@example.com")).isEqualTo(LinkOutcome.LINKED);
        assertThat(accountService.link(carolId, "alice@example.com")).isEqualTo(LinkOutcome.LINKED);
        assertThat(partnerOf(aliceId)).isEqualTo(carolId);
    }

    @Test
    void shouldRefuseOwnAddressFirst() {
        // Bob is off the allow-list; his own address is still "self", not "not allowed".
        assertThat(accountService.link(bobId, "BOB@example.com")).isEqualTo(LinkOutcome.SELF);
        assertThat(accountService.link(aliceId, "alice@example.com")).isEqualTo(LinkOutcome.SELF);
        assertThat(partnerOf(aliceId)).isNull();
    }

    @Test
    void shouldRefuseSecondPartnerWhilePaired() {
        accountService.link(aliceId, "carol@example.com");

        assertThat(accountService.link(aliceId, "dave@example.com")).isEqualTo(LinkOutcome.ALREADY_PAIRED);
        // Also an address that could never be a partner: "already paired" is told first.
        assertThat(accountService.link(aliceId, "stranger@example.com")).isEqualTo(LinkOutcome.ALREADY_PAIRED);
        assertThat(partnerOf(daveId)).isNull();
    }

    @Test
    void shouldRefuseAddressOffAllowList() {
        // Bob has an account but is off the list; the others are not addresses anyone could log in with.
        for (String email : new String[] {"bob@example.com", "stranger@example.com", "not an address"}) {
            assertThat(accountService.link(aliceId, email))
                    .as("outcome for %s", email)
                    .isEqualTo(LinkOutcome.NOT_ALLOWED);
        }
        assertThat(partnerOf(aliceId)).isNull();
        assertThat(partnerOf(bobId)).isNull();
    }

    @Test
    void shouldRefuseAllowedAddressNobodyLoggedInWith() {
        assertThat(accountService.link(aliceId, "allowed@example.com")).isEqualTo(LinkOutcome.NOT_REGISTERED);
        assertThat(partnerOf(aliceId)).isNull();
    }

    @Test
    void shouldRefusePersonWhoHasAnotherPartner() {
        accountService.link(carolId, "dave@example.com");

        assertThat(accountService.link(aliceId, "carol@example.com")).isEqualTo(LinkOutcome.PARTNER_TAKEN);
        assertThat(partnerOf(aliceId)).isNull();
        assertThat(partnerOf(carolId)).isEqualTo(daveId);
    }

    @Test
    void shouldReportEmptyAndThrowWhenAddressBlank() {
        for (String email : new String[] {null, "", "   "}) {
            assertThat(AccountService.emailProblem(email))
                    .as("problem of %s", email)
                    .contains(EmailProblem.EMPTY);
            assertThatThrownBy(() -> accountService.link(aliceId, email)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(AccountService.emailProblem("carol@example.com")).isEmpty();
    }

    @Test
    void shouldRefuseAddressLongerThanColumnWithoutReadingIt() {
        // The text that took a pattern minutes: a long run of blanks between two letters.
        String huge = "a" + " ".repeat(65_000) + "b";

        assertThat(AccountService.emailProblem(huge)).contains(EmailProblem.TOO_LONG);
        assertThatThrownBy(() -> accountService.link(aliceId, huge)).isInstanceOf(IllegalArgumentException.class);
        assertThat(AccountService.emailProblem("a".repeat(320))).isEmpty();
        assertThat(AccountService.emailProblem("a".repeat(321))).contains(EmailProblem.TOO_LONG);
    }

    @Test
    void shouldTrimInLinearTimeWhenBlanksFillMiddleOfAddress() {
        String inner = "a" + " ".repeat(1_000_000) + "b";

        assertTimeoutPreemptively(
                Duration.ofSeconds(5), () -> assertThat(AccountService.typedEmail("\u00a0\t" + inner + "\u2003\n"))
                        .isEqualTo(inner));
        assertThat(AccountService.typedEmail(" \u00a0 ")).isEmpty();
    }

    @Test
    void shouldUnlinkBothWays() {
        accountService.link(aliceId, "carol@example.com");

        accountService.unlink(carolId);

        assertThat(partnerOf(aliceId)).isNull();
        assertThat(partnerOf(carolId)).isNull();
        assertThat(accountService.find(aliceId).partner()).isNull();
        // Free again, so either can link anew.
        assertThat(accountService.link(aliceId, "dave@example.com")).isEqualTo(LinkOutcome.LINKED);
    }

    @Test
    void shouldChangeNothingWhenUnlinkingWithoutPartner() {
        accountService.link(carolId, "dave@example.com");

        accountService.unlink(aliceId);

        assertThat(partnerOf(carolId)).isEqualTo(daveId);
    }

    @Test
    void shouldStartAsCapybaraAndKeepChosenAvatar() {
        assertThat(accountService.find(aliceId).avatar()).isEqualTo(Avatar.CAPY);

        accountService.changeAvatar(aliceId, Avatar.FOX);

        assertThat(accountService.find(aliceId).avatar()).isEqualTo(Avatar.FOX);
        accountService.link(carolId, "alice@example.com");
        assertThat(accountService.find(carolId).partner().avatar()).isEqualTo(Avatar.FOX);
    }

    @Test
    void shouldLetOnlyOneOfTwoRacingLinksToSamePersonWin() throws Exception {
        // Alice and Dave both link with Carol at once: the row locks let exactly one of them win.
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<LinkOutcome>> links = List.of(
                () -> {
                    start.await();
                    return accountService.link(aliceId, "carol@example.com");
                },
                () -> {
                    start.await();
                    return accountService.link(daveId, "carol@example.com");
                });
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<LinkOutcome>> futures = new ArrayList<>();
            for (Callable<LinkOutcome> link : links) {
                futures.add(executor.submit(link));
            }
            start.countDown();
            List<LinkOutcome> outcomes = new ArrayList<>();
            for (Future<LinkOutcome> future : futures) {
                outcomes.add(future.get());
            }

            assertThat(outcomes).containsExactlyInAnyOrder(LinkOutcome.LINKED, LinkOutcome.PARTNER_TAKEN);
        } finally {
            executor.shutdownNow();
        }
        Long carolsPartner = partnerOf(carolId);
        assertThat(carolsPartner).isIn(aliceId, daveId);
        assertThat(partnerOf(carolsPartner)).isEqualTo(carolId);
    }

    private Long partnerOf(long userId) {
        return jdbcTemplate.queryForObject("SELECT partner_id FROM users WHERE id = ?", Long.class, userId);
    }
}
