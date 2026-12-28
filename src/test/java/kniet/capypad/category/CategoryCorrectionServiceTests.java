package kniet.capypad.category;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.AccountService;
import kniet.capypad.access.UserService;
import kniet.capypad.note.NoteType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class CategoryCorrectionServiceTests {

    private static final Instant EARLIER = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant LATER = Instant.parse("2026-01-02T12:30:00Z");

    @MockitoBean
    private Clock clock;

    @Autowired
    private CategoryCorrectionService categoryCorrectionService;

    @Autowired
    private UserService userService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long aliceId;
    private long carolId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        when(clock.instant()).thenReturn(EARLIER);
        aliceId = userService
                .recordLogin("sub-alice", "alice@example.com", "Alice")
                .getId();
        carolId = userService
                .recordLogin("sub-carol", "carol@example.com", "Carol")
                .getId();
    }

    @Test
    void shouldUseRuleWhenNobodyCorrectedContent() {
        assertThat(categoryCorrectionService.categorize(aliceId, NoteType.SHOPPING, "mleko"))
                .isEqualTo(Category.DAIRY);
    }

    @Test
    void shouldPreferCorrectionOverRuleWhenContentWasCorrected() {
        categoryCorrectionService.remember(aliceId, NoteType.SHOPPING, "Mleko", Category.DRINKS, false);

        assertThat(categoryCorrectionService.categorize(aliceId, NoteType.SHOPPING, "  MLEKO "))
                .isEqualTo(Category.DRINKS);
        assertThat(categoryCorrectionService.categorize(aliceId, NoteType.SHOPPING, "mleko owsiane"))
                .isEqualTo(Category.DAIRY);
    }

    @Test
    void shouldApplyCorrectionWhenContentIsAnotherFormOfCorrectedWord() {
        categoryCorrectionService.remember(aliceId, NoteType.SHOPPING, "Mleko", Category.DRINKS, false);

        assertThat(categoryCorrectionService.categorize(aliceId, NoteType.SHOPPING, "Mleka"))
                .isEqualTo(Category.DRINKS);
        assertThat(categoryCorrectionService.categorize(aliceId, NoteType.SHOPPING, "mleko 2 l"))
                .isEqualTo(Category.DRINKS);
    }

    @Test
    void shouldTellWhetherPairRemembersContentWhenAsked() {
        categoryCorrectionService.remember(aliceId, NoteType.SHOPPING, "Ptasie mleczko", Category.OTHER, false);

        assertThat(categoryCorrectionService.remembers(aliceId, NoteType.SHOPPING, "ptasiego mleczka"))
                .isTrue();
        assertThat(categoryCorrectionService.remembers(aliceId, NoteType.PACKING, "Ptasie mleczko"))
                .isFalse();
        assertThat(categoryCorrectionService.remembers(aliceId, NoteType.SHOPPING, "kefir"))
                .isFalse();
        assertThat(categoryCorrectionService.remembers(aliceId, NoteType.SHOPPING, "  "))
                .isFalse();
    }

    @Test
    void shouldKeepCorrectionPerNoteTypeWhenOtherTypeHasNone() {
        categoryCorrectionService.remember(aliceId, NoteType.PACKING, "mleko", Category.FIRST_AID, false);

        assertThat(categoryCorrectionService.categorize(aliceId, NoteType.PACKING, "mleko"))
                .isEqualTo(Category.FIRST_AID);
        assertThat(categoryCorrectionService.categorize(aliceId, NoteType.SHOPPING, "mleko"))
                .isEqualTo(Category.DAIRY);
    }

    @Test
    void shouldReplaceCorrectionWhenSameContentCorrectedAgain() {
        categoryCorrectionService.remember(aliceId, NoteType.SHOPPING, "mleko", Category.DRINKS, false);
        categoryCorrectionService.remember(aliceId, NoteType.SHOPPING, "mleko", Category.FROZEN, false);

        assertThat(categoryCorrectionService.categorize(aliceId, NoteType.SHOPPING, "mleko"))
                .isEqualTo(Category.FROZEN);
    }

    @Test
    void shouldShareCorrectionWithPartnerWhenMadeOnSharedNote() {
        accountService.link(aliceId, "carol@example.com");

        categoryCorrectionService.remember(carolId, NoteType.SHOPPING, "mleko", Category.DRINKS, true);

        assertThat(categoryOfMilkFor(aliceId)).isEqualTo(Category.DRINKS);
        assertThat(categoryOfMilkFor(carolId)).isEqualTo(Category.DRINKS);
    }

    @Test
    void shouldKeepCorrectionFromPartnerWhenMadeOnPrivateNote() {
        accountService.link(aliceId, "carol@example.com");

        categoryCorrectionService.remember(carolId, NoteType.SHOPPING, "mleko", Category.DRINKS, false);

        assertThat(categoryOfMilkFor(carolId)).isEqualTo(Category.DRINKS);
        assertThat(categoryOfMilkFor(aliceId)).isEqualTo(Category.DAIRY);
        assertThat(categoryCorrectionService.remembers(aliceId, NoteType.SHOPPING, "mleko"))
                .isFalse();
        assertThat(correctionCount(aliceId)).isZero();
    }

    @Test
    void shouldKeepCorrectionsMadeBeforeLinkFromPartnerWhenPairLinks() {
        categoryCorrectionService.remember(carolId, NoteType.SHOPPING, "mleko", Category.DRINKS, false);

        accountService.link(aliceId, "carol@example.com");

        assertThat(categoryOfMilkFor(aliceId)).isEqualTo(Category.DAIRY);
    }

    @Test
    void shouldPreferNewestCorrectionWhenBothCorrectedSameContentOnSharedNote() {
        accountService.link(aliceId, "carol@example.com");
        categoryCorrectionService.remember(aliceId, NoteType.SHOPPING, "mleko", Category.FROZEN, true);
        when(clock.instant()).thenReturn(LATER);
        categoryCorrectionService.remember(carolId, NoteType.SHOPPING, "mleko", Category.DRINKS, true);

        assertThat(categoryOfMilkFor(aliceId)).isEqualTo(Category.DRINKS);
        assertThat(categoryOfMilkFor(carolId)).isEqualTo(Category.DRINKS);
    }

    @Test
    void shouldKeepSharedCorrectionsForBothWhenPairSplits() {
        accountService.link(aliceId, "carol@example.com");
        categoryCorrectionService.remember(aliceId, NoteType.SHOPPING, "mleko", Category.DRINKS, true);

        accountService.unlink(aliceId);

        assertThat(categoryOfMilkFor(aliceId)).isEqualTo(Category.DRINKS);
        assertThat(categoryOfMilkFor(carolId)).isEqualTo(Category.DRINKS);
    }

    @Test
    void shouldNotShareCorrectionWhenPeopleAreNotPaired() {
        categoryCorrectionService.remember(carolId, NoteType.SHOPPING, "mleko", Category.DRINKS, false);

        assertThat(categoryCorrectionService.categorize(aliceId, NoteType.SHOPPING, "mleko"))
                .isEqualTo(Category.DAIRY);
    }

    @Test
    void shouldRefuseCorrectionWhenCategoryBelongsToOtherType() {
        assertThatThrownBy(() -> categoryCorrectionService.remember(
                        aliceId, NoteType.SHOPPING, "mleko", Category.FIRST_AID, false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldIgnoreBlankContentWhenRemembering() {
        categoryCorrectionService.remember(aliceId, NoteType.SHOPPING, "   ", Category.DRINKS, false);

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM category_corrections", Integer.class))
                .isZero();
    }

    private Category categoryOfMilkFor(long userId) {
        return categoryCorrectionService.categorize(userId, NoteType.SHOPPING, "mleko");
    }

    private int correctionCount(long userId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM category_corrections WHERE user_id = ?", Integer.class, userId);
    }
}
