package kniet.capypad.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.AccountService;
import kniet.capypad.access.UserService;
import kniet.capypad.category.Category;
import kniet.capypad.item.ItemResponse;
import kniet.capypad.item.ItemService;
import kniet.capypad.note.NoteResponse;
import kniet.capypad.note.NoteService;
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
class ChangeNotificationServiceTests {

    private static final Instant T0 = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant T1 = Instant.parse("2026-01-01T11:00:00Z");
    private static final Instant T2 = Instant.parse("2026-01-01T12:00:00Z");
    private static final Instant T3 = Instant.parse("2026-01-01T13:00:00Z");
    private static final Instant T4 = Instant.parse("2026-01-01T14:00:00Z");

    @MockitoBean
    private Clock clock;

    @Autowired
    private ChangeNotificationService changeNotificationService;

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

    private long aliceId;
    private long carolId;
    private long annaId;

    @BeforeEach
    void setUp() {
        // Items and visits go with their notes; users are referenced without a cascade, so they go last.
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        at(T0);
        aliceId = userService
                .recordLogin("sub-alice", "alice@example.com", "Alice")
                .getId();
        // Carol and Anna are on the allow-list of the test profile, so they can be linked with; Alice is not.
        carolId = userService
                .recordLogin("sub-carol", "carol@example.com", "Carol")
                .getId();
        annaId = userService
                .recordLogin("sub-anna", "allowed@example.com", "Anna")
                .getId();
    }

    @Test
    void shouldReportNoteWhenPartnerAddedItemAfterVisit() {
        NoteResponse note = sharedWithCarol();
        visit(note, aliceId, T1);

        at(T2);
        itemService.addAll(note.id(), carolId, "mleko");

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).containsExactly(note.id());
    }

    @Test
    void shouldNotReportNoteWhenOnlyOwnItemsAdded() {
        NoteResponse visited = sharedWithCarol();
        NoteResponse neverVisited = sharedWithCarol();
        visit(visited, aliceId, T1);

        at(T2);
        itemService.addAll(visited.id(), aliceId, "mleko");
        itemService.addAll(neverVisited.id(), aliceId, "ser");

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();
    }

    @Test
    void shouldReportNoteWhenNeverVisitedAndPartnerHasItems() {
        NoteResponse note = sharedWithCarol();

        at(T1);
        itemService.addAll(note.id(), carolId, "mleko");

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).containsExactly(note.id());
        // Carol has never visited either, but the only items are her own.
        assertThat(changeNotificationService.changedNoteIdsFor(carolId)).isEmpty();
    }

    @Test
    void shouldNotReportNoteWhenNeverVisitedAndNoteEmpty() {
        sharedWithCarol();

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();
        assertThat(changeNotificationService.changedNoteIdsFor(carolId)).isEmpty();
    }

    @Test
    void shouldNotReportNoteWhenItemCreatedAtSameInstantAsVisit() {
        NoteResponse note = sharedWithCarol();

        at(T1);
        itemService.addAll(note.id(), carolId, "mleko");
        noteService.recordVisit(note.id(), aliceId, T1);

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();
    }

    @Test
    void shouldNotReportNoteWhenItemAddedBeforeVisit() {
        NoteResponse note = sharedWithCarol();

        at(T1);
        itemService.addAll(note.id(), carolId, "mleko");
        visit(note, aliceId, T2);

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();
    }

    @Test
    void shouldReportNoteAgainWhenPartnerAddsAfterNextVisit() {
        NoteResponse note = sharedWithCarol();
        at(T1);
        itemService.addAll(note.id(), carolId, "mleko");
        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).containsExactly(note.id());

        visit(note, aliceId, T2);
        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();

        at(T3);
        itemService.addAll(note.id(), carolId, "ser");
        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).containsExactly(note.id());

        visit(note, aliceId, T4);
        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();
    }

    @Test
    void shouldReportNoteWhenPartnerChangedCategory() {
        NoteResponse note = sharedWithCarol();
        at(T1);
        long itemId = itemService
                .addAll(note.id(), carolId, "ładowarka")
                .orElseThrow()
                .groups()
                .getFirst()
                .items()
                .getFirst()
                .id();
        visit(note, aliceId, T2);

        at(T3);
        // An edit with the content unchanged and another category: only the category changes.
        assertThat(itemService.edit(note.id(), itemId, carolId, "ładowarka", Category.FROZEN))
                .isPresent();

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).containsExactly(note.id());
    }

    @Test
    void shouldReportNoteWhenPartnerEditedItem() {
        NoteResponse note = sharedWithCarol();
        at(T1);
        long itemId = itemService
                .addAll(note.id(), carolId, "ładowarka")
                .orElseThrow()
                .groups()
                .getFirst()
                .items()
                .getFirst()
                .id();
        visit(note, aliceId, T2);

        at(T3);
        assertThat(itemService.edit(note.id(), itemId, carolId, "mleko", Category.OTHER))
                .isPresent();

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).containsExactly(note.id());
    }

    @Test
    void shouldNotReportNoteWhenPartnerSavedItemUnchanged() {
        NoteResponse note = sharedWithCarol();
        at(T1);
        ItemResponse item = itemService
                .addAll(note.id(), carolId, "ładowarka")
                .orElseThrow()
                .groups()
                .getFirst()
                .items()
                .getFirst();
        visit(note, aliceId, T2);

        at(T3);
        assertThat(itemService.edit(note.id(), item.id(), carolId, item.content(), item.category()))
                .isPresent();

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();
    }

    @Test
    void shouldReportNoteWhenPartnerTickedItemOff() {
        NoteResponse note = sharedWithCarol();
        at(T1);
        long itemId = itemService
                .addAll(note.id(), aliceId, "mleko")
                .orElseThrow()
                .groups()
                .getFirst()
                .items()
                .getFirst()
                .id();
        visit(note, aliceId, T2);

        at(T3);
        assertThat(itemService.setDone(note.id(), itemId, carolId, true)).isPresent();

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).containsExactly(note.id());
    }

    @Test
    void shouldNotReportNoteWhenPartnerTickedItemThatWasAlreadyTicked() {
        NoteResponse note = sharedWithCarol();
        at(T1);
        long itemId = itemService
                .addAll(note.id(), aliceId, "mleko")
                .orElseThrow()
                .groups()
                .getFirst()
                .items()
                .getFirst()
                .id();
        itemService.setDone(note.id(), itemId, aliceId, true);
        visit(note, aliceId, T2);

        at(T3);
        assertThat(itemService.setDone(note.id(), itemId, carolId, true)).isPresent();

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();
    }

    @Test
    void shouldNotReportNoteWhenOnlyOwnChangesSinceVisit() {
        NoteResponse note = sharedWithCarol();
        at(T1);
        long itemId = itemService
                .addAll(note.id(), aliceId, "mleko\nser")
                .orElseThrow()
                .groups()
                .getFirst()
                .items()
                .getFirst()
                .id();
        visit(note, aliceId, T2);

        at(T3);
        assertThat(itemService.delete(note.id(), itemId, aliceId)).isPresent();

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();
        // Alice's own deletion is a change for Carol, who has not visited since.
        assertThat(changeNotificationService.changedNoteIdsFor(carolId)).containsExactly(note.id());
    }

    @Test
    void shouldReportNoteWhenPartnerDeletedItem() {
        NoteResponse note = sharedWithCarol();
        at(T1);
        long itemId = itemService
                .addAll(note.id(), carolId, "mleko\nładowarka")
                .orElseThrow()
                .groups()
                .getLast()
                .items()
                .getFirst()
                .id();
        visit(note, aliceId, T2);
        // Carol's older item stays, so the deletion alone is what changed since the visit.
        at(T3);
        assertThat(itemService.delete(note.id(), itemId, carolId)).isPresent();

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).containsExactly(note.id());
    }

    @Test
    void shouldNotReportNoteWhenSharingOnlySwitchedOffAndOn() {
        NoteResponse note = sharedWithCarol();
        visit(note, aliceId, T1);

        at(T2);
        noteService.changeSharing(note.id(), carolId, false);
        noteService.changeSharing(note.id(), aliceId, true);

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();
    }

    @Test
    void shouldNotReportNoteWhenPartnerOnlyRenamedNote() {
        NoteResponse note = sharedWithCarol();
        visit(note, aliceId, T1);

        at(T2);
        assertThat(noteService.rename(note.id(), carolId, "Nowa nazwa")).isPresent();

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();
    }

    @Test
    void shouldNotReportNoteWhenOwnerDeletedIt() {
        NoteResponse note = sharedWithCarol();
        at(T1);
        itemService.addAll(note.id(), carolId, "mleko");
        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).containsExactly(note.id());

        at(T2);
        assertThat(noteService.delete(note.id(), aliceId)).isEqualTo(NoteService.DeleteOutcome.DELETED);

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();
        assertThat(changeNotificationService.changedNoteIdsFor(carolId)).isEmpty();
    }

    @Test
    void shouldNotReportNoteUserCannotReach() {
        NoteResponse carols = noteService.create(carolId, NoteType.SHOPPING, "Carol's");
        accountService.link(carolId, "allowed@example.com");
        noteService.changeSharing(carols.id(), carolId, true);

        at(T1);
        itemService.addAll(carols.id(), annaId, "mleko");

        assertThat(changeNotificationService.changedNoteIdsFor(carolId)).containsExactly(carols.id());
        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();
    }

    @Test
    void shouldKeepVisitsSeparateWhenPairSharesNote() {
        NoteResponse note = sharedWithCarol();
        at(T1);
        itemService.addAll(note.id(), aliceId, "mleko");
        itemService.addAll(note.id(), carolId, "ser");
        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).containsExactly(note.id());
        assertThat(changeNotificationService.changedNoteIdsFor(carolId)).containsExactly(note.id());

        // Alice's visit clears only her notice; Carol's stays until she visits herself.
        visit(note, aliceId, T2);
        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();
        assertThat(changeNotificationService.changedNoteIdsFor(carolId)).containsExactly(note.id());

        visit(note, carolId, T2);
        assertThat(changeNotificationService.changedNoteIdsFor(carolId)).isEmpty();

        at(T3);
        itemService.addAll(note.id(), aliceId, "chleb");
        assertThat(changeNotificationService.changedNoteIdsFor(carolId)).containsExactly(note.id());
        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).isEmpty();
    }

    /** A note Alice created at the current instant and shared with Carol. */
    private NoteResponse sharedWithCarol() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Weekend");
        accountService.link(aliceId, "carol@example.com");
        noteService.changeSharing(note.id(), aliceId, true);
        return note;
    }

    /** Moves the clock to the instant and records the person's visit of the note seen at that instant. */
    private void visit(NoteResponse note, long userId, Instant instant) {
        at(instant);
        noteService.recordVisit(note.id(), userId, instant);
    }

    private void at(Instant instant) {
        when(clock.instant()).thenReturn(instant);
    }
}
