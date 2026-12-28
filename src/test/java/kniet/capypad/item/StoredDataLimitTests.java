package kniet.capypad.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kniet.capypad.LockWaits;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.AccountService;
import kniet.capypad.access.UserService;
import kniet.capypad.category.Category;
import kniet.capypad.category.CategoryCorrectionService;
import kniet.capypad.config.ApiProblemException;
import kniet.capypad.note.NoteService;
import kniet.capypad.note.NoteType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What one person may store, with limits low enough to reach: items of a note, notes of an owner and category
 * corrections. The limits hold when two requests arrive at once, too: the second one waits in another thread for the
 * open transaction of the first.
 */
@SpringBootTest(
        properties = {
            "capypad.limits.items-per-note=3",
            "capypad.limits.notes-per-owner=2",
            "capypad.limits.corrections-per-person=2"
        })
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class StoredDataLimitTests {

    private static final String ITEM_LIMIT_MESSAGE = "Lista może mieć najwyżej 3 produktów.";
    private static final String NOTE_LIMIT_MESSAGE = "Możesz mieć najwyżej 2 list.";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ItemService itemService;

    @Autowired
    private NoteService noteService;

    @Autowired
    private UserService userService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private CategoryCorrectionService categoryCorrectionService;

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
        noteId = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy").id();
    }

    @AfterEach
    void stopThread() {
        otherThread.shutdownNow();
    }

    @Test
    void shouldRefuseWholeAddWhenItWouldCrossItemLimit() throws Exception {
        long milk = add("mleko\nchleb").added().getFirst();
        itemService.setDone(noteId, milk, aliceId, true);
        long version = noteService.versionOf(noteId, aliceId).orElseThrow();

        send("/api/notes/" + noteId + "/items", "{\"content\":\"mleko\\nser\\nmasło\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ITEM_LIMIT"))
                .andExpect(jsonPath("$.detail").value(ITEM_LIMIT_MESSAGE));

        // Not even the ticked item the first line repeats came back.
        assertThat(contents()).containsExactly("mleko", "chleb");
        assertThat(jdbcTemplate.queryForObject("SELECT done FROM items WHERE id = ?", Boolean.class, milk))
                .isTrue();
        assertThat(noteService.versionOf(noteId, aliceId)).contains(version);
    }

    @Test
    void shouldStillMergeWhenNoteIsFull() {
        add("mleko\nchleb\nser");

        ItemAddResult result = add("Mleko\nsery");

        assertThat(result.added()).isEmpty();
        assertThat(result.merged()).hasSize(2);
        assertThatThrownBy(() -> itemService.add(noteId, aliceId, "mleko", false, true))
                .isInstanceOf(ApiProblemException.class);
    }

    @Test
    void shouldRefuseRestoreWhenNoteIsFull() throws Exception {
        add("mleko\nchleb\nser");

        send("/api/notes/" + noteId + "/items/restore", "{\"content\":\"masło\",\"category\":\"DAIRY\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(ITEM_LIMIT_MESSAGE));

        assertThat(contents()).containsExactly("mleko", "chleb", "ser");
    }

    @Test
    void shouldKeepItemLimitWhenAddsAndRestoresOverlap() throws Exception {
        add("mleko\nchleb");

        assertRefused(() -> add("ser"), () -> add("masło"), ITEM_LIMIT_MESSAGE);
        assertThat(contents()).containsExactly("mleko", "chleb", "ser");

        jdbcTemplate.update("DELETE FROM items WHERE content = 'ser'");
        assertRefused(
                () -> add("ser"),
                () -> itemService.restore(noteId, aliceId, "masło", Category.DAIRY, false),
                ITEM_LIMIT_MESSAGE);
        assertThat(contents()).containsExactly("mleko", "chleb", "ser");
    }

    @Test
    void shouldRefuseNoteWhenOwnerHasTooMany() throws Exception {
        noteService.create(aliceId, NoteType.PACKING, "Wyjazd");

        send("/api/notes", "{\"type\":\"SHOPPING\",\"name\":\"Trzecia\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOTE_LIMIT"))
                .andExpect(jsonPath("$.detail").value(NOTE_LIMIT_MESSAGE));

        assertThat(noteService.listFor(aliceId)).hasSize(2);
        // Each person has a limit of their own.
        assertThat(noteService.create(carolId, NoteType.SHOPPING, "Karoliny")).isNotNull();
    }

    @Test
    void shouldKeepNoteLimitWhenCreationsOverlap() throws Exception {
        assertRefused(
                () -> noteService.create(aliceId, NoteType.SHOPPING, "Druga"),
                () -> noteService.create(aliceId, NoteType.SHOPPING, "Trzecia"),
                NOTE_LIMIT_MESSAGE);

        assertThat(noteService.listFor(aliceId)).hasSize(2);
    }

    @Test
    void shouldForgetOldestCorrectionsOfBothWhenThereAreTooMany() {
        accountService.link(aliceId, "carol@example.com");
        // Carol has one more, the oldest of hers.
        categoryCorrectionService.remember(carolId, NoteType.PACKING, "namiot", Category.OTHER, false);
        categoryCorrectionService.remember(aliceId, NoteType.SHOPPING, "mleko", Category.DRINKS, true);
        categoryCorrectionService.remember(aliceId, NoteType.SHOPPING, "chleb", Category.DRINKS, true);
        // Corrected again, so no longer the oldest.
        categoryCorrectionService.remember(aliceId, NoteType.SHOPPING, "mleko", Category.FROZEN, true);

        categoryCorrectionService.remember(aliceId, NoteType.SHOPPING, "ser", Category.DRINKS, true);

        for (long personId : List.of(aliceId, carolId)) {
            assertThat(jdbcTemplate.queryForList(
                            "SELECT content_key FROM category_corrections WHERE user_id = ?", String.class, personId))
                    .containsExactlyInAnyOrder("mleko", "ser");
        }
    }

    /** Runs {@code first}, commits it once {@code second} waits for it, and expects the second to be refused. */
    private void assertRefused(Runnable first, Callable<?> second, String message) {
        Future<?> running = new TransactionTemplate(transactionManager).execute(status -> {
            first.run();
            Future<?> waiting = otherThread.submit(second);
            LockWaits.awaitBlocked(jdbcTemplate);
            return waiting;
        });
        assertThatThrownBy(() -> running.get(20, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(ApiProblemException.class)
                .hasMessage(message);
    }

    private ResultActions send(String path, String body) throws Exception {
        return mockMvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(jwt().jwt(token -> token.subject("sub-alice"))));
    }

    private ItemAddResult add(String content) {
        return itemService.add(noteId, aliceId, content, true, true).orElseThrow();
    }

    private List<String> contents() {
        return jdbcTemplate.queryForList(
                "SELECT content FROM items WHERE note_id = ? ORDER BY id", String.class, noteId);
    }
}
