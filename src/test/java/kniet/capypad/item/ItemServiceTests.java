package kniet.capypad.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.AccountService;
import kniet.capypad.access.Avatar;
import kniet.capypad.access.UserService;
import kniet.capypad.category.Category;
import kniet.capypad.category.CategoryOrderService;
import kniet.capypad.item.ItemService.BatchProblem;
import kniet.capypad.item.ItemService.ItemBatchProblem;
import kniet.capypad.note.NoteResponse;
import kniet.capypad.note.NoteService;
import kniet.capypad.note.NoteType;
import kniet.capypad.note.PersonResponse;
import kniet.capypad.notification.ChangeNotificationService;
import org.assertj.core.groups.Tuple;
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
class ItemServiceTests {

    private static final Instant EARLIER = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant LATER = Instant.parse("2026-01-02T12:30:00Z");

    @MockitoBean
    private Clock clock;

    @Autowired
    private ItemService itemService;

    @Autowired
    private NoteService noteService;

    @Autowired
    private UserService userService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ChangeNotificationService changeNotificationService;

    @Autowired
    private CategoryOrderService categoryOrderService;

    private long aliceId;
    private long bobId;

    @BeforeEach
    void setUp() {
        // Items and visits go with their notes; users are referenced without a cascade, so they go last.
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        when(clock.instant()).thenReturn(EARLIER);
        aliceId = userService
                .recordLogin("sub-alice", "alice@example.com", "Alice")
                .getId();
        bobId = userService.recordLogin("sub-bob", "bob@example.com", "Bob").getId();
    }

    @Test
    void shouldAddOneItemPerNonBlankLineWhenBatchSubmitted() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");

        NoteItemsResponse response =
                itemService.addAll(note.id(), aliceId, "mleko 2l\n\nładowarka").orElseThrow();

        assertThat(response.note()).isEqualTo(note);
        assertThat(contentsByGroup(response))
                .containsExactly(
                        Map.entry(Category.DAIRY, List.of("mleko 2l")),
                        Map.entry(Category.OTHER, List.of("ładowarka")));
        assertThat(categoryIds(response)).isEqualTo(Category.forType(NoteType.SHOPPING));
        assertThat(itemCount()).isEqualTo(2);
    }

    @Test
    void shouldKeepLineOrderWhenItemsOfOneBatchShareCategory() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");

        NoteItemsResponse response =
                itemService.addAll(note.id(), aliceId, "ser\r\nmleko").orElseThrow();

        assertThat(contentsByGroup(response)).containsExactly(Map.entry(Category.DAIRY, List.of("ser", "mleko")));
    }

    @Test
    void shouldPutLaterItemAfterEarlierWhenAddedInSeparateBatches() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        // The later item is stored first, so it has the lower id: only created_at can put it last.
        when(clock.instant()).thenReturn(LATER);
        itemService.addAll(note.id(), aliceId, "ser");
        when(clock.instant()).thenReturn(EARLIER);
        itemService.addAll(note.id(), aliceId, "mleko");

        NoteItemsResponse response = itemService.listFor(note.id(), aliceId).orElseThrow();

        assertThat(contentsByGroup(response)).containsExactly(Map.entry(Category.DAIRY, List.of("mleko", "ser")));
    }

    @Test
    void shouldStoreAuthorAndRuleCategoryWhenItemsAdded() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");

        itemService.addAll(note.id(), aliceId, "mleko\npomidory");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT note_id, content, category, category_set_by_user, created_by, created_at FROM items ORDER BY id");
        assertThat(rows)
                .extracting(
                        row -> row.get("note_id"),
                        row -> row.get("content"),
                        row -> row.get("category"),
                        row -> row.get("category_set_by_user"),
                        row -> row.get("created_by"),
                        row -> ((Timestamp) row.get("created_at")).toInstant())
                .containsExactly(
                        tuple(note.id(), "mleko", "DAIRY", false, aliceId, EARLIER),
                        tuple(note.id(), "pomidory", "PRODUCE", false, aliceId, EARLIER));
    }

    @Test
    void shouldReturnEmptyAndStoreNothingWhenUserCannotReachNote() {
        NoteResponse bobs = noteService.create(bobId, NoteType.SHOPPING, "Bob's");
        long itemId = onlyItem(itemService.addAll(bobs.id(), bobId, "ładowarka").orElseThrow())
                .id();

        assertThat(itemService.addAll(bobs.id(), aliceId, "mleko")).isEmpty();
        assertThat(itemService.listFor(bobs.id(), aliceId)).isEmpty();
        assertThat(itemService.edit(bobs.id(), itemId, aliceId, "ładowarka", Category.FROZEN))
                .isEmpty();

        assertThat(itemCount()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForMap("SELECT category, category_set_by_user FROM items WHERE id = ?", itemId))
                .containsEntry("category", "OTHER")
                .containsEntry("category_set_by_user", false);
    }

    @Test
    void shouldRejectBatchAndStoreNothingWhenBatchHasProblem() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");

        assertThatThrownBy(() -> itemService.addAll(note.id(), aliceId, "mleko\nse\u0000r"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> itemService.addAll(note.id(), aliceId, " \n "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(itemCount()).isZero();
    }

    @Test
    void shouldGroupItemAsOtherWhenStoredCategoryIsOutsideNoteType() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        itemService.addAll(note.id(), aliceId, "mleko\nser");
        jdbcTemplate.update("UPDATE items SET category = 'ELECTRONICS' WHERE content = 'mleko'");

        NoteItemsResponse response = itemService.listFor(note.id(), aliceId).orElseThrow();

        assertThat(contentsByGroup(response))
                .containsExactly(
                        Map.entry(Category.DAIRY, List.of("ser")), Map.entry(Category.OTHER, List.of("mleko")));
        assertThat(response.groups().getLast().items().getFirst().category()).isEqualTo(Category.OTHER);
    }

    @Test
    void shouldGroupInPairOrderWhenPartnerChangedOrder() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long carolId = addCarol(note);
        itemService.addAll(note.id(), aliceId, "mleko\nchleb\nładowarka");
        List<Category> reversed = new ArrayList<>(Category.forType(NoteType.SHOPPING));
        Collections.reverse(reversed);
        categoryOrderService.change(carolId, NoteType.SHOPPING, reversed);

        NoteItemsResponse response = itemService.listFor(note.id(), aliceId).orElseThrow();

        assertThat(contentsByGroup(response).stream().map(Map.Entry::getKey))
                .containsExactly(Category.OTHER, Category.DAIRY, Category.BAKERY);
        assertThat(categoryIds(response)).isEqualTo(reversed);
    }

    @Test
    void shouldListNoGroupsWhenNoteHasNoItems() {
        NoteResponse note = noteService.create(aliceId, NoteType.PACKING, "Góry");

        NoteItemsResponse response = itemService.listFor(note.id(), aliceId).orElseThrow();

        assertThat(response.groups()).isEmpty();
        assertThat(categoryIds(response)).isEqualTo(Category.forType(NoteType.PACKING));
    }

    @Test
    void shouldDeleteItemsWhenNoteDeleted() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        NoteResponse other = noteService.create(aliceId, NoteType.SHOPPING, "Inna");
        itemService.addAll(note.id(), aliceId, "mleko\nser");
        itemService.addAll(other.id(), aliceId, "chleb");

        jdbcTemplate.update("DELETE FROM notes WHERE id = ?", note.id());

        assertThat(jdbcTemplate.queryForList("SELECT content FROM items", String.class))
                .containsExactly("chleb");
    }

    @Test
    void shouldMergeRepeatedLinesAndStoreTheRestWhenMerging() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        itemService.addAll(note.id(), aliceId, "mleko\nchleb");
        when(clock.instant()).thenReturn(LATER);

        ItemAddResult result = itemService
                .add(note.id(), aliceId, "Mleka\nSer\nJabłka\nChleb", true, true)
                .orElseThrow();

        assertThat(result.merged())
                .containsExactly(
                        new ItemMergeResponse(itemIdOf("mleko"), "mleko", false),
                        new ItemMergeResponse(itemIdOf("chleb"), "chleb", false));
        assertThat(result.added()).containsExactly(itemIdOf("Ser"), itemIdOf("Jabłka"));
        assertThat(itemCount()).isEqualTo(4);
        assertThat(result.items())
                .isEqualTo(itemService.listFor(note.id(), aliceId).orElseThrow());
    }

    @Test
    void shouldBringTickedDuplicateBackWhenMerging() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long carolId = addCarol(note);
        itemService.addAll(note.id(), carolId, "jajka");
        itemService.setDone(note.id(), itemIdOf("jajka"), carolId, true);
        noteService.recordVisit(note.id(), carolId, LATER);
        when(clock.instant()).thenReturn(LATER.plusSeconds(60));

        ItemAddResult result =
                itemService.add(note.id(), aliceId, "Jajko", true, true).orElseThrow();

        assertThat(result.merged()).containsExactly(new ItemMergeResponse(itemIdOf("jajka"), "jajka", true));
        assertThat(result.added()).isEmpty();
        assertThat(onlyItem(result.items()).done()).isFalse();
        // Bringing the item back is a change the partner sees.
        assertThat(changeNotificationService.changedNoteIdsFor(carolId)).containsExactly(note.id());
    }

    @Test
    void shouldChangeNothingWhenLineMergesIntoOpenItem() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long carolId = addCarol(note);
        itemService.addAll(note.id(), carolId, "mleko");
        noteService.recordVisit(note.id(), carolId, LATER);
        String version = itemService.versionFor(note.id(), aliceId).orElseThrow();
        when(clock.instant()).thenReturn(LATER.plusSeconds(60));

        ItemAddResult result =
                itemService.add(note.id(), aliceId, "Mleko", true, true).orElseThrow();

        assertThat(result.merged()).containsExactly(new ItemMergeResponse(itemIdOf("mleko"), "mleko", false));
        assertThat(itemService.versionFor(note.id(), aliceId)).contains(version);
        assertThat(changeNotificationService.changedNoteIdsFor(carolId)).isEmpty();
    }

    @Test
    void shouldMergeLineIntoItemStoredEarlierBySameSubmission() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");

        ItemAddResult result = itemService
                .add(note.id(), aliceId, "Mleko\nMleka\nMleko", true, true)
                .orElseThrow();

        long milk = itemIdOf("Mleko");
        assertThat(result.added()).containsExactly(milk);
        assertThat(result.merged()).containsExactly(new ItemMergeResponse(milk, "Mleko", false));
        assertThat(itemCount()).isEqualTo(1);
    }

    @Test
    void shouldStoreRepeatsWhenNotMerging() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        itemService.addAll(note.id(), aliceId, "mleko");

        ItemAddResult result =
                itemService.add(note.id(), aliceId, "mleka\nmleko", false, true).orElseThrow();

        assertThat(result.merged()).isEmpty();
        assertThat(result.added()).hasSize(2);
        assertThat(contentsByGroup(result.items()))
                .containsExactly(Map.entry(Category.DAIRY, List.of("mleko", "mleka", "mleko")));
    }

    @Test
    void shouldPutEveryNewItemInOtherWhenCategoriesAreNotAutomatic() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");

        ItemAddResult result =
                itemService.add(note.id(), aliceId, "Mleko\nChleb", true, false).orElseThrow();

        assertThat(contentsByGroup(result.items()))
                .containsExactly(Map.entry(Category.OTHER, List.of("Mleko", "Chleb")));
    }

    @Test
    void shouldStoreNothingWhenPersonCannotReachNote() {
        NoteResponse bobs = noteService.create(bobId, NoteType.SHOPPING, "Bob's");
        itemService.addAll(bobs.id(), bobId, "mleko");

        assertThat(itemService.add(bobs.id(), aliceId, "ser\nmleko", true, true))
                .isEmpty();
        assertThat(itemService.add(bobs.id() + 1000, aliceId, "ser", true, true))
                .isEmpty();
        assertThat(itemService.preview(bobs.id(), aliceId, "mleko")).isEmpty();
        assertThat(itemService.restore(bobs.id(), aliceId, "ser", Category.DAIRY, false))
                .isEmpty();
        assertThat(itemCount()).isEqualTo(1);
    }

    @Test
    void shouldRejectBatchAndStoreNothingWhenMergedBatchHasProblem() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");

        assertThatThrownBy(() -> itemService.add(note.id(), aliceId, "mleko\nse\u0000r", true, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> itemService.add(note.id(), aliceId, " \n ", true, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(itemCount()).isZero();
    }

    @Test
    void shouldPreviewCategoryAndDuplicateWhenLineRepeatsItem() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        itemService.addAll(note.id(), aliceId, "jajka");
        itemService.setDone(note.id(), itemIdOf("jajka"), aliceId, true);

        assertThat(itemService.preview(note.id(), aliceId, " jajko ").orElseThrow())
                .isEqualTo(new ItemPreviewResponse(
                        Category.DAIRY, new ItemPreviewResponse.Duplicate(itemIdOf("jajka"), "jajka", true)));
        assertThat(itemService.preview(note.id(), aliceId, "chleb").orElseThrow())
                .isEqualTo(new ItemPreviewResponse(Category.BAKERY, null));
        assertThat(itemService.preview(note.id(), aliceId, "").orElseThrow())
                .isEqualTo(new ItemPreviewResponse(Category.OTHER, null));
        assertThat(itemService.preview(note.id(), aliceId, "x".repeat(500))).isPresent();
    }

    @Test
    void shouldRestoreDeletedItemWithItsCategoryAndState() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long carolId = addCarol(note);
        itemService.addAll(note.id(), aliceId, "mleko\nser");
        noteService.recordVisit(note.id(), carolId, LATER);
        when(clock.instant()).thenReturn(LATER.plusSeconds(60));

        NoteItemsResponse restored = itemService
                .restore(note.id(), aliceId, "Ketchup", Category.FROZEN, true)
                .orElseThrow();

        long itemId = itemIdOf("Ketchup");
        assertThat(row(itemId))
                .containsEntry("category", "FROZEN")
                .containsEntry("category_set_by_user", true)
                .containsEntry("done", true);
        assertThat(restored.groups().stream().flatMap(group -> group.items().stream()))
                .anyMatch(item -> item.id() == itemId && item.done());
        assertThat(changeNotificationService.changedNoteIdsFor(carolId)).containsExactly(note.id());
        // The rule's own category is not counted as picked by hand.
        itemService.restore(note.id(), aliceId, "Mleko", Category.DAIRY, false);
        assertThat(row(itemIdOf("Mleko"))).containsEntry("category_set_by_user", false);
    }

    @Test
    void shouldRefuseRestoreWithCategoryOfOtherType() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");

        assertThatThrownBy(() -> itemService.restore(note.id(), aliceId, "Mleko", Category.ELECTRONICS, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(itemCount()).isZero();
    }

    @Test
    void shouldNotCheckRepeatsWhenAddingAll() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        itemService.addAll(note.id(), aliceId, "mleko");

        NoteItemsResponse response =
                itemService.addAll(note.id(), aliceId, "mleka\nmleko").orElseThrow();

        assertThat(contentsByGroup(response))
                .containsExactly(Map.entry(Category.DAIRY, List.of("mleko", "mleka", "mleko")));
        assertThat(itemCount()).isEqualTo(3);
    }

    @Test
    void shouldReportEmptyWhenBatchHoldsOnlyBlankLines() {
        assertThat(ItemService.batchProblem("\n  \r\n\u00A0\t\n"))
                .contains(new BatchProblem(ItemBatchProblem.EMPTY, 0));
        assertThat(ItemService.batchProblem("")).contains(new BatchProblem(ItemBatchProblem.EMPTY, 0));
        assertThat(ItemService.batchProblem(null)).contains(new BatchProblem(ItemBatchProblem.EMPTY, 0));
    }

    @Test
    void shouldReportTooManyLinesWhenBatchHoldsMoreThanFiftyItems() {
        String fifty = "mleko\n".repeat(ItemService.MAX_LINES_PER_BATCH);

        assertThat(ItemService.batchProblem(fifty + "\n\n")).isEmpty();
        assertThat(ItemService.batchProblem(fifty + "ser"))
                .contains(new BatchProblem(ItemBatchProblem.TOO_MANY_LINES, 0));
    }

    @Test
    void shouldReportTooManyLinesWhenRawTextExceedsMaxBatchLength() {
        String fullPaddedBatch =
                ("  " + "x".repeat(ItemService.MAX_CONTENT_LENGTH) + "  \r\n").repeat(ItemService.MAX_LINES_PER_BATCH);
        String longestPadded = "mleko" + " ".repeat(ItemService.MAX_BATCH_LENGTH - "mleko".length());

        assertThat(ItemService.batchProblem(fullPaddedBatch)).isEmpty();
        assertThat(ItemService.batchProblem(longestPadded)).isEmpty();
        assertThat(ItemService.batchProblem(longestPadded + " "))
                .contains(new BatchProblem(ItemBatchProblem.TOO_MANY_LINES, 0));
        assertThat(ItemService.batchProblem("\n".repeat(1_000_000)))
                .contains(new BatchProblem(ItemBatchProblem.TOO_MANY_LINES, 0));
    }

    @Test
    void shouldReportTooLongWithLineNumberWhenLineExceedsMaxLength() {
        String longest = "  " + "x".repeat(ItemService.MAX_CONTENT_LENGTH) + "  ";
        String tooLong = "x".repeat(ItemService.MAX_CONTENT_LENGTH + 1);

        assertThat(ItemService.batchProblem(longest)).isEmpty();
        assertThat(ItemService.batchProblem("mleko\n\n" + tooLong + "\nser"))
                .contains(new BatchProblem(ItemBatchProblem.TOO_LONG, 3));
    }

    @Test
    void shouldReportControlCharacterWithLineNumberWhenLineContainsOne() {
        assertThat(ItemService.batchProblem("mleko\nse\tr"))
                .contains(new BatchProblem(ItemBatchProblem.CONTROL_CHARACTER, 2));
        assertThat(ItemService.batchProblem("\r\n\r\nmle\u200Bko"))
                .contains(new BatchProblem(ItemBatchProblem.CONTROL_CHARACTER, 3));
        assertThat(ItemService.batchProblem("\tmleko\t")).isEmpty();
    }

    @Test
    void shouldRecomputeCategoryWhenContentEditedAndCategoryUnchanged() {
        NoteResponse note = noteService.create(aliceId, NoteType.PACKING, "Góry");
        long itemId = onlyItem(
                        itemService.addAll(note.id(), aliceId, "szczotka").orElseThrow())
                .id();
        assertThat(row(itemId)).containsEntry("category", "COSMETICS");

        NoteItemsResponse response = itemService
                .edit(note.id(), itemId, aliceId, "szczotka do butów", Category.COSMETICS)
                .orElseThrow();

        assertThat(contentsByGroup(response))
                .containsExactly(Map.entry(Category.CLOTHES, List.of("szczotka do butów")));
        assertThat(row(itemId))
                .containsEntry("content", "szczotka do butów")
                .containsEntry("category", "CLOTHES")
                .containsEntry("category_set_by_user", false);
        assertThat(itemService.listFor(note.id(), aliceId).orElseThrow()).isEqualTo(response);
    }

    @Test
    void shouldKeepManualCategoryWhenContentEditedAndCategoryUnchanged() {
        NoteResponse note = noteService.create(aliceId, NoteType.PACKING, "Góry");
        long itemId = onlyItem(
                        itemService.addAll(note.id(), aliceId, "szczotka").orElseThrow())
                .id();
        // Another category than the shown one, so it is stored as set by the user.
        itemService.edit(note.id(), itemId, aliceId, "szczotka", Category.GEAR);

        itemService.edit(note.id(), itemId, aliceId, "szczotka do butów", Category.GEAR);

        assertThat(row(itemId))
                .containsEntry("content", "szczotka do butów")
                .containsEntry("category", "GEAR")
                .containsEntry("category_set_by_user", true);
    }

    @Test
    void shouldSetManualCategoryWhenOtherCategoryChosen() {
        NoteResponse note = noteService.create(aliceId, NoteType.PACKING, "Góry");
        long itemId = onlyItem(
                        itemService.addAll(note.id(), aliceId, "szczotka").orElseThrow())
                .id();

        itemService.edit(note.id(), itemId, aliceId, "szczotka", Category.GEAR);

        assertThat(row(itemId))
                .containsEntry("content", "szczotka")
                .containsEntry("category", "GEAR")
                .containsEntry("category_set_by_user", true);

        // The rule would give CLOTHES for the new content; the chosen category wins.
        itemService.edit(note.id(), itemId, aliceId, "szczotka do butów", Category.ELECTRONICS);

        assertThat(row(itemId))
                .containsEntry("content", "szczotka do butów")
                .containsEntry("category", "ELECTRONICS")
                .containsEntry("category_set_by_user", true);
    }

    @Test
    void shouldChangeNothingWhenContentAndCategoryUnchanged() {
        NoteResponse note = noteService.create(aliceId, NoteType.PACKING, "Góry");
        long itemId = onlyItem(
                        itemService.addAll(note.id(), aliceId, "szczotka").orElseThrow())
                .id();
        // A rule category the rule would no longer assign, as after a dictionary change: an unchanged edit keeps it.
        jdbcTemplate.update("UPDATE items SET category = 'GEAR' WHERE id = ?", itemId);

        NoteItemsResponse response = itemService
                .edit(note.id(), itemId, aliceId, "szczotka", Category.GEAR)
                .orElseThrow();

        assertThat(contentsByGroup(response)).containsExactly(Map.entry(Category.GEAR, List.of("szczotka")));
        assertThat(row(itemId))
                .containsEntry("content", "szczotka")
                .containsEntry("category", "GEAR")
                .containsEntry("category_set_by_user", false);
    }

    @Test
    void shouldChangeNothingWhenEditedContentDiffersOnlyByPadding() {
        NoteResponse note = noteService.create(aliceId, NoteType.PACKING, "Góry");
        long itemId = onlyItem(
                        itemService.addAll(note.id(), aliceId, "szczotka").orElseThrow())
                .id();
        jdbcTemplate.update("UPDATE items SET category = 'GEAR' WHERE id = ?", itemId);

        itemService.edit(note.id(), itemId, aliceId, "  szczotka \t", Category.GEAR);

        assertThat(row(itemId))
                .containsEntry("content", "szczotka")
                .containsEntry("category", "GEAR")
                .containsEntry("category_set_by_user", false);
    }

    @Test
    void shouldStoreTrimmedContentWhenEdited() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long itemId = onlyItem(itemService.addAll(note.id(), aliceId, "mleko").orElseThrow())
                .id();

        itemService.edit(note.id(), itemId, aliceId, "  mleko 2l\t ", Category.DAIRY);

        assertThat(row(itemId))
                .containsEntry("content", "mleko 2l")
                .containsEntry("category", "DAIRY")
                .containsEntry("category_set_by_user", false);
    }

    @Test
    void shouldRecomputeCategoryWhenStoredCategoryIsOutsideNoteTypeAndContentEdited() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long itemId = onlyItem(itemService.addAll(note.id(), aliceId, "mleko").orElseThrow())
                .id();
        jdbcTemplate.update("UPDATE items SET category = 'ELECTRONICS' WHERE id = ?", itemId);

        // The item is shown as other, so choosing other keeps the shown category.
        NoteItemsResponse response = itemService
                .edit(note.id(), itemId, aliceId, "ser", Category.OTHER)
                .orElseThrow();

        assertThat(contentsByGroup(response)).containsExactly(Map.entry(Category.DAIRY, List.of("ser")));
        assertThat(row(itemId))
                .containsEntry("content", "ser")
                .containsEntry("category", "DAIRY")
                .containsEntry("category_set_by_user", false);
    }

    @Test
    void shouldNotCheckRepeatsWhenContentEditedToExistingItem() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        itemService.addAll(note.id(), aliceId, "mleko\nmleko 2l");
        long itemId = itemIdOf("mleko 2l");

        NoteItemsResponse response = itemService
                .edit(note.id(), itemId, aliceId, "mleko", Category.DAIRY)
                .orElseThrow();

        assertThat(contentsByGroup(response)).containsExactly(Map.entry(Category.DAIRY, List.of("mleko", "mleko")));
        assertThat(row(itemId)).containsEntry("content", "mleko");
        assertThat(itemCount()).isEqualTo(2);
    }

    @Test
    void shouldReturnEmptyWhenEditingItemOfNoteOfOtherUser() {
        NoteResponse bobs = noteService.create(bobId, NoteType.SHOPPING, "Bob's");
        long itemId = onlyItem(itemService.addAll(bobs.id(), bobId, "ładowarka").orElseThrow())
                .id();

        assertThat(itemService.edit(bobs.id(), itemId, aliceId, "mleko", Category.FROZEN))
                .isEmpty();

        assertThat(row(itemId))
                .containsEntry("content", "ładowarka")
                .containsEntry("category", "OTHER")
                .containsEntry("category_set_by_user", false);
    }

    @Test
    void shouldReturnEmptyWhenEditingItemOfOtherNote() {
        NoteResponse first = noteService.create(aliceId, NoteType.SHOPPING, "Pierwsza");
        NoteResponse second = noteService.create(aliceId, NoteType.SHOPPING, "Druga");
        long itemId = onlyItem(
                        itemService.addAll(first.id(), aliceId, "ładowarka").orElseThrow())
                .id();

        assertThat(itemService.edit(second.id(), itemId, aliceId, "mleko", Category.FROZEN))
                .isEmpty();

        assertThat(row(itemId))
                .containsEntry("content", "ładowarka")
                .containsEntry("category", "OTHER")
                .containsEntry("category_set_by_user", false);
    }

    @Test
    void shouldRejectEditWhenContentBlankTooLongOrHasControlCharacter() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long itemId = onlyItem(itemService.addAll(note.id(), aliceId, "mleko").orElseThrow())
                .id();
        String tooLong = "x".repeat(ItemService.MAX_CONTENT_LENGTH + 1);

        for (String rawContent : new String[] {"   ", tooLong, "se\nr", "se\u0000r"}) {
            assertThatThrownBy(() -> itemService.edit(note.id(), itemId, aliceId, rawContent, Category.DAIRY))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        assertThat(row(itemId)).containsEntry("content", "mleko").containsEntry("category", "DAIRY");
    }

    @Test
    void shouldReportProblemWithLineNumberZeroWhenSingleContentInvalid() {
        String longest = "  " + "x".repeat(ItemService.MAX_CONTENT_LENGTH) + "  ";
        String tooLong = "x".repeat(ItemService.MAX_CONTENT_LENGTH + 1);

        assertThat(ItemService.contentProblem(longest)).isEmpty();
        assertThat(ItemService.contentProblem(null)).contains(new BatchProblem(ItemBatchProblem.EMPTY, 0));
        assertThat(ItemService.contentProblem(" \t ")).contains(new BatchProblem(ItemBatchProblem.EMPTY, 0));
        assertThat(ItemService.contentProblem(tooLong)).contains(new BatchProblem(ItemBatchProblem.TOO_LONG, 0));
        assertThat(ItemService.contentProblem("mleko\nser"))
                .contains(new BatchProblem(ItemBatchProblem.CONTROL_CHARACTER, 0));
        assertThat(ItemService.contentProblem("mle​ko"))
                .contains(new BatchProblem(ItemBatchProblem.CONTROL_CHARACTER, 0));
    }

    @Test
    void shouldRejectEditWhenCategoryBelongsToOtherNoteType() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long itemId = onlyItem(
                        itemService.addAll(note.id(), aliceId, "ładowarka").orElseThrow())
                .id();

        assertThatThrownBy(() -> itemService.edit(note.id(), itemId, aliceId, "kabel", Category.ELECTRONICS))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(row(itemId))
                .containsEntry("content", "ładowarka")
                .containsEntry("category", "OTHER")
                .containsEntry("category_set_by_user", false);
    }

    @Test
    void shouldRemoveItemWhenDeleted() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        itemService.addAll(note.id(), aliceId, "mleko\nser");

        NoteItemsResponse response =
                itemService.delete(note.id(), itemIdOf("ser"), aliceId).orElseThrow();

        assertThat(contentsByGroup(response)).containsExactly(Map.entry(Category.DAIRY, List.of("mleko")));
        assertThat(jdbcTemplate.queryForList("SELECT content FROM items", String.class))
                .containsExactly("mleko");
        assertThat(itemService.listFor(note.id(), aliceId).orElseThrow()).isEqualTo(response);
    }

    @Test
    void shouldReturnEmptyWithoutDeletingWhenItemOfNoteOfOtherUser() {
        NoteResponse bobs = noteService.create(bobId, NoteType.SHOPPING, "Bob's");
        long itemId = onlyItem(itemService.addAll(bobs.id(), bobId, "mleko").orElseThrow())
                .id();

        assertThat(itemService.delete(bobs.id(), itemId, aliceId)).isEmpty();

        assertThat(itemCount()).isEqualTo(1);
    }

    @Test
    void shouldReturnEmptyWithoutDeletingWhenItemOfOtherNote() {
        NoteResponse first = noteService.create(aliceId, NoteType.SHOPPING, "Pierwsza");
        NoteResponse second = noteService.create(aliceId, NoteType.SHOPPING, "Druga");
        long itemId = onlyItem(itemService.addAll(first.id(), aliceId, "mleko").orElseThrow())
                .id();

        assertThat(itemService.delete(second.id(), itemId, aliceId)).isEmpty();

        assertThat(itemCount()).isEqualTo(1);
    }

    /** The stored content, category and category flag of the item. */
    @Test
    void shouldRemoveEveryItemAndKeepNoteWhenCleared() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        NoteResponse other = noteService.create(aliceId, NoteType.SHOPPING, "Inne zakupy");
        itemService.addAll(note.id(), aliceId, "mleko\nchleb");
        itemService.addAll(other.id(), aliceId, "ser");
        String before = itemService.versionFor(note.id(), aliceId).orElseThrow();

        NoteItemsResponse cleared = itemService.clear(note.id(), aliceId).orElseThrow();

        assertThat(cleared.groups()).isEmpty();
        assertThat(cleared.version()).isNotEqualTo(before);
        assertThat(noteService.findFor(note.id(), aliceId)).isPresent();
        assertThat(contentsByGroup(itemService.listFor(other.id(), aliceId).orElseThrow()))
                .containsExactly(Map.entry(Category.DAIRY, List.of("ser")));
    }

    @Test
    void shouldLetPartnerClearAndReportChangeWhenNoteIsShared() {
        long carolId = userService
                .recordLogin("sub-carol", "carol@example.com", "Carol")
                .getId();
        accountService.link(aliceId, "carol@example.com");
        NoteResponse note = noteService.create(aliceId, NoteType.OTHER, "Wspólna");
        noteService.changeSharing(note.id(), aliceId, true);
        itemService.addAll(note.id(), aliceId, "zadzwonić");

        assertThat(itemService.clear(note.id(), carolId).orElseThrow().groups()).isEmpty();

        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).containsExactly(note.id());
    }

    @Test
    void shouldChangeNothingWhenClearingEmptyNote() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        String before = itemService.versionFor(note.id(), aliceId).orElseThrow();

        assertThat(itemService.clear(note.id(), aliceId).orElseThrow().version())
                .isEqualTo(before);
    }

    @Test
    void shouldReturnEmptyWithoutDeletingWhenClearingNoteOfOtherUser() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        itemService.addAll(note.id(), aliceId, "mleko");

        assertThat(itemService.clear(note.id(), bobId)).isEmpty();
        assertThat(itemCount()).isEqualTo(1);
    }

    @Test
    void shouldMergeOnlySameTextWhenItemsOfListDoNotNameThings() {
        NoteResponse note = noteService.create(aliceId, NoteType.ENTERTAINMENT, "Filmy");
        itemService.addAll(note.id(), aliceId, "Matrix");

        ItemAddResult result = itemService
                .add(note.id(), aliceId, "Matrix 2\nMATRIX", true, true)
                .orElseThrow();

        assertThat(contentsByGroup(result.items()))
                .containsExactly(Map.entry(Category.OTHER, List.of("Matrix", "Matrix 2")));
        assertThat(result.merged()).extracting(ItemMergeResponse::content).containsExactly("Matrix");
    }

    @Test
    void shouldStoreEveryLineInPickedCategoryAndMergeOnlyWithinIt() {
        NoteResponse note = noteService.create(aliceId, NoteType.ENTERTAINMENT, "Rozrywka");
        itemService.add(note.id(), aliceId, "Diuna", true, true, Category.MOVIES);

        ItemAddResult books = itemService
                .add(note.id(), aliceId, "Diuna\nSolaris", true, true, Category.BOOKS)
                .orElseThrow();
        ItemAddResult again = itemService
                .add(note.id(), aliceId, "diuna", true, true, Category.BOOKS)
                .orElseThrow();

        assertThat(books.merged()).isEmpty();
        assertThat(again.added()).isEmpty();
        assertThat(contentsByGroup(again.items()))
                .containsExactly(
                        Map.entry(Category.MOVIES, List.of("Diuna")),
                        Map.entry(Category.BOOKS, List.of("Diuna", "Solaris")));
        ItemPreviewResponse preview =
                itemService.preview(note.id(), aliceId, "diuna", Category.GAMES).orElseThrow();
        assertThat(preview).isEqualTo(new ItemPreviewResponse(Category.GAMES, null));
    }

    @Test
    void shouldKeepPickedCategoryWhenContentEdited() {
        NoteResponse note = noteService.create(aliceId, NoteType.ENTERTAINMENT, "Rozrywka");
        long itemId = itemService
                .add(note.id(), aliceId, "Diun", true, true, Category.MOVIES)
                .orElseThrow()
                .added()
                .getFirst();

        NoteItemsResponse edited = itemService
                .edit(note.id(), itemId, aliceId, "Diuna", Category.MOVIES)
                .orElseThrow();

        assertThat(contentsByGroup(edited)).containsExactly(Map.entry(Category.MOVIES, List.of("Diuna")));
    }

    @Test
    void shouldRejectAddWhenPickedCategoryBelongsToOtherNoteType() {
        NoteResponse note = noteService.create(aliceId, NoteType.TRAVEL, "Podróże");

        assertThatThrownBy(() -> itemService.add(note.id(), aliceId, "Lizbona", true, true, Category.MOVIES))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(itemCount()).isZero();
    }

    @Test
    void shouldTickItemOffAndBackWhenPersonReachesNote() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        itemService.addAll(note.id(), aliceId, "mleko");
        long itemId = itemIdOf("mleko");

        NoteItemsResponse ticked =
                itemService.setDone(note.id(), itemId, aliceId, true).orElseThrow();

        assertThat(onlyItem(ticked).done()).isTrue();
        assertThat(row(itemId)).containsEntry("done", true);
        assertThat(onlyItem(itemService
                                .setDone(note.id(), itemId, aliceId, false)
                                .orElseThrow())
                        .done())
                .isFalse();
    }

    @Test
    void shouldChangeNothingWhenTickingItemOfNoteOutOfReach() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        itemService.addAll(note.id(), aliceId, "mleko");
        long itemId = itemIdOf("mleko");

        assertThat(itemService.setDone(note.id(), itemId, bobId, true)).isEmpty();
        assertThat(row(itemId)).containsEntry("done", false);
    }

    @Test
    void shouldMoveVersionWhenItemsChangeButNotWhenTickRepeats() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        String empty = itemService.versionFor(note.id(), aliceId).orElseThrow();
        NoteItemsResponse added =
                itemService.addAll(note.id(), aliceId, "mleko").orElseThrow();
        long itemId = itemIdOf("mleko");
        String ticked = itemService
                .setDone(note.id(), itemId, aliceId, true)
                .orElseThrow()
                .version();
        String again = itemService
                .setDone(note.id(), itemId, aliceId, true)
                .orElseThrow()
                .version();

        assertThat(added.version()).isNotEqualTo(empty);
        assertThat(ticked).isNotEqualTo(added.version());
        assertThat(again).isEqualTo(ticked);
        assertThat(itemService.versionFor(note.id(), aliceId)).contains(ticked);
        assertThat(itemService.versionFor(note.id(), bobId)).isEmpty();
    }

    @Test
    void shouldMoveVersionWhenPairReordersCategories() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        String before = itemService.versionFor(note.id(), aliceId).orElseThrow();
        List<Category> reversed = new ArrayList<>(Category.forType(NoteType.SHOPPING));
        Collections.reverse(reversed);

        categoryOrderService.change(aliceId, NoteType.SHOPPING, reversed);

        assertThat(itemService.versionFor(note.id(), aliceId)).isPresent().get().isNotEqualTo(before);
    }

    @Test
    void shouldMoveVersionWhenPairIsLinkedOrSplit() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long carolId = userService
                .recordLogin("sub-carol", "carol@example.com", "Carol")
                .getId();
        String alone = shownVersion(note, aliceId);

        accountService.link(aliceId, "carol@example.com");
        String linked = shownVersion(note, aliceId);
        accountService.unlink(carolId);
        String split = shownVersion(note, aliceId);

        assertThat(linked).isNotEqualTo(alone);
        assertThat(split).isNotEqualTo(linked);
    }

    @Test
    void shouldMoveVersionForBothWhenEitherChangesAvatarOrName() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long carolId = addCarol(note);
        List<String> forAlice = new ArrayList<>(List.of(shownVersion(note, aliceId)));
        List<String> forCarol = new ArrayList<>(List.of(shownVersion(note, carolId)));

        List<Runnable> changes = List.of(
                () -> accountService.changeAvatar(aliceId, Avatar.FOX),
                () -> accountService.changeAvatar(carolId, Avatar.FOX),
                () -> userService.recordLogin("sub-carol", "carol@example.com", "Karolina"));
        for (Runnable change : changes) {
            change.run();
            forAlice.add(shownVersion(note, aliceId));
            forCarol.add(shownVersion(note, carolId));
        }

        assertThat(forAlice).doesNotHaveDuplicates();
        assertThat(forCarol).doesNotHaveDuplicates();
    }

    /** The version of the full answer, after checking that the cheap one for a poll agrees with it. */
    private String shownVersion(NoteResponse note, long userId) {
        String version = itemService.listFor(note.id(), userId).orElseThrow().version();
        assertThat(itemService.versionFor(note.id(), userId)).contains(version);
        return version;
    }

    @Test
    void shouldListPeopleOwnerFirstWhenNoteIsShared() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long carolId = addCarol(note);

        NoteItemsResponse response = itemService.listFor(note.id(), carolId).orElseThrow();

        assertThat(response.people())
                .extracting(PersonResponse::name, PersonResponse::owner, PersonResponse::viewer)
                .containsExactly(tuple("Alice", true, false), tuple("Carol", false, true));
    }

    @Test
    void shouldRememberCorrectionForNewItemsWhenOtherCategoryChosen() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        itemService.addAll(note.id(), aliceId, "mleko");

        itemService.edit(note.id(), itemIdOf("mleko"), aliceId, "Mleko", Category.DRINKS);
        NoteResponse other = noteService.create(aliceId, NoteType.SHOPPING, "Weekend");
        NoteItemsResponse response = itemService
                .add(other.id(), aliceId, "MLEKO", true, true)
                .orElseThrow()
                .items();

        assertThat(contentsByGroup(response)).containsExactly(Map.entry(Category.DRINKS, List.of("MLEKO")));
        assertThat(itemService
                        .preview(other.id(), aliceId, "mleko")
                        .orElseThrow()
                        .category())
                .isEqualTo(Category.DRINKS);
    }

    @Test
    void shouldPutItemInOtherWhenCorrectedButAutoCategoriesOff() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        itemService.addAll(note.id(), aliceId, "mleko");
        itemService.edit(note.id(), itemIdOf("mleko"), aliceId, "mleko", Category.DRINKS);
        jdbcTemplate.update("DELETE FROM items");

        NoteItemsResponse response = itemService
                .add(note.id(), aliceId, "mleko", true, false)
                .orElseThrow()
                .items();

        assertThat(contentsByGroup(response)).containsExactly(Map.entry(Category.OTHER, List.of("mleko")));
    }

    @Test
    void shouldNotRememberCorrectionWhenOnlyContentEdited() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        itemService.addAll(note.id(), aliceId, "mleko");

        itemService.edit(note.id(), itemIdOf("mleko"), aliceId, "mleko 2%", Category.DAIRY);

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM category_corrections", Integer.class))
                .isZero();
    }

    @Test
    void shouldUseCorrectionWhenEditedContentGetsRuleCategoryAgain() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        itemService.addAll(note.id(), aliceId, "mleko\nser");
        itemService.edit(note.id(), itemIdOf("mleko"), aliceId, "mleko", Category.DRINKS);

        itemService.edit(note.id(), itemIdOf("ser"), aliceId, "Mleko", Category.DAIRY);

        assertThat(row(itemIdOf("Mleko")))
                .containsEntry("category", "DRINKS")
                .containsEntry("category_set_by_user", false);
    }

    @Test
    void shouldUsePairCorrectionWhenPartnerAddsToSharedList() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long carolId = addCarol(note);
        itemService.addAll(note.id(), aliceId, "mleko");
        itemService.edit(note.id(), itemIdOf("mleko"), aliceId, "mleko", Category.DRINKS);

        NoteItemsResponse response = itemService
                .add(note.id(), carolId, "mleko", false, true)
                .orElseThrow()
                .items();

        assertThat(contentsByGroup(response)).containsExactly(Map.entry(Category.DRINKS, List.of("mleko", "mleko")));
    }

    @Test
    void shouldNotRevealCorrectionToPartnerWhenMadeOnPrivateNote() {
        NoteResponse shared = noteService.create(aliceId, NoteType.SHOPPING, "Wspólna");
        long carolId = addCarol(shared);
        NoteResponse secret = noteService.create(aliceId, NoteType.SHOPPING, "Prywatna");
        itemService.addAll(secret.id(), aliceId, "mleko");
        itemService.edit(secret.id(), itemIdOf("mleko"), aliceId, "mleko", Category.DRINKS);

        assertThat(itemService
                        .preview(shared.id(), carolId, "mleko")
                        .orElseThrow()
                        .category())
                .isEqualTo(Category.DAIRY);
        assertThat(itemService
                        .preview(shared.id(), aliceId, "mleko")
                        .orElseThrow()
                        .category())
                .isEqualTo(Category.DRINKS);
    }

    private Map<String, Object> row(long itemId) {
        return jdbcTemplate.queryForMap(
                "SELECT content, category, category_set_by_user, done FROM items WHERE id = ?", itemId);
    }

    @Test
    void shouldShowAuthorOfEachItemFromViewpointOfEachPersonWhenNoteIsShared() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long carolId = addCarol(note);
        itemService.addAll(note.id(), aliceId, "mleko");
        itemService.addAll(note.id(), carolId, "ser");

        // Who added each item stays the same; only the viewer flag follows who is looking.
        assertThat(authors(itemService.listFor(note.id(), aliceId).orElseThrow()))
                .containsExactly(tuple("mleko", "Alice", true), tuple("ser", "Carol", false));
        assertThat(authors(itemService.listFor(note.id(), carolId).orElseThrow()))
                .containsExactly(tuple("mleko", "Alice", false), tuple("ser", "Carol", true));
    }

    @Test
    void shouldMoveAuthorToEditorWhenPartnerChangesContent() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long carolId = addCarol(note);
        itemService.addAll(note.id(), aliceId, "mleko");

        NoteItemsResponse edited = itemService
                .edit(note.id(), itemIdOf("mleko"), carolId, "mleko 2l", Category.DAIRY)
                .orElseThrow();

        assertThat(authors(edited)).containsExactly(tuple("mleko 2l", "Carol", true));
        assertThat(onlyItem(edited).edited()).isTrue();
        // Alice sees the same: Carol's icon, not her own.
        assertThat(authors(itemService.listFor(note.id(), aliceId).orElseThrow()))
                .containsExactly(tuple("mleko 2l", "Carol", false));
        // Who added the item stays recorded; only the icon follows the text.
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT created_by FROM items WHERE id = ?", Long.class, itemIdOf("mleko 2l")))
                .isEqualTo(aliceId);
    }

    @Test
    void shouldKeepAuthorWhenPartnerChangesOnlyCategory() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long carolId = addCarol(note);
        itemService.addAll(note.id(), aliceId, "mleko");

        // The same content with surrounding spaces counts as unchanged, like in the category rule of edit.
        NoteItemsResponse edited = itemService
                .edit(note.id(), itemIdOf("mleko"), carolId, "  mleko ", Category.OTHER)
                .orElseThrow();

        assertThat(onlyItem(edited).category()).isEqualTo(Category.OTHER);
        assertThat(authors(edited)).containsExactly(tuple("mleko", "Alice", false));
        assertThat(onlyItem(edited).edited()).isFalse();
    }

    @Test
    void shouldMoveAuthorBackWhenFirstAuthorChangesContentAgain() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long carolId = addCarol(note);
        itemService.addAll(note.id(), aliceId, "mleko");
        itemService.edit(note.id(), itemIdOf("mleko"), carolId, "mleko 2l", Category.DAIRY);

        NoteItemsResponse edited = itemService
                .edit(note.id(), itemIdOf("mleko 2l"), aliceId, "mleko 3,2%", Category.DAIRY)
                .orElseThrow();

        assertThat(authors(edited)).containsExactly(tuple("mleko 3,2%", "Alice", true));
        // Alice changed her own item's text, so it says changed rather than added.
        assertThat(onlyItem(edited).edited()).isTrue();
    }

    @Test
    void shouldReportNoteAsChangedWhenPartnerEditsContent() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long carolId = addCarol(note);
        itemService.addAll(note.id(), aliceId, "mleko");

        itemService.edit(note.id(), itemIdOf("mleko"), carolId, "mleko 2l", Category.DAIRY);

        // An edit by the partner is a change, like a new item.
        assertThat(changeNotificationService.changedNoteIdsFor(aliceId)).containsExactly(note.id());
    }

    @Test
    void shouldShowNoAuthorWhenItemWasAddedByFormerPartner() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long carolId = addCarol(note);
        itemService.addAll(note.id(), carolId, "ser");
        // The pair splits, so the note is back with Alice alone and Carol is no longer anyone to it.
        accountService.unlink(aliceId);

        ItemResponse item = onlyItem(itemService.listFor(note.id(), aliceId).orElseThrow());

        assertThat(item.content()).isEqualTo("ser");
        assertThat(item.author()).isNull();
    }

    /** The id of the only item with the content. */
    private long itemIdOf(String content) {
        return jdbcTemplate.queryForObject("SELECT id FROM items WHERE content = ?", Long.class, content);
    }

    /** Links Alice with Carol, whose address is on the test profile's allow-list, and shares the note; returns her id. */
    private long addCarol(NoteResponse note) {
        long carolId = userService
                .recordLogin("sub-carol", "carol@example.com", "Carol")
                .getId();
        accountService.link(aliceId, "carol@example.com");
        noteService.changeSharing(note.id(), aliceId, true);
        return carolId;
    }

    private int itemCount() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM items", Integer.class);
    }

    private static ItemResponse onlyItem(NoteItemsResponse response) {
        assertThat(response.groups()).hasSize(1);
        assertThat(response.groups().getFirst().items()).hasSize(1);
        return response.groups().getFirst().items().getFirst();
    }

    /** The groups as category to item contents, in group order. */
    /** Content, author name and viewer flag of every item, in page order. */
    private static List<Tuple> authors(NoteItemsResponse response) {
        return response.groups().stream()
                .flatMap(group -> group.items().stream())
                .map(item -> tuple(
                        item.content(), item.author().name(), item.author().viewer()))
                .toList();
    }

    private static List<Category> categoryIds(NoteItemsResponse response) {
        return response.categories().stream()
                .map(category -> Category.valueOf(category.id()))
                .toList();
    }

    private static List<Map.Entry<Category, List<String>>> contentsByGroup(NoteItemsResponse response) {
        return response.groups().stream()
                .map(group -> Map.entry(
                        group.category(),
                        group.items().stream().map(ItemResponse::content).toList()))
                .toList();
    }
}
