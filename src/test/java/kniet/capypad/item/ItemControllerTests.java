package kniet.capypad.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.util.List;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.AccountService;
import kniet.capypad.access.UserService;
import kniet.capypad.category.Category;
import kniet.capypad.note.NoteResponse;
import kniet.capypad.note.NoteService;
import kniet.capypad.note.NoteType;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ItemControllerTests {

    private static final String ALICE_SUB = "sub-alice";
    private static final String CAROL_SUB = "sub-carol";
    private static final String CAROL_EMAIL = "carol@example.com";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserService userService;

    @Autowired
    private NoteService noteService;

    @Autowired
    private ItemService itemService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long aliceId;
    private long carolId;
    private NoteResponse note;

    @BeforeEach
    void setUp() {
        // Items and visits go with their notes; users are referenced without a cascade, so they go last.
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        aliceId =
                userService.recordLogin(ALICE_SUB, "alice@example.com", "Alice").getId();
        carolId = userService.recordLogin(CAROL_SUB, CAROL_EMAIL, "Carol").getId();
        note = noteService.create(aliceId, NoteType.SHOPPING, "Zakupy");
    }

    @Test
    void shouldListGroupsInCategorySetOrderWithCategoriesOfNoteType() throws Exception {
        itemService.addAll(note.id(), aliceId, "mleko\nchleb\njabłka").orElseThrow();

        mockMvc.perform(as(ALICE_SUB, get("/api/notes/{noteId}/items", note.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.note.id").value(note.id()))
                .andExpect(jsonPath("$.note.name").value("Zakupy"))
                .andExpect(jsonPath("$.groups[0].category").value("PRODUCE"))
                .andExpect(jsonPath("$.groups[1].category").value("BAKERY"))
                .andExpect(jsonPath("$.groups[2].category").value("DAIRY"))
                .andExpect(jsonPath("$.groups[2].items[0].content").value("mleko"))
                .andExpect(jsonPath("$.groups[2].items[0].author.viewer").value(true))
                .andExpect(jsonPath("$.groups[2].items[0].edited").value(false))
                .andExpect(jsonPath("$.categories.length()")
                        .value(Category.forType(NoteType.SHOPPING).size()))
                .andExpect(jsonPath("$.categories[0].id").value("PRODUCE"));
    }

    @Test
    void shouldAnswerNotFoundWhenNoteOfOtherUserOrMissing() throws Exception {
        NoteResponse carols = noteService.create(carolId, NoteType.SHOPPING, "Karoliny");

        mockMvc.perform(as(ALICE_SUB, get("/api/notes/{noteId}/items", carols.id())))
                .andExpect(status().isNotFound());
        mockMvc.perform(as(ALICE_SUB, get("/api/notes/{noteId}/items", carols.id() + 1000)))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldStoreLinesAndAnswerWhatWasAddedWhenNothingRepeats() throws Exception {
        add(ALICE_SUB, "mleko\n\n  chleb  ")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added.length()").value(2))
                .andExpect(jsonPath("$.merged.length()").value(0))
                .andExpect(jsonPath("$.items.groups[0].items[0].content").value("chleb"))
                .andExpect(jsonPath("$.items.groups[1].items[0].content").value("mleko"));

        assertThat(contents()).containsExactlyInAnyOrder("mleko", "chleb");
    }

    @Test
    void shouldMergeRepeatedLineAndBringItBackWhenEntryRepeatsTickedItem() throws Exception {
        long itemId = addOne("jajka");
        itemService.setDone(note.id(), itemId, aliceId, true);

        add(ALICE_SUB, "Jajko\nChleb")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.merged.length()").value(1))
                .andExpect(jsonPath("$.merged[0].id").value(itemId))
                .andExpect(jsonPath("$.merged[0].content").value("jajka"))
                .andExpect(jsonPath("$.merged[0].restored").value(true))
                .andExpect(jsonPath("$.added.length()").value(1));

        assertThat(contents()).containsExactlyInAnyOrder("jajka", "Chleb");
    }

    @Test
    void shouldStoreRepeatInOtherWhenBothSwitchesAreOff() throws Exception {
        addOne("mleko");

        mockMvc.perform(as(
                        ALICE_SUB,
                        post("/api/notes/{noteId}/items", note.id())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"content\":\"Mleko\",\"merge\":false,\"autoCategories\":false}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.merged.length()").value(0))
                .andExpect(jsonPath("$.items.groups[1].category").value("OTHER"))
                .andExpect(jsonPath("$.items.groups[1].items[0].content").value("Mleko"));
    }

    @Test
    void shouldPreviewCategoryAndDuplicateWithoutChangingAnything() throws Exception {
        long itemId = addOne("jajka");

        mockMvc.perform(as(
                        ALICE_SUB,
                        get("/api/notes/{noteId}/items/preview", note.id()).param("content", "jajko")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("DAIRY"))
                .andExpect(jsonPath("$.duplicate.id").value(itemId))
                .andExpect(jsonPath("$.duplicate.content").value("jajka"))
                .andExpect(jsonPath("$.duplicate.done").value(false));
        mockMvc.perform(as(
                        ALICE_SUB,
                        get("/api/notes/{noteId}/items/preview", note.id()).param("content", "chleb")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("BAKERY"))
                .andExpect(jsonPath("$.duplicate").doesNotExist());
        mockMvc.perform(as(
                        CAROL_SUB,
                        get("/api/notes/{noteId}/items/preview", note.id()).param("content", "jajko")))
                .andExpect(status().isNotFound());

        assertThat(contents()).containsExactly("jajka");
    }

    void shouldPreviewLikeQueryWhenContentIsPosted() throws Exception {
        long itemId = addOne("jajka");

        postPreview(ALICE_SUB, "{\"content\":\"jajko\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("DAIRY"))
                .andExpect(jsonPath("$.duplicate.id").value(itemId))
                .andExpect(jsonPath("$.duplicate.content").value("jajka"))
                .andExpect(jsonPath("$.duplicate.done").value(false));
        // Missing counts as blank, as in the query.
        postPreview(ALICE_SUB, "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("OTHER"));
        postPreview(CAROL_SUB, "{\"content\":\"jajko\"}").andExpect(status().isNotFound());

        assertThat(contents()).containsExactly("jajka");
    }

    private ResultActions postPreview(String sub, String body) throws Exception {
        return mockMvc.perform(as(
                sub,
                post("/api/notes/{noteId}/items/preview", note.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)));
    }

    @Test
    void shouldRefuseWithCodeAndLineNumberWhenEntryInvalid() throws Exception {
        add(ALICE_SUB, " \n ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMPTY"))
                .andExpect(jsonPath("$.field").value("content"))
                .andExpect(jsonPath("$.detail").value(ItemController.EMPTY_MESSAGE));
        add(ALICE_SUB, "mleko\n".repeat(ItemService.MAX_LINES_PER_BATCH + 1))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TOO_MANY_LINES"))
                .andExpect(jsonPath("$.detail").value(ItemController.TOO_MANY_LINES_MESSAGE));
        add(ALICE_SUB, "mleko\n" + "x".repeat(ItemService.MAX_CONTENT_LENGTH + 1))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TOO_LONG"))
                .andExpect(jsonPath("$.detail").value(ItemController.TOO_LONG_MESSAGE_FORMAT.formatted(2)));
        add(ALICE_SUB, "mleko\n\nse\tr")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CONTROL_CHARACTER"))
                .andExpect(jsonPath("$.detail").value(ItemController.CONTROL_CHARACTER_MESSAGE_FORMAT.formatted(3)));

        assertThat(contents()).isEmpty();
    }

    @Test
    void shouldAnswerNotFoundWithoutMessageWhenNonMemberPostsValidOrInvalidEntry() throws Exception {
        add(CAROL_SUB, " ")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").doesNotExist());
        add(CAROL_SUB, "mleko").andExpect(status().isNotFound());

        assertThat(contents()).isEmpty();
    }

    @Test
    void shouldRestoreItemWithCategoryAndStateWhenDeleteUndone() throws Exception {
        restore(ALICE_SUB, "{\"content\":\"Mleko\",\"category\":\"FROZEN\",\"done\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[0].category").value("FROZEN"))
                .andExpect(jsonPath("$.groups[0].items[0].content").value("Mleko"))
                .andExpect(jsonPath("$.groups[0].items[0].done").value(true));

        assertThat(contents()).containsExactly("Mleko");
    }

    @Test
    void shouldAnswerBadRequestWithoutStoringWhenRestoreInvalid() throws Exception {
        restore(ALICE_SUB, "{\"content\":\"Mleko\",\"category\":\"ELECTRONICS\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CATEGORY_INVALID"));
        restore(ALICE_SUB, "{\"content\":\"Mleko\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CATEGORY_INVALID"));
        restore(ALICE_SUB, "{\"content\":\" \",\"category\":\"DAIRY\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMPTY"));

        assertThat(contents()).isEmpty();
    }

    @Test
    void shouldAnswerNotFoundWhenNonMemberRestores() throws Exception {
        restore(CAROL_SUB, "{}").andExpect(status().isNotFound());
        restore(CAROL_SUB, "{\"content\":\"Mleko\",\"category\":\"DAIRY\"}").andExpect(status().isNotFound());

        assertThat(contents()).isEmpty();
    }

    @Test
    void shouldStoreContentAndCategoryWhenItemEdited() throws Exception {
        long itemId = addOne("mleko");

        edit(ALICE_SUB, itemId, "{\"content\":\"kefir\",\"category\":\"FROZEN\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[0].category").value("FROZEN"))
                .andExpect(jsonPath("$.groups[0].items[0].content").value("kefir"))
                .andExpect(jsonPath("$.groups[0].items[0].edited").value(true));
    }

    @Test
    void shouldMarkPartnerAsAuthorWhenPartnerChangesContent() throws Exception {
        long itemId = addOne("mleko");
        accountService.link(aliceId, CAROL_EMAIL);
        noteService.changeSharing(note.id(), aliceId, true);

        edit(CAROL_SUB, itemId, "{\"content\":\"kefir\",\"category\":\"DAIRY\"}")
                .andExpect(status().isOk());

        mockMvc.perform(as(ALICE_SUB, get("/api/notes/{noteId}/items", note.id())))
                .andExpect(jsonPath("$.groups[0].items[0].author.name").value("Carol"))
                .andExpect(jsonPath("$.groups[0].items[0].author.viewer").value(false))
                .andExpect(jsonPath("$.groups[0].items[0].edited").value(true));
    }

    @Test
    void shouldRefuseCategoryWhenMissingUnknownOrOfOtherNoteType() throws Exception {
        long itemId = addOne("mleko");

        for (String body : List.of(
                "{\"content\":\"kefir\"}",
                "{\"content\":\"kefir\",\"category\":\"GROCERIES\"}",
                "{\"content\":\"kefir\",\"category\":\"ELECTRONICS\"}")) {
            edit(ALICE_SUB, itemId, body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("CATEGORY_INVALID"))
                    .andExpect(jsonPath("$.field").value("category"));
        }

        assertThat(contents()).containsExactly("mleko");
    }

    @Test
    void shouldRefuseWithOwnMessageWhenEditedContentBlankTooLongOrHasControlCharacter() throws Exception {
        long itemId = addOne("mleko");

        edit(ALICE_SUB, itemId, "{\"content\":\" \",\"category\":\"DAIRY\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMPTY"))
                .andExpect(jsonPath("$.detail").value(ItemController.EDIT_EMPTY_MESSAGE));
        edit(ALICE_SUB, itemId, "{\"category\":\"DAIRY\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(ItemController.EDIT_EMPTY_MESSAGE));
        edit(
                        ALICE_SUB,
                        itemId,
                        "{\"content\":\"" + "x".repeat(ItemService.MAX_CONTENT_LENGTH + 1)
                                + "\",\"category\":\"DAIRY\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(ItemController.EDIT_TOO_LONG_MESSAGE));
        edit(ALICE_SUB, itemId, "{\"content\":\"ke\\tfir\",\"category\":\"DAIRY\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(ItemController.EDIT_CONTROL_CHARACTER_MESSAGE));

        assertThat(contents()).containsExactly("mleko");
    }

    @Test
    void shouldAnswerNotFoundBeforeAnyMessageWhenItemOutOfReach() throws Exception {
        NoteResponse carols = noteService.create(carolId, NoteType.SHOPPING, "Karoliny");
        long carolsItem = itemService
                .addAll(carols.id(), carolId, "chleb")
                .orElseThrow()
                .groups()
                .getFirst()
                .items()
                .getFirst()
                .id();

        // Carol's item under Alice's own note, and Carol's note itself, with a body that would get a message.
        edit(ALICE_SUB, carolsItem, "{\"content\":\" \"}").andExpect(status().isNotFound());
        mockMvc.perform(as(
                        ALICE_SUB,
                        patch("/api/notes/{noteId}/items/{itemId}", carols.id(), carolsItem)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"content\":\" \"}")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").doesNotExist());
        mockMvc.perform(as(ALICE_SUB, delete("/api/notes/{noteId}/items/{itemId}", note.id(), carolsItem)))
                .andExpect(status().isNotFound());

        assertThat(itemService.listFor(carols.id(), carolId).orElseThrow().groups())
                .singleElement()
                .satisfies(
                        group -> assertThat(group.items()).singleElement().satisfies(item -> assertThat(item.content())
                                .isEqualTo("chleb")));
    }

    @Test
    void shouldAnswerListWithoutItemWhenDeletedAndNotFoundWhenDeletedAgain() throws Exception {
        long itemId = addOne("mleko");
        addOne("chleb");

        mockMvc.perform(as(ALICE_SUB, delete("/api/notes/{noteId}/items/{itemId}", note.id(), itemId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups.length()").value(1))
                .andExpect(jsonPath("$.groups[0].items[0].content").value("chleb"));
        mockMvc.perform(as(ALICE_SUB, delete("/api/notes/{noteId}/items/{itemId}", note.id(), itemId)))
                .andExpect(status().isNotFound());

        assertThat(contents()).containsExactly("chleb");
    }

    @Test
    void shouldAnswerEmptyListWhenClearedAndNotFoundForStranger() throws Exception {
        itemService.addAll(note.id(), aliceId, "mleko\nchleb").orElseThrow();

        mockMvc.perform(as(CAROL_SUB, delete("/api/notes/{noteId}/items", note.id())))
                .andExpect(status().isNotFound());
        assertThat(contents()).hasSize(2);
        mockMvc.perform(as(ALICE_SUB, delete("/api/notes/{noteId}/items", note.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.note.id").value(note.id()))
                .andExpect(jsonPath("$.groups").isEmpty());
    }

    @Test
    void shouldNotRecordVisitWhenItemsOnlyRead() throws Exception {
        mockMvc.perform(as(ALICE_SUB, get("/api/notes/{noteId}/items", note.id())))
                .andExpect(status().isOk());

        assertThat(lastVisit()).isNull();
    }

    @Test
    void shouldRecordVisitWhenVisitPostedOrItemsChanged() throws Exception {
        mockMvc.perform(as(ALICE_SUB, post("/api/notes/{noteId}/visits", note.id())))
                .andExpect(status().isNoContent());
        Timestamp afterVisit = lastVisit();
        assertThat(afterVisit).isNotNull();

        add(ALICE_SUB, "mleko").andExpect(status().isOk());
        Timestamp afterAdd = lastVisit();
        assertThat(afterAdd).isAfterOrEqualTo(afterVisit);

        long itemId = contentsIds().getFirst();
        edit(ALICE_SUB, itemId, "{\"content\":\"kefir\",\"category\":\"DAIRY\"}")
                .andExpect(status().isOk());
        assertThat(lastVisit()).isAfterOrEqualTo(afterAdd);
    }

    @Test
    void shouldAnswerNotFoundWithoutRecordingWhenVisitPostedForNoteOutOfReach() throws Exception {
        mockMvc.perform(as(CAROL_SUB, post("/api/notes/{noteId}/visits", note.id())))
                .andExpect(status().isNotFound());

        assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM note_visits WHERE note_id = ? AND user_id = ?",
                        Integer.class,
                        note.id(),
                        carolId))
                .isZero();
    }

    private ResultActions add(String sub, String content) throws Exception {
        return mockMvc.perform(as(
                sub,
                post("/api/notes/{noteId}/items", note.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("content", content))));
    }

    private ResultActions restore(String sub, String body) throws Exception {
        return mockMvc.perform(as(
                sub,
                post("/api/notes/{noteId}/items/restore", note.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)));
    }

    private ResultActions edit(String sub, long itemId, String body) throws Exception {
        return mockMvc.perform(as(
                sub,
                patch("/api/notes/{noteId}/items/{itemId}", note.id(), itemId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)));
    }

    private long addOne(String content) {
        return itemService.addAll(note.id(), aliceId, content).orElseThrow().groups().stream()
                .flatMap(group -> group.items().stream())
                .filter(item -> item.content().equals(content))
                .findFirst()
                .orElseThrow()
                .id();
    }

    @Test
    void shouldTickItemOffWhenPatchCarriesDoneAlone() throws Exception {
        long itemId = addOne("mleko");

        edit(ALICE_SUB, itemId, "{\"done\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[0].items[0].done").value(true))
                .andExpect(jsonPath("$.groups[0].items[0].content").value("mleko"));
        assertThat(jdbcTemplate.queryForObject("SELECT done FROM items WHERE id = ?", Boolean.class, itemId))
                .isTrue();

        edit(ALICE_SUB, itemId, "{\"done\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[0].items[0].done").value(false));
    }

    @Test
    void shouldStoreContentCategoryAndDoneAsOneChangeWhenPatchCarriesAllThree() throws Exception {
        long itemId = addOne("mleko");
        String noteOfItem = "(SELECT note_id FROM items WHERE id = ?)";
        long versionBefore =
                jdbcTemplate.queryForObject("SELECT version FROM notes WHERE id = " + noteOfItem, Long.class, itemId);

        edit(ALICE_SUB, itemId, "{\"content\":\"kefir\",\"category\":\"DAIRY\",\"done\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[0].items[0].content").value("kefir"))
                .andExpect(jsonPath("$.groups[0].items[0].done").value(true));

        // One transaction, one change: the version moves once, not once per part of the request.
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT version FROM notes WHERE id = " + noteOfItem, Long.class, itemId))
                .isEqualTo(versionBefore + 1);
    }

    @Test
    void shouldAnswerNotFoundWhenTickingItemOfNoteOutOfReach() throws Exception {
        long itemId = addOne("mleko");

        edit(CAROL_SUB, itemId, "{\"done\":true}").andExpect(status().isNotFound());
        assertThat(jdbcTemplate.queryForObject("SELECT done FROM items WHERE id = ?", Boolean.class, itemId))
                .isFalse();
    }

    @Test
    void shouldAnswerNotModifiedWhenListIsUnchangedSinceVersion() throws Exception {
        addOne("mleko");
        String etag = mockMvc.perform(as(ALICE_SUB, get("/api/notes/{noteId}/items", note.id())))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andReturn()
                .getResponse()
                .getHeader("ETag");
        assertThat(etag).startsWith("\"").endsWith("\"");

        mockMvc.perform(as(
                        ALICE_SUB, get("/api/notes/{noteId}/items", note.id()).header("If-None-Match", etag)))
                .andExpect(status().isNotModified())
                .andExpect(header().string("ETag", etag))
                .andExpect(content().string(""));
        mockMvc.perform(as(
                        ALICE_SUB, get("/api/notes/{noteId}/items", note.id()).header("If-None-Match", "W/" + etag)))
                .andExpect(status().isNotModified());
    }

    @Test
    void shouldAnswerWholeListWhenItChangedSinceVersion() throws Exception {
        long itemId = addOne("mleko");
        String etag = mockMvc.perform(as(ALICE_SUB, get("/api/notes/{noteId}/items", note.id())))
                .andReturn()
                .getResponse()
                .getHeader("ETag");

        edit(ALICE_SUB, itemId, "{\"done\":true}").andExpect(status().isOk());

        String version = mockMvc.perform(as(
                        ALICE_SUB, get("/api/notes/{noteId}/items", note.id()).header("If-None-Match", etag)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[0].items[0].done").value(true))
                .andReturn()
                .getResponse()
                .getHeader("ETag");
        assertThat(version).isNotEqualTo(etag);
        mockMvc.perform(as(ALICE_SUB, get("/api/notes/{noteId}/items", note.id())))
                .andExpect(jsonPath("$.version").value(version.substring(1, version.length() - 1)));
    }

    @Test
    void shouldAnswerWithPartnerWhenPairLinkedSinceVersion() throws Exception {
        String etag = mockMvc.perform(as(ALICE_SUB, get("/api/notes/{noteId}/items", note.id())))
                .andExpect(jsonPath("$.people.length()").value(1))
                .andReturn()
                .getResponse()
                .getHeader("ETag");

        accountService.link(aliceId, CAROL_EMAIL);

        mockMvc.perform(as(
                        ALICE_SUB, get("/api/notes/{noteId}/items", note.id()).header("If-None-Match", etag)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.people.length()").value(2))
                .andExpect(jsonPath("$.people[1].name").value("Carol"));
    }

    @Test
    void shouldAnswerNotFoundRatherThanNotModifiedWhenNoteIsOutOfReach() throws Exception {
        String etag = mockMvc.perform(as(ALICE_SUB, get("/api/notes/{noteId}/items", note.id())))
                .andReturn()
                .getResponse()
                .getHeader("ETag");

        mockMvc.perform(as(
                        CAROL_SUB, get("/api/notes/{noteId}/items", note.id()).header("If-None-Match", etag)))
                .andExpect(status().isNotFound());
    }

    private List<String> contents() {
        return jdbcTemplate.queryForList(
                "SELECT content FROM items WHERE note_id = ? ORDER BY id", String.class, note.id());
    }

    private List<Long> contentsIds() {
        return jdbcTemplate.queryForList("SELECT id FROM items WHERE note_id = ? ORDER BY id", Long.class, note.id());
    }

    private Timestamp lastVisit() {
        List<Timestamp> visits = jdbcTemplate.queryForList(
                "SELECT last_visited_at FROM note_visits WHERE note_id = ? AND user_id = ?",
                Timestamp.class,
                note.id(),
                aliceId);
        return visits.isEmpty() ? null : visits.getFirst();
    }

    /** A JSON object with one string field, escaped by hand for the few characters the tests send. */
    private static String json(String field, String value) {
        String escaped = value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\t", "\\t");
        return "{\"" + field + "\":\"" + escaped + "\"}";
    }

    private static MockHttpServletRequestBuilder as(String sub, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(token -> token.subject(sub)));
    }
}
