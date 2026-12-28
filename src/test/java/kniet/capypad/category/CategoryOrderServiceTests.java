package kniet.capypad.category;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.AccountService;
import kniet.capypad.access.UserService;
import kniet.capypad.item.ItemService;
import kniet.capypad.note.NoteService;
import kniet.capypad.note.NoteType;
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
class CategoryOrderServiceTests {

    @Autowired
    private CategoryOrderService categoryOrderService;

    @Autowired
    private UserService userService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private NoteService noteService;

    @Autowired
    private ItemService itemService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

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
    }

    @Test
    void shouldGiveDesignOrderWhenNobodyChangedIt() {
        assertThat(categoryOrderService.orderFor(aliceId, NoteType.SHOPPING))
                .isEqualTo(Category.forType(NoteType.SHOPPING));
    }

    @Test
    void shouldKeepChangedOrderPerTypeWhenPersonHasNoPartner() {
        List<Category> reversed = reversed(NoteType.PACKING);

        assertThat(categoryOrderService.change(aliceId, NoteType.PACKING, reversed))
                .isEqualTo(reversed);

        assertThat(categoryOrderService.orderFor(aliceId, NoteType.PACKING)).isEqualTo(reversed);
        assertThat(categoryOrderService.orderFor(aliceId, NoteType.SHOPPING))
                .isEqualTo(Category.forType(NoteType.SHOPPING));
        assertThat(categoryOrderService.orderFor(carolId, NoteType.PACKING))
                .isEqualTo(Category.forType(NoteType.PACKING));
    }

    @Test
    void shouldShareOrderWithPartnerWhenEitherChangesIt() {
        accountService.link(aliceId, "carol@example.com");
        List<Category> reversed = reversed(NoteType.SHOPPING);

        categoryOrderService.change(carolId, NoteType.SHOPPING, reversed);

        assertThat(categoryOrderService.orderFor(aliceId, NoteType.SHOPPING)).isEqualTo(reversed);
        assertThat(categoryOrderService.orderFor(carolId, NoteType.SHOPPING)).isEqualTo(reversed);
    }

    @Test
    void shouldReadOrderOfLowerIdWhenPairLinksWithDifferentOrders() {
        categoryOrderService.change(aliceId, NoteType.SHOPPING, reversed(NoteType.SHOPPING));

        accountService.link(carolId, "alice@example.com");

        List<Category> lower = categoryOrderService.orderFor(Math.min(aliceId, carolId), NoteType.SHOPPING);
        assertThat(categoryOrderService.orderFor(aliceId, NoteType.SHOPPING)).isEqualTo(lower);
        assertThat(categoryOrderService.orderFor(carolId, NoteType.SHOPPING)).isEqualTo(lower);
    }

    @Test
    void shouldKeepLastSharedOrderForBothWhenPairSplits() {
        accountService.link(aliceId, "carol@example.com");
        List<Category> reversed = reversed(NoteType.SHOPPING);
        categoryOrderService.change(aliceId, NoteType.SHOPPING, reversed);

        accountService.unlink(aliceId);

        assertThat(categoryOrderService.orderFor(aliceId, NoteType.SHOPPING)).isEqualTo(reversed);
        assertThat(categoryOrderService.orderFor(carolId, NoteType.SHOPPING)).isEqualTo(reversed);
    }

    @Test
    void shouldRefuseOrderWhenItIsNotPermutationOfTypeCategories() {
        List<Category> shopping = Category.forType(NoteType.SHOPPING);

        assertThatThrownBy(() -> categoryOrderService.change(aliceId, NoteType.PACKING, shopping))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(categoryOrderService.orderFor(aliceId, NoteType.PACKING))
                .isEqualTo(Category.forType(NoteType.PACKING));
    }

    @Test
    void shouldCountItemsOfEveryCategoryOnVisibleListsOfTypeWhenAsked() {
        accountService.link(aliceId, "carol@example.com");
        long mine = noteService.create(aliceId, NoteType.SHOPPING, "Moja").id();
        itemService.addAll(mine, aliceId, "mleko\nser\nchleb").orElseThrow();
        long carolsShared =
                noteService.create(carolId, NoteType.SHOPPING, "Wspólna").id();
        noteService.changeSharing(carolsShared, carolId, true);
        itemService.addAll(carolsShared, carolId, "jogurt").orElseThrow();
        long carolsOwn =
                noteService.create(carolId, NoteType.SHOPPING, "Tylko Carol").id();
        itemService.addAll(carolsOwn, carolId, "kefir").orElseThrow();
        long packing = noteService.create(aliceId, NoteType.PACKING, "Wyjazd").id();
        itemService.addAll(packing, aliceId, "ładowarka").orElseThrow();

        Map<Category, Integer> counts = categoryOrderService.countsFor(aliceId, NoteType.SHOPPING);

        assertThat(counts.keySet()).containsExactlyElementsOf(Category.forType(NoteType.SHOPPING));
        assertThat(counts.get(Category.DAIRY)).isEqualTo(3);
        assertThat(counts.get(Category.BAKERY)).isEqualTo(1);
        assertThat(counts.get(Category.PRODUCE)).isZero();
        assertThat(categoryOrderService.countsFor(aliceId, NoteType.PACKING).get(Category.ELECTRONICS))
                .isEqualTo(1);
    }

    private static List<Category> reversed(NoteType type) {
        List<Category> reversed = new ArrayList<>(Category.forType(type));
        Collections.reverse(reversed);
        return reversed;
    }
}
