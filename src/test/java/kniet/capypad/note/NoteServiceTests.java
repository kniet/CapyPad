package kniet.capypad.note;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.AccountService;
import kniet.capypad.access.Avatar;
import kniet.capypad.access.UserService;
import kniet.capypad.note.NoteService.DeleteOutcome;
import kniet.capypad.note.NoteService.NameProblem;
import kniet.capypad.note.NoteService.ShareOutcome;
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
class NoteServiceTests {

    private static final Instant EARLIER = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant LATER = Instant.parse("2026-01-02T12:30:00Z");

    @MockitoBean
    private Clock clock;

    @Autowired
    private NoteService noteService;

    @Autowired
    private UserService userService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long aliceId;
    private long bobId;
    private long carolId;

    @BeforeEach
    void setUp() {
        // Items and visits go with their notes; users are referenced without a cascade, so they go last.
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        // Stub the clock before recording logins: users.created_at is NOT NULL.
        when(clock.instant()).thenReturn(EARLIER);
        aliceId = userService
                .recordLogin("sub-alice", "alice@example.com", "Alice")
                .getId();
        bobId = userService.recordLogin("sub-bob", "bob@example.com", "Bob").getId();
        // Carol is on the allow-list of the test profile, so Alice can link with her.
        carolId = userService
                .recordLogin("sub-carol", "carol@example.com", "Carol")
                .getId();
    }

    @Test
    void shouldMakeCreatorOwnerOfUnsharedNoteWhenNoteCreated() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Weekend");

        assertThat(note.owned()).isTrue();
        assertThat(note.shared()).isFalse();
        Map<String, Object> row =
                jdbcTemplate.queryForMap("SELECT owner_id, shared, created_at FROM notes WHERE id = ?", note.id());
        assertThat(row.get("owner_id")).isEqualTo(aliceId);
        assertThat(row.get("shared")).isEqualTo(false);
        assertThat(((Timestamp) row.get("created_at")).toInstant()).isEqualTo(EARLIER);
    }

    @Test
    void shouldUseDefaultNameWhenNameBlank() {
        NoteResponse shopping = noteService.create(aliceId, NoteType.SHOPPING, "   ");
        NoteResponse packing = noteService.create(aliceId, NoteType.PACKING, null);

        assertThat(shopping.name()).isEqualTo("Nowe zakupy");
        assertThat(shopping.type()).isEqualTo(NoteType.SHOPPING);
        assertThat(packing.name()).isEqualTo("Nowy wyjazd");
        assertThat(packing.type()).isEqualTo(NoteType.PACKING);
    }

    @Test
    void shouldNumberDefaultNameWhenCreatorAlreadyHasOne() {
        noteService.create(aliceId, NoteType.SHOPPING, "");

        NoteResponse second = noteService.create(aliceId, NoteType.SHOPPING, "");

        assertThat(second.name()).isEqualTo("Nowe zakupy 2");
    }

    @Test
    void shouldKeepTypedNameWhenItDuplicatesExistingName() {
        noteService.create(aliceId, NoteType.SHOPPING, "Weekend");

        NoteResponse duplicate = noteService.create(aliceId, NoteType.SHOPPING, "Weekend");

        assertThat(duplicate.name()).isEqualTo("Weekend");
        assertThat(noteService.listFor(aliceId)).hasSize(2);
    }

    @Test
    void shouldTrimTypedNameWhenCreating() {
        NoteResponse note = noteService.create(aliceId, NoteType.PACKING, "  Góry  ");

        assertThat(note.name()).isEqualTo("Góry");
        assertThat(jdbcTemplate.queryForObject("SELECT name FROM notes WHERE id = ?", String.class, note.id()))
                .isEqualTo("Góry");
    }

    @Test
    void shouldRejectNameLongerThanMaxLength() {
        String tooLong = "x".repeat(NoteService.MAX_NAME_LENGTH + 1);

        assertThatThrownBy(() -> noteService.create(aliceId, NoteType.SHOPPING, tooLong))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM notes", Integer.class))
                .isZero();

        String longestAllowed = " " + "x".repeat(NoteService.MAX_NAME_LENGTH) + " ";
        assertThat(noteService
                        .create(aliceId, NoteType.SHOPPING, longestAllowed)
                        .name())
                .hasSize(NoteService.MAX_NAME_LENGTH);
    }

    @Test
    void shouldRejectNameWhenItContainsControlCharacter() {
        assertThatThrownBy(() -> noteService.create(aliceId, NoteType.SHOPPING, "Zak\u0000upy"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> noteService.create(aliceId, NoteType.SHOPPING, "Zak\tupy"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM notes", Integer.class))
                .isZero();
    }

    @Test
    void shouldUseDefaultNameWhenNameHoldsOnlyNoBreakSpaces() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "   ");

        assertThat(note.name()).isEqualTo("Nowe zakupy");
    }

    @Test
    void shouldRejectNameWhenItContainsFormatCharacter() {
        assertThatThrownBy(() -> noteService.create(aliceId, NoteType.SHOPPING, "​"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> noteService.create(aliceId, NoteType.SHOPPING, "Zak‮upy"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM notes", Integer.class))
                .isZero();
    }

    @Test
    void shouldKeepEmojiSequenceWhenNameContainsZeroWidthJoiner() {
        String family = "Wyjazd 👨‍👩‍👧";

        NoteResponse note = noteService.create(aliceId, NoteType.PACKING, family);

        assertThat(note.name()).isEqualTo(family);
    }

    @Test
    void shouldListOnlyOwnNotesWhenNotPaired() {
        NoteResponse alices = noteService.create(aliceId, NoteType.SHOPPING, "Alice's");
        NoteResponse bobs = noteService.create(bobId, NoteType.SHOPPING, "Bob's");

        assertThat(noteService.listFor(aliceId)).containsExactly(alices);
        assertThat(noteService.listFor(bobId)).containsExactly(bobs);
    }

    @Test
    void shouldListNewestFirstWhenNotesCreatedAtDifferentTimes() {
        // The newer note is created first, so it has the lower id: only createdAt can put it on top.
        when(clock.instant()).thenReturn(LATER);
        NoteResponse newer = noteService.create(aliceId, NoteType.SHOPPING, "Newer");
        when(clock.instant()).thenReturn(EARLIER);
        NoteResponse older = noteService.create(aliceId, NoteType.SHOPPING, "Older");

        assertThat(noteService.listFor(aliceId)).containsExactly(newer, older);
    }

    @Test
    void shouldListHigherIdFirstWhenCreatedAtEqual() {
        NoteResponse first = noteService.create(aliceId, NoteType.SHOPPING, "First");
        NoteResponse second = noteService.create(aliceId, NoteType.SHOPPING, "Second");

        assertThat(second.id()).isGreaterThan(first.id());
        assertThat(noteService.listFor(aliceId)).containsExactly(second, first);
    }

    @Test
    void shouldReturnEmptyWhenNoteBelongsToOtherUser() {
        NoteResponse bobs = noteService.create(bobId, NoteType.SHOPPING, "Bob's");

        assertThat(noteService.findFor(bobs.id(), aliceId)).isEmpty();
        assertThat(noteService.findFor(bobs.id(), bobId)).contains(bobs);
    }

    @Test
    void shouldReturnEmptyWhenNoteDoesNotExist() {
        NoteResponse alices = noteService.create(aliceId, NoteType.SHOPPING, "Alice's");

        assertThat(noteService.findFor(alices.id() + 1, aliceId)).isEmpty();
    }

    @Test
    void shouldIgnoreOtherUsersNamesWhenPickingDefault() {
        noteService.create(bobId, NoteType.SHOPPING, "");

        NoteResponse alices = noteService.create(aliceId, NoteType.SHOPPING, "");

        assertThat(alices.name()).isEqualTo("Nowe zakupy");
    }

    @Test
    void shouldNumberDefaultNameWhenOtherTypeNoteHasSameName() {
        noteService.create(aliceId, NoteType.PACKING, "Nowe zakupy");

        NoteResponse shopping = noteService.create(aliceId, NoteType.SHOPPING, "");

        assertThat(shopping.name()).isEqualTo("Nowe zakupy 2");
    }

    @Test
    void shouldShowSharedNoteToPartnerAndKeepOthersOut() {
        accountService.link(aliceId, "carol@example.com");
        NoteResponse shared = sharedByAlice("Weekend");
        NoteResponse own = noteService.create(aliceId, NoteType.PACKING, "Góry");
        noteService.create(bobId, NoteType.SHOPPING, "Bob's");

        assertThat(noteService.listFor(carolId)).extracting(NoteResponse::id).containsExactly(shared.id());
        assertThat(noteService.findFor(shared.id(), carolId).orElseThrow())
                .extracting(NoteResponse::shared, NoteResponse::owned)
                .containsExactly(true, false);
        assertThat(noteService.findFor(own.id(), carolId)).isEmpty();
        assertThat(noteService.findFor(shared.id(), bobId)).isEmpty();
        assertThat(noteService.listFor(aliceId)).extracting(NoteResponse::id).containsExactly(own.id(), shared.id());
    }

    @Test
    void shouldHideNoteFromPartnerWhenSharingSwitchedOff() {
        accountService.link(aliceId, "carol@example.com");
        NoteResponse note = sharedByAlice("Weekend");

        // The partner may switch it off too, and so leave the note.
        assertThat(noteService.changeSharing(note.id(), carolId, false)).isEqualTo(ShareOutcome.CHANGED);

        assertThat(noteService.findFor(note.id(), carolId)).isEmpty();
        assertThat(noteService.listFor(carolId)).isEmpty();
        assertThat(noteService.findFor(note.id(), aliceId).orElseThrow().shared())
                .isFalse();
    }

    @Test
    void shouldRefuseSharingWithoutPartner() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Weekend");

        assertThat(noteService.changeSharing(note.id(), aliceId, true)).isEqualTo(ShareOutcome.NO_PARTNER);
        assertThat(noteService.findFor(note.id(), aliceId).orElseThrow().shared())
                .isFalse();
        // Switching off is always allowed, also without a partner.
        assertThat(noteService.changeSharing(note.id(), aliceId, false)).isEqualTo(ShareOutcome.CHANGED);
    }

    @Test
    void shouldAnswerNotFoundWithoutSharingWhenNoteOutOfReach() {
        accountService.link(aliceId, "carol@example.com");
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Weekend");

        // Carol is the partner, but the note is not shared with her yet: she cannot open it herself.
        assertThat(noteService.changeSharing(note.id(), carolId, true)).isEqualTo(ShareOutcome.NOT_FOUND);
        assertThat(noteService.changeSharing(note.id(), bobId, true)).isEqualTo(ShareOutcome.NOT_FOUND);
        assertThat(noteService.changeSharing(note.id() + 1000, aliceId, true)).isEqualTo(ShareOutcome.NOT_FOUND);
        assertThat(noteService.findFor(note.id(), aliceId).orElseThrow().shared())
                .isFalse();
    }

    @Test
    void shouldUnshareNotesOfBothWhenPairSplits() {
        accountService.link(aliceId, "carol@example.com");
        NoteResponse alices = sharedByAlice("Weekend");
        NoteResponse carols = noteService.create(carolId, NoteType.SHOPPING, "Carol's");
        noteService.changeSharing(carols.id(), carolId, true);
        NoteResponse bobs = noteService.create(bobId, NoteType.SHOPPING, "Bob's");

        accountService.unlink(carolId);

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM notes WHERE shared", Integer.class))
                .isZero();
        assertThat(noteService.listFor(aliceId)).extracting(NoteResponse::id).containsExactly(alices.id());
        assertThat(noteService.listFor(carolId)).extracting(NoteResponse::id).containsExactly(carols.id());
        assertThat(noteService.listFor(bobId)).extracting(NoteResponse::id).containsExactly(bobs.id());
    }

    @Test
    void shouldSkipNameOfSharedNoteWhenPickingDefault() {
        accountService.link(aliceId, "carol@example.com");
        NoteResponse alices = sharedByAlice("");

        NoteResponse carols = noteService.create(carolId, NoteType.SHOPPING, "");

        assertThat(alices.name()).isEqualTo("Nowe zakupy");
        assertThat(carols.name()).isEqualTo("Nowe zakupy 2");
    }

    @Test
    void shouldListOwnerFirstThenPartnerOnlyForSharedNotes() {
        accountService.link(aliceId, "carol@example.com");
        accountService.changeAvatar(carolId, Avatar.FOX);
        NoteResponse carols = noteService.create(carolId, NoteType.SHOPPING, "Carol's");
        noteService.changeSharing(carols.id(), carolId, true);
        NoteResponse alicesOwn = noteService.create(aliceId, NoteType.PACKING, "Góry");
        noteService.create(bobId, NoteType.SHOPPING, "Bob's");

        assertThat(noteService.peopleByNoteFor(aliceId))
                .containsOnlyKeys(carols.id(), alicesOwn.id())
                .containsEntry(
                        carols.id(),
                        List.of(
                                new PersonResponse("Carol", Avatar.FOX, false, true),
                                new PersonResponse("Alice", Avatar.CAPY, true, false)))
                .containsEntry(alicesOwn.id(), List.of(new PersonResponse("Alice", Avatar.CAPY, true, true)));
    }

    @Test
    void shouldNamePersonByEmailWhenDisplayNameMissing() {
        long annaId =
                userService.recordLogin("sub-anna", "allowed@example.com", null).getId();
        NoteResponse note = noteService.create(annaId, NoteType.SHOPPING, "Weekend");

        assertThat(noteService.peopleByNoteFor(annaId))
                .containsEntry(note.id(), List.of(new PersonResponse("allowed@example.com", Avatar.CAPY, true, true)));
    }

    @Test
    void shouldFindAuthorsAmongOwnerAndPartnerEvenWhenNotShared() {
        accountService.link(aliceId, "carol@example.com");
        NoteResponse note = sharedByAlice("Weekend");
        noteService.changeSharing(note.id(), aliceId, false);

        assertThat(noteService.authorsFor(note.id(), aliceId))
                .containsOnlyKeys(aliceId, carolId)
                .containsEntry(aliceId, new PersonResponse("Alice", Avatar.CAPY, true, true))
                .containsEntry(carolId, new PersonResponse("Carol", Avatar.CAPY, false, false));
        // Out of reach: no authors at all.
        assertThat(noteService.authorsFor(note.id(), carolId)).isEmpty();
        assertThat(noteService.authorsFor(note.id(), bobId)).isEmpty();
    }

    @Test
    void shouldSetLastVisitedAtWhenOwnerVisits() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Weekend");
        Instant seenAt = LATER.minusSeconds(60);
        when(clock.instant()).thenReturn(LATER);

        noteService.recordVisit(note.id(), aliceId, seenAt);

        // The visit is the instant the items were read, not the instant it was saved.
        assertThat(lastVisitedAt(note, aliceId)).isEqualTo(seenAt);
    }

    @Test
    void shouldRecordVisitOfPartnerWhenNoteShared() {
        accountService.link(aliceId, "carol@example.com");
        NoteResponse note = sharedByAlice("Weekend");

        noteService.recordVisit(note.id(), carolId, EARLIER);

        assertThat(lastVisitedAt(note, carolId)).isEqualTo(EARLIER);
        assertThat(lastVisitedAt(note, aliceId)).isNull();
    }

    @Test
    void shouldChangeNothingWhenVisitorCannotReachNote() {
        accountService.link(bobId, "carol@example.com");
        NoteResponse bobs = noteService.create(bobId, NoteType.SHOPPING, "Bob's");
        noteService.recordVisit(bobs.id(), bobId, EARLIER);
        List<Map<String, Object>> before = visitRows();
        when(clock.instant()).thenReturn(LATER);

        noteService.recordVisit(bobs.id(), aliceId, LATER);
        // The partner, while the note is not shared.
        noteService.recordVisit(bobs.id(), carolId, LATER);
        noteService.recordVisit(bobs.id() + 1000, bobId, LATER);

        assertThat(visitRows()).isEqualTo(before);
    }

    @Test
    void shouldNotMoveVisitBackWhenOlderSeenAtRecorded() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Weekend");
        when(clock.instant()).thenReturn(LATER);
        noteService.recordVisit(note.id(), aliceId, LATER);

        noteService.recordVisit(note.id(), aliceId, EARLIER);

        assertThat(lastVisitedAt(note, aliceId)).isEqualTo(LATER);
    }

    @Test
    void shouldCapVisitAtNowWhenSeenAtInFuture() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Weekend");
        when(clock.instant()).thenReturn(LATER);

        noteService.recordVisit(note.id(), aliceId, LATER.plusSeconds(3600));

        assertThat(lastVisitedAt(note, aliceId)).isEqualTo(LATER);
    }

    @Test
    void shouldStoreTrimmedNameAndKeepTypeWhenOwnerRenamesNote() {
        NoteResponse note = noteService.create(aliceId, NoteType.PACKING, "Góry");

        NoteResponse renamed =
                noteService.rename(note.id(), aliceId, "  Tatry \t").orElseThrow();

        assertThat(renamed.name()).isEqualTo("Tatry");
        assertThat(renamed.type()).isEqualTo(NoteType.PACKING);
        assertThat(noteService.findFor(note.id(), aliceId).orElseThrow())
                .extracting(NoteResponse::name, NoteResponse::type)
                .containsExactly("Tatry", NoteType.PACKING);
    }

    @Test
    void shouldLetPartnerRenameSharedNote() {
        accountService.link(aliceId, "carol@example.com");
        NoteResponse note = sharedByAlice("Weekend");

        noteService.rename(note.id(), carolId, "Sobota").orElseThrow();

        assertThat(noteService.listFor(aliceId)).extracting(NoteResponse::name).containsExactly("Sobota");
        assertThat(noteService.listFor(carolId)).extracting(NoteResponse::name).containsExactly("Sobota");
    }

    @Test
    void shouldReturnEmptyWithoutRenamingWhenRenamerCannotReachNote() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Weekend");

        assertThat(noteService.rename(note.id(), bobId, "Przejęta")).isEmpty();
        // Access goes first: a name the rule refuses gives the same empty answer, not an exception.
        assertThat(noteService.rename(note.id(), bobId, " ")).isEmpty();
        assertThat(noteService.rename(note.id() + 1000, aliceId, "Nowa")).isEmpty();

        assertThat(noteService.findFor(note.id(), aliceId).orElseThrow().name()).isEqualTo("Weekend");
    }

    @Test
    void shouldThrowWithoutRenamingWhenNewNameRefused() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Weekend");
        String tooLong = "x".repeat(NoteService.MAX_NAME_LENGTH + 1);

        assertThatThrownBy(() -> noteService.rename(note.id(), aliceId, "   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> noteService.rename(note.id(), aliceId, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> noteService.rename(note.id(), aliceId, tooLong))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> noteService.rename(note.id(), aliceId, "Zak\u0000upy"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(noteService.findFor(note.id(), aliceId).orElseThrow().name()).isEqualTo("Weekend");
    }

    @Test
    void shouldReportRenameProblemOnlyForEmptyTooLongOrControlCharacter() {
        assertThat(NoteService.renameProblem("")).contains(NameProblem.EMPTY);
        assertThat(NoteService.renameProblem(NoteService.trimName("  "))).contains(NameProblem.EMPTY);
        assertThat(NoteService.renameProblem("x".repeat(NoteService.MAX_NAME_LENGTH)))
                .isEmpty();
        assertThat(NoteService.renameProblem("x".repeat(NoteService.MAX_NAME_LENGTH + 1)))
                .contains(NameProblem.TOO_LONG);
        assertThat(NoteService.renameProblem("Zak​upy")).contains(NameProblem.CONTROL_CHARACTER);
        assertThat(NoteService.renameProblem("Zakupy")).isEmpty();
        // At creation a blank name is no problem: it gets a default name.
        assertThat(NoteService.nameProblem("")).isEmpty();
    }

    @Test
    void shouldDeleteNoteWithItemsAndVisitsWhenOwnerDeletesIt() {
        accountService.link(aliceId, "carol@example.com");
        NoteResponse note = sharedByAlice("Weekend");
        jdbcTemplate.update(
                "INSERT INTO items (note_id, content, category, category_set_by_user, created_by, created_at)"
                        + " VALUES (?, 'mleko', 'DAIRY', false, ?, ?)",
                note.id(),
                carolId,
                Timestamp.from(EARLIER));
        noteService.recordVisit(note.id(), carolId, EARLIER);
        NoteResponse other = noteService.create(aliceId, NoteType.PACKING, "Góry");

        assertThat(noteService.delete(note.id(), aliceId)).isEqualTo(DeleteOutcome.DELETED);

        assertThat(rowCount("notes", note)).isZero();
        assertThat(rowCount("note_visits", note)).isZero();
        assertThat(rowCount("items", note)).isZero();
        assertThat(noteService.listFor(aliceId)).extracting(NoteResponse::id).containsExactly(other.id());
        assertThat(noteService.listFor(carolId)).isEmpty();
    }

    @Test
    void shouldRefuseDeleteByPartner() {
        accountService.link(aliceId, "carol@example.com");
        NoteResponse note = sharedByAlice("Weekend");

        assertThat(noteService.delete(note.id(), carolId)).isEqualTo(DeleteOutcome.NOT_OWNER);

        assertThat(rowCount("notes", note)).isEqualTo(1);
    }

    @Test
    void shouldAnswerNotFoundWithoutDeletingWhenDeleterCannotReachNote() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Weekend");

        assertThat(noteService.delete(note.id(), bobId)).isEqualTo(DeleteOutcome.NOT_FOUND);
        assertThat(noteService.delete(note.id() + 1000, aliceId)).isEqualTo(DeleteOutcome.NOT_FOUND);

        assertThat(rowCount("notes", note)).isEqualTo(1);
    }

    @Test
    void shouldAnswerNotFoundWhenNoteAlreadyDeleted() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Weekend");
        noteService.delete(note.id(), aliceId);

        assertThat(noteService.delete(note.id(), aliceId)).isEqualTo(DeleteOutcome.NOT_FOUND);
    }

    /** A note of Alice shared with her partner, who must be linked already. */
    @Test
    void shouldDigestItemsOnlyOfNotesThePersonMayReach() {
        accountService.link(aliceId, "carol@example.com");
        NoteResponse shared = sharedByAlice("Wspólna");
        NoteResponse privateOfAlice = noteService.create(aliceId, NoteType.SHOPPING, "Prywatna");
        NoteResponse bobs = noteService.create(bobId, NoteType.SHOPPING, "Boba");
        insertItem(shared, "mleko", false);
        insertItem(shared, "chleb", true);
        insertItem(privateOfAlice, "ser", false);
        insertItem(bobs, "woda", false);

        Map<Long, NoteDigest> carols = noteService.digestsFor(carolId);

        assertThat(carols).containsOnlyKeys(shared.id());
        assertThat(carols.get(shared.id()))
                .isEqualTo(new NoteDigest(2, 1, List.of("mleko"), List.of("mleko", "chleb")));
        assertThat(noteService.digestsFor(aliceId)).containsOnlyKeys(shared.id(), privateOfAlice.id());
    }

    @Test
    void shouldRecordChangeOnlyForwardAndOnlyWhenNoteReachable() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Moja");
        when(clock.instant()).thenReturn(LATER);
        noteService.recordChange(note.id(), aliceId);
        when(clock.instant()).thenReturn(EARLIER);
        noteService.recordChange(note.id(), aliceId);
        noteService.recordChange(note.id(), bobId);

        assertThat(jdbcTemplate.queryForList(
                        "SELECT user_id, last_changed_at FROM note_changes WHERE note_id = ?", note.id()))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.get("user_id")).isEqualTo(aliceId);
                    assertThat(((Timestamp) row.get("last_changed_at")).toInstant())
                            .isEqualTo(LATER);
                });
    }

    private void insertItem(NoteResponse note, String content, boolean done) {
        jdbcTemplate.update(
                "INSERT INTO items (note_id, content, category, category_set_by_user, created_by, created_at, done)"
                        + " VALUES (?, ?, 'OTHER', FALSE, ?, now(), ?)",
                note.id(),
                content,
                aliceId,
                done);
    }

    @Test
    void shouldMoveVersionWhenNoteIsRenamedSharedOrChanged() {
        accountService.link(aliceId, "carol@example.com");
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long created = noteService.versionOf(note.id(), aliceId).orElseThrow();

        noteService.rename(note.id(), aliceId, "Sobota");
        long renamed = noteService.versionOf(note.id(), aliceId).orElseThrow();
        noteService.changeSharing(note.id(), aliceId, true);
        long shared = noteService.versionOf(note.id(), aliceId).orElseThrow();
        noteService.recordChange(note.id(), carolId);
        long changed = noteService.versionOf(note.id(), aliceId).orElseThrow();

        assertThat(renamed).isGreaterThan(created);
        assertThat(shared).isGreaterThan(renamed);
        assertThat(changed).isGreaterThan(shared);
        assertThat(noteService.versionOf(note.id(), bobId)).isEmpty();
    }

    private NoteResponse sharedByAlice(String name) {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, name);
        assertThat(noteService.changeSharing(note.id(), aliceId, true)).isEqualTo(ShareOutcome.CHANGED);
        return noteService.findFor(note.id(), aliceId).orElseThrow();
    }

    private int rowCount(String table, NoteResponse note) {
        String column = "notes".equals(table) ? "id" : "note_id";
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE " + column + " = ?", Integer.class, note.id());
    }

    private Instant lastVisitedAt(NoteResponse note, long userId) {
        List<Timestamp> visits = jdbcTemplate.queryForList(
                "SELECT last_visited_at FROM note_visits WHERE note_id = ? AND user_id = ?",
                Timestamp.class,
                note.id(),
                userId);
        return visits.isEmpty() ? null : visits.getFirst().toInstant();
    }

    private List<Map<String, Object>> visitRows() {
        return jdbcTemplate.queryForList("SELECT * FROM note_visits ORDER BY note_id, user_id");
    }
}
