package kniet.capypad.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;

import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.UserService;
import kniet.capypad.note.NoteResponse;
import kniet.capypad.note.NoteService;
import kniet.capypad.note.NoteType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Both people add the same line to one list at the same moment. The race is forced on the real path: the spied
 * repository lets each add read the items of the note and then waits, for a while, until the other add has read them
 * too, so without a lock both see a list without the line and both store it. A context of its own, because the spy
 * replaces the repository bean.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ItemConcurrentAddTests {

    @MockitoSpyBean
    private ItemRepository itemRepository;

    @Autowired
    private ItemService itemService;

    @Autowired
    private NoteService noteService;

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long aliceId;

    @BeforeEach
    void setUp() {
        // Items and visits go with their notes; users are referenced without a cascade, so they go last.
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        aliceId = userService
                .recordLogin("sub-alice", "alice@example.com", "Alice")
                .getId();
    }

    @Test
    void shouldStoreOneItemWhenSameLineIsAddedTwiceAtOnce() throws Exception {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
        CyclicBarrier bothRead = new CyclicBarrier(2);
        AtomicInteger reads = new AtomicInteger();
        doAnswer(invocation -> {
                    Object items = Mockito.mockingDetails(itemRepository)
                            .getMockCreationSettings()
                            .getDefaultAnswer()
                            .answer(invocation);
                    if (reads.incrementAndGet() <= 2) {
                        try {
                            // With the lock the other add cannot read before this one commits: the wait runs out.
                            bothRead.await(2, TimeUnit.SECONDS);
                        } catch (Exception timedOutOrBroken) {
                            // Going on either way is the point.
                        }
                    }
                    return items;
                })
                .when(itemRepository)
                .findAllVisible(anyLong(), anyLong());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<?>> adds = List.of(
                    pool.submit(() -> itemService.add(note.id(), aliceId, "mleko", true, true)),
                    pool.submit(() -> itemService.add(note.id(), aliceId, "mleko", true, true)));
            for (Future<?> add : adds) {
                add.get(20, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(jdbcTemplate.queryForList("SELECT content FROM items WHERE note_id = ?", String.class, note.id()))
                .containsExactly("mleko");
    }
}
