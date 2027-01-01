package kniet.capypad.item;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.UserService;
import kniet.capypad.category.Category;
import kniet.capypad.category.CategoryClassifier;
import kniet.capypad.category.CategoryCorrectionService;
import kniet.capypad.config.LimitProperties;
import kniet.capypad.note.NoteResponse;
import kniet.capypad.note.NoteService;
import kniet.capypad.note.NoteType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.PlatformTransactionManager;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@RecordApplicationEvents
class ItemAutoCategorizerTests {

    /** Stands in for the AI model: answers from a map and records what it was asked. */
    static final class FakeClassifier implements CategoryClassifier {

        volatile boolean enabled = true;
        final Map<String, Category> answers = new ConcurrentHashMap<>();
        final List<String> asked = new CopyOnWriteArrayList<>();
        /** Holds every answer back until it opens. */
        volatile CountDownLatch gate = new CountDownLatch(0);

        @Override
        public boolean enabled() {
            return enabled;
        }

        @Override
        public Optional<Category> classify(NoteType type, String content) {
            asked.add(content);
            try {
                gate.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            }
            return Optional.ofNullable(answers.get(content));
        }
    }

    private static final FakeClassifier FAKE = new FakeClassifier();

    @TestBean
    private CategoryClassifier categoryClassifier;

    static CategoryClassifier categoryClassifier() {
        return FAKE;
    }

    @Autowired
    private ItemAutoCategorizer itemAutoCategorizer;

    @Autowired
    private ItemService itemService;

    @Autowired
    private NoteService noteService;

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ApplicationEvents events;

    @Autowired
    private CategoryCorrectionService categoryCorrectionService;

    @Autowired
    private ItemRepository itemRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private LimitProperties limits;

    @Autowired
    private Clock clock;

    private long aliceId;
    private NoteResponse note;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        FAKE.enabled = true;
        FAKE.answers.clear();
        FAKE.asked.clear();
        aliceId = userService
                .recordLogin("sub-alice", "alice@example.com", "Alice")
                .getId();
        note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
    }

    @AfterEach
    void openGate() {
        FAKE.gate.countDown();
    }

    @Test
    void shouldMoveItemAfterAddWhenModelPicksCategory() {
        FAKE.answers.put("Ptasie mleczko", Category.SWEETS_SNACKS);
        long versionBefore = version();

        ItemAddResult result = itemService
                .add(note.id(), aliceId, "Ptasie mleczko", true, true)
                .orElseThrow();
        long itemId = result.added().getFirst();

        awaitCategory(itemId, Category.SWEETS_SNACKS);
        // One step for the add, one for the move.
        assertThat(version()).isEqualTo(versionBefore + 2);
    }

    @Test
    void shouldAskModelOnlyAboutItemsLeftInOtherWhenAdding() {
        itemService.add(note.id(), aliceId, "mleko\nPtasie mleczko", true, true);

        ItemsLeftInOther event =
                events.stream(ItemsLeftInOther.class).findFirst().orElseThrow();
        assertThat(event.items()).extracting(ItemsLeftInOther.Entry::content).containsExactly("Ptasie mleczko");
        assertThat(event.type()).isEqualTo(NoteType.SHOPPING);
        assertThat(event.people()).containsExactly(aliceId);
        // Not left running into the next test.
        await(() -> FAKE.asked.contains("Ptasie mleczko"));
    }

    @Test
    void shouldNotAskModelWhenAutomaticCategoriesAreOff() {
        itemService.add(note.id(), aliceId, "Ptasie mleczko", true, false);

        assertThat(events.stream(ItemsLeftInOther.class)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(
            value = NoteType.class,
            names = {"ENTERTAINMENT", "TRAVEL", "OTHER"})
    void shouldNotAskModelWhenItemsOfListDoNotNameThings(NoteType type) {
        long other = noteService.create(aliceId, type, "Bez AI").id();

        itemService.add(other, aliceId, "Ptasie mleczko", true, true);

        assertThat(events.stream(ItemsLeftInOther.class)).isEmpty();
    }

    @Test
    void shouldNotAskModelWhenPairCorrectedContentToOther() {
        categoryCorrectionService.remember(aliceId, NoteType.SHOPPING, "Ptasie mleczko", Category.OTHER, false);

        itemService.add(note.id(), aliceId, "Ptasie mleczko", true, true);

        assertThat(events.stream(ItemsLeftInOther.class)).isEmpty();
    }

    @Test
    void shouldNotAskModelWhenRuleRecognisesEveryItem() {
        itemService.add(note.id(), aliceId, "mleko\nchleb", true, true);

        assertThat(events.stream(ItemsLeftInOther.class)).isEmpty();
    }

    @Test
    void shouldKeepPickedCategoryWhenPersonChangedItBeforeModelAnswered() {
        long itemId = addWithoutLayers("Ptasie mleczko");
        itemService.edit(note.id(), itemId, aliceId, "Ptasie mleczko", Category.FROZEN);
        long version = version();
        FAKE.answers.put("Ptasie mleczko", Category.SWEETS_SNACKS);

        categorize(itemId, "Ptasie mleczko");

        assertThat(categoryOf(itemId)).isEqualTo(Category.FROZEN);
        assertThat(version()).isEqualTo(version);
    }

    @Test
    void shouldKeepItemInOtherWhenContentChangedBeforeModelAnswered() {
        long itemId = addWithoutLayers("Ptasie mleczko");
        itemService.edit(note.id(), itemId, aliceId, "Coś innego", Category.OTHER);
        FAKE.answers.put("Ptasie mleczko", Category.SWEETS_SNACKS);

        categorize(itemId, "Ptasie mleczko");

        assertThat(categoryOf(itemId)).isEqualTo(Category.OTHER);
    }

    @Test
    void shouldDoNothingWhenItemWasDeletedBeforeModelAnswered() {
        long itemId = addWithoutLayers("Ptasie mleczko");
        itemService.delete(note.id(), itemId, aliceId);
        long version = version();
        FAKE.answers.put("Ptasie mleczko", Category.SWEETS_SNACKS);

        categorize(itemId, "Ptasie mleczko");

        assertThat(itemCount()).isZero();
        assertThat(version()).isEqualTo(version);
    }

    @Test
    void shouldKeepItemInOtherWhenModelFindsNothing() {
        long itemId = addWithoutLayers("xyzzy");
        long version = version();

        categorize(itemId, "xyzzy");

        assertThat(FAKE.asked).containsExactly("xyzzy");
        assertThat(categoryOf(itemId)).isEqualTo(Category.OTHER);
        assertThat(version()).isEqualTo(version);
    }

    @Test
    void shouldNotAskModelWhenLayerIsOff() {
        long itemId = addWithoutLayers("Ptasie mleczko");
        FAKE.enabled = false;
        FAKE.answers.put("Ptasie mleczko", Category.SWEETS_SNACKS);

        itemAutoCategorizer.onItemsLeftInOther(event(new ItemsLeftInOther.Entry(itemId, "Ptasie mleczko")));

        assertThat(FAKE.asked).isEmpty();
        assertThat(categoryOf(itemId)).isEqualTo(Category.OTHER);
    }

    @Test
    void shouldMoveItemAndBumpVersionWhenModelPicksCategory() {
        long itemId = addWithoutLayers("Ptasie mleczko");
        long version = version();
        FAKE.answers.put("Ptasie mleczko", Category.SWEETS_SNACKS);

        categorize(itemId, "Ptasie mleczko");

        assertThat(categoryOf(itemId)).isEqualTo(Category.SWEETS_SNACKS);
        assertThat(isSetByUser(itemId)).isFalse();
        assertThat(version()).isEqualTo(version + 1);
    }

    @Test
    void shouldAskAboutFourItemsAtOnceWithoutHoldingUpAddWhenModelIsSlow() {
        FAKE.gate = new CountDownLatch(1);
        List<String> contents =
                IntStream.rangeClosed(1, 10).mapToObj(i -> "Xyzzy" + i).toList();
        contents.forEach(content -> FAKE.answers.put(content, Category.SWEETS_SNACKS));
        long versionBefore = version();

        List<Long> itemIds = itemService
                .add(note.id(), aliceId, String.join("\n", contents), false, true)
                .orElseThrow()
                .added();

        // The add is back although no answer is; the fifth item waits for a free thread.
        await(() -> FAKE.asked.size() == ItemAutoCategorizer.PARALLEL_REQUESTS);
        pause(200);
        assertThat(FAKE.asked).hasSize(ItemAutoCategorizer.PARALLEL_REQUESTS);
        assertThat(version()).isEqualTo(versionBefore + 1);

        FAKE.gate.countDown();
        itemIds.forEach(itemId -> awaitCategory(itemId, Category.SWEETS_SNACKS));
        // One step for the add and one for each move: none is lost when moves run at the same time.
        await(() -> version() == versionBefore + 11);
        assertThat(FAKE.asked).containsExactlyInAnyOrderElementsOf(contents);
    }

    @Test
    void shouldLeaveItemsInOtherInsteadOfBlockingWhenQueueIsFull() {
        FAKE.gate = new CountDownLatch(1);
        int accepted = ItemAutoCategorizer.PARALLEL_REQUESTS + ItemAutoCategorizer.QUEUE_CAPACITY;
        // Every thread is busy first, so the queue has exactly its capacity left however fast the threads start.
        itemAutoCategorizer.onItemsLeftInOther(unknownItems(1, ItemAutoCategorizer.PARALLEL_REQUESTS));
        await(() -> FAKE.asked.size() == ItemAutoCategorizer.PARALLEL_REQUESTS);

        int next = ItemAutoCategorizer.PARALLEL_REQUESTS + 1;
        for (long person = 1; next <= accepted; person++) {
            int last = next + AiCallBudget.MAX_PENDING_PER_PAIR - 1;
            itemAutoCategorizer.onItemsLeftInOther(unknownItems(next, last, aliceId + person));
            next = last + 1;
        }
        itemAutoCategorizer.onItemsLeftInOther(unknownItems(next, next + 4, aliceId + 1000));

        FAKE.gate.countDown();
        await(() -> FAKE.asked.size() == accepted);
        pause(100);
        assertThat(FAKE.asked).hasSize(accepted);
    }

    @Test
    void shouldLeaveRoomInQueueForOthersWhenOnePairSendsTooMany() {
        FAKE.gate = new CountDownLatch(1);
        int accepted = AiCallBudget.MAX_PENDING_PER_PAIR;
        itemAutoCategorizer.onItemsLeftInOther(
                unknownItems(1, ItemAutoCategorizer.PARALLEL_REQUESTS + ItemAutoCategorizer.QUEUE_CAPACITY));

        itemAutoCategorizer.onItemsLeftInOther(unknownItems(1001, 1001, aliceId + 1));

        FAKE.gate.countDown();
        await(() -> FAKE.asked.size() == accepted + 1);
        pause(100);
        assertThat(FAKE.asked).hasSize(accepted + 1).contains("Xyzzy1001");
    }

    @Test
    void shouldStopWithoutAskingAboutQueuedItemsWhenShutDown() {
        FAKE.gate = new CountDownLatch(1);
        ItemAutoCategorizer stopped = new ItemAutoCategorizer(
                FAKE, itemRepository, noteService, new AiCallBudget(limits, clock), transactionManager);
        stopped.onItemsLeftInOther(unknownItems(1, 10));
        await(() -> FAKE.asked.size() == ItemAutoCategorizer.PARALLEL_REQUESTS);

        Instant start = Instant.now();
        stopped.shutdown();

        assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(4));
        assertThat(FAKE.asked).hasSize(ItemAutoCategorizer.PARALLEL_REQUESTS);
    }

    /** Adds the item straight to Inne, without automatic categories, so no event reaches the model on its own. */
    private long addWithoutLayers(String content) {
        return itemService
                .add(note.id(), aliceId, content, false, false)
                .orElseThrow()
                .added()
                .getFirst();
    }

    private void categorize(long itemId, String content) {
        itemAutoCategorizer.categorize(note.id(), NoteType.SHOPPING, new ItemsLeftInOther.Entry(itemId, content));
    }

    private ItemsLeftInOther event(ItemsLeftInOther.Entry... entries) {
        return new ItemsLeftInOther(note.id(), NoteType.SHOPPING, Set.of(aliceId), List.of(entries));
    }

    private ItemsLeftInOther unknownItems(int first, int last) {
        return unknownItems(first, last, aliceId);
    }

    private ItemsLeftInOther unknownItems(int first, int last, long personId) {
        return new ItemsLeftInOther(
                note.id(),
                NoteType.SHOPPING,
                Set.of(personId),
                IntStream.rangeClosed(first, last)
                        .mapToObj(i -> new ItemsLeftInOther.Entry(-i, "Xyzzy" + i))
                        .toList());
    }

    private long version() {
        return noteService.versionOf(note.id(), aliceId).orElseThrow();
    }

    private Category categoryOf(long itemId) {
        return Category.valueOf(
                jdbcTemplate.queryForObject("SELECT category FROM items WHERE id = ?", String.class, itemId));
    }

    private boolean isSetByUser(long itemId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT category_set_by_user FROM items WHERE id = ?", Boolean.class, itemId));
    }

    private int itemCount() {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM items", Integer.class);
        return count == null ? 0 : count;
    }

    private void awaitCategory(long itemId, Category expected) {
        await(() -> categoryOf(itemId) == expected);
    }

    private static void await(BooleanSupplier condition) {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(10));
        while (!condition.getAsBoolean() && Instant.now().isBefore(deadline)) {
            pause(20);
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
