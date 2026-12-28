package kniet.capypad.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.UserService;
import kniet.capypad.category.Category;
import kniet.capypad.note.NoteResponse;
import kniet.capypad.note.NoteService;
import kniet.capypad.note.NoteType;
import org.hibernate.StaleObjectStateException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The partner deletes an item between the moment an edit or a delete reads it and the moment the change is
 * flushed. The race is forced on the real path: the spied repository answers {@code findByIdVisible} with its real
 * result and then deletes that row in a transaction of its own, committed before the service goes on, which is
 * exactly what the partner's delete does. A context of its own, because the spy replaces the repository bean.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ItemConcurrentDeleteTests {

    private static final String ALICE_SUB = "sub-alice";

    @MockitoSpyBean
    private ItemRepository itemRepository;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ItemService itemService;

    @Autowired
    private NoteService noteService;

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private long aliceId;

    @BeforeEach
    void setUp() {
        // Items and visits go with their notes; users are referenced without a cascade, so they go last.
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        aliceId =
                userService.recordLogin(ALICE_SUB, "alice@example.com", "Alice").getId();
    }

    @Test
    void shouldThrowOptimisticLockingFailureWhenItemIsDeletedDuringEdit() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long itemId = addOne(note, "mleko");
        addOne(note, "chleb");
        List<Map<String, Object>> otherBefore = otherItems(note.id(), itemId);
        deleteRowAfterEveryRead();

        // Same category, changed content: the managed item is dirty and its update is flushed.
        assertThatThrownBy(() -> itemService.edit(note.id(), itemId, aliceId, "kefir", Category.DAIRY))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);

        assertThat(rowExists(itemId)).isFalse();
        assertThat(otherItems(note.id(), itemId)).isEqualTo(otherBefore);
    }

    @Test
    void shouldThrowOptimisticLockingFailureWhenItemIsDeletedDuringDelete() {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long itemId = addOne(note, "mleko");
        addOne(note, "chleb");
        List<Map<String, Object>> otherBefore = otherItems(note.id(), itemId);
        deleteRowAfterEveryRead();

        // Two deletes of one item: the second one deletes no row.
        assertThatThrownBy(() -> itemService.delete(note.id(), itemId, aliceId))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);

        assertThat(rowExists(itemId)).isFalse();
        assertThat(otherItems(note.id(), itemId)).isEqualTo(otherBefore);
    }

    @Test
    void shouldReturnNotFoundWhenItemIsDeletedDuringEdit() throws Exception {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long itemId = addOne(note, "mleko");
        addOne(note, "chleb");
        List<Map<String, Object>> otherBefore = otherItems(note.id(), itemId);
        // After the fixtures, so setting them up can never trigger the delete.
        deleteRowAfterEveryRead();
        MockHttpServletRequestBuilder request = patch("/api/notes/{noteId}/items/{itemId}", note.id(), itemId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"kefir\",\"category\":\"DAIRY\"}");

        String body = performExpectingNotFound(request);

        assertNothingOfTheException(body);
        assertThat(rowExists(itemId)).isFalse();
        assertThat(otherItems(note.id(), itemId)).isEqualTo(otherBefore);
    }

    @Test
    void shouldReturnNotFoundWhenItemIsDeletedDuringDelete() throws Exception {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        long itemId = addOne(note, "mleko");
        addOne(note, "chleb");
        List<Map<String, Object>> otherBefore = otherItems(note.id(), itemId);
        // After the fixtures, so setting them up can never trigger the delete.
        deleteRowAfterEveryRead();
        MockHttpServletRequestBuilder request = delete("/api/notes/{noteId}/items/{itemId}", note.id(), itemId);

        String body = performExpectingNotFound(request);

        assertNothingOfTheException(body);
        assertThat(rowExists(itemId)).isFalse();
        assertThat(otherItems(note.id(), itemId)).isEqualTo(otherBefore);
    }

    /**
     * Makes every {@code findByIdVisible} answer with the real result and then delete the item it found, in a
     * transaction of its own that commits before the caller goes on: the partner's delete, landing between the
     * read and the flush.
     */
    private void deleteRowAfterEveryRead() {
        doAnswer(invocation -> {
                    Object found = Mockito.mockingDetails(itemRepository)
                            .getMockCreationSettings()
                            .getDefaultAnswer()
                            .answer(invocation);
                    long itemId = invocation.getArgument(0);
                    TransactionTemplate otherMember = new TransactionTemplate(transactionManager);
                    otherMember.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                    otherMember.executeWithoutResult(
                            status -> jdbcTemplate.update("DELETE FROM items WHERE id = ?", itemId));
                    return found;
                })
                .when(itemRepository)
                .findByIdVisible(anyLong(), anyLong(), anyLong());
    }

    private String performExpectingNotFound(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.with(alice()))
                .andExpect(status().isNotFound())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private static void assertNothingOfTheException(String body) {
        assertThat(body)
                .doesNotContain(ObjectOptimisticLockingFailureException.class.getSimpleName())
                .doesNotContain(StaleObjectStateException.class.getSimpleName());
    }

    private long addOne(NoteResponse note, String content) {
        NoteItemsResponse response =
                itemService.addAll(note.id(), aliceId, content).orElseThrow();
        return response.groups().stream()
                .flatMap(group -> group.items().stream())
                .filter(item -> item.content().equals(content))
                .findFirst()
                .orElseThrow()
                .id();
    }

    private boolean rowExists(long itemId) {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM items WHERE id = ?", Integer.class, itemId);
        return count != null && count > 0;
    }

    /** Every stored column of the note's other items, in id order, so any change to them shows. */
    private List<Map<String, Object>> otherItems(long noteId, long itemId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM items WHERE note_id = ? AND id <> ? ORDER BY id", noteId, itemId);
        assertThat(rows).isNotEmpty();
        return rows;
    }

    private static JwtRequestPostProcessor alice() {
        return jwt().jwt(token -> token.subject(ALICE_SUB));
    }
}
