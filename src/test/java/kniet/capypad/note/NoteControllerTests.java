package kniet.capypad.note;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.AccountService;
import kniet.capypad.access.Avatar;
import kniet.capypad.access.UserService;
import kniet.capypad.item.ItemService;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class NoteControllerTests {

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

    @BeforeEach
    void setUp() {
        // Items and visits go with their notes; users are referenced without a cascade, so they go last.
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        aliceId =
                userService.recordLogin(ALICE_SUB, "alice@example.com", "Alice").getId();
        carolId = userService.recordLogin(CAROL_SUB, CAROL_EMAIL, "Carol").getId();
    }

    @Test
    void shouldReturnEmptyListWhenUserHasNoNotes() throws Exception {
        mockMvc.perform(asAlice(get("/api/notes")))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test
    void shouldAnswerCreatedWithNoteAndLocationWhenNoteCreated() throws Exception {
        String location = create("{\"type\":\"SHOPPING\",\"name\":\"Na weekend\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Na weekend"))
                .andExpect(jsonPath("$.type").value("SHOPPING"))
                .andReturn()
                .getResponse()
                .getHeader("Location");

        long id = noteService.listFor(aliceId).getFirst().id();
        assertThat(location).isEqualTo("/api/notes/" + id);
        mockMvc.perform(asAlice(get(location)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.name").value("Na weekend"));
    }

    @Test
    void shouldGiveDefaultNamesInOrderWhenNameLeftBlankTwice() throws Exception {
        create("{\"type\":\"PACKING\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Nowy wyjazd"));
        create("{\"type\":\"PACKING\",\"name\":\"  \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Nowy wyjazd 2"));
    }

    @Test
    void shouldRefuseWithFieldMessageWhenNameTooLongOrHoldsControlCharacter() throws Exception {
        create("{\"type\":\"SHOPPING\",\"name\":\"" + "x".repeat(NoteService.MAX_NAME_LENGTH + 1) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NAME_TOO_LONG"))
                .andExpect(jsonPath("$.field").value("name"))
                .andExpect(jsonPath("$.detail").value(NoteController.NAME_TOO_LONG_MESSAGE));
        create("{\"type\":\"SHOPPING\",\"name\":\"Zak\\u0000upy\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("NAME_CONTROL_CHARACTER"))
                .andExpect(jsonPath("$.detail").value(NoteController.NAME_CONTROL_CHARACTER_MESSAGE));

        assertThat(noteService.listFor(aliceId)).isEmpty();
    }

    @Test
    void shouldRefuseWithTypeMessageWhenTypeMissingOrUnknown() throws Exception {
        for (String body : new String[] {"{\"name\":\"Lista\"}", "{\"type\":\"GROCERIES\",\"name\":\"Lista\"}"}) {
            create(body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("TYPE_REQUIRED"))
                    .andExpect(jsonPath("$.field").value("type"))
                    .andExpect(jsonPath("$.detail").value(NoteController.TYPE_REQUIRED_MESSAGE));
        }

        assertThat(noteService.listFor(aliceId)).isEmpty();
    }

    @Test
    void shouldAnswerBadRequestWhenBodyIsNotJson() throws Exception {
        mockMvc.perform(asAlice(post("/api/notes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("type=SHOPPING")))
                .andExpect(status().isBadRequest());

        assertThat(noteService.listFor(aliceId)).isEmpty();
    }

    @Test
    void shouldListPeopleOfEachNoteWithViewerMarked() throws Exception {
        NoteResponse note = sharedWithCarol("Wspólna");
        accountService.changeAvatar(carolId, Avatar.FOX);

        mockMvc.perform(asAlice(get("/api/notes")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(note.id()))
                .andExpect(jsonPath("$[0].name").value("Wspólna"))
                .andExpect(jsonPath("$[0].type").value("SHOPPING"))
                .andExpect(jsonPath("$[0].shared").value(true))
                .andExpect(jsonPath("$[0].owned").value(true))
                .andExpect(jsonPath("$[0].people[0].name").value("Alice"))
                .andExpect(jsonPath("$[0].people[0].avatar").value("CAPY"))
                .andExpect(jsonPath("$[0].people[0].viewer").value(true))
                .andExpect(jsonPath("$[0].people[1].name").value("Carol"))
                .andExpect(jsonPath("$[0].people[1].avatar").value("FOX"))
                .andExpect(jsonPath("$[0].people[1].viewer").value(false));
        mockMvc.perform(as(CAROL_SUB, get("/api/notes")))
                .andExpect(jsonPath("$[0].owned").value(false))
                .andExpect(jsonPath("$[0].people[1].viewer").value(true));
    }

    @Test
    void shouldSwitchSharingAndAnswerWithNote() throws Exception {
        accountService.link(aliceId, CAROL_EMAIL);
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Wspólna");

        share(ALICE_SUB, note.id(), "{\"shared\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shared").value(true))
                .andExpect(jsonPath("$.owned").value(true));
        assertThat(noteService.findFor(note.id(), carolId)).isPresent();

        share(CAROL_SUB, note.id(), "{\"shared\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shared").value(false))
                .andExpect(jsonPath("$.owned").value(false));
        assertThat(noteService.findFor(note.id(), carolId)).isEmpty();
    }

    @Test
    void shouldRefuseSharingWithoutPartnerOrFlag() throws Exception {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Moja");

        share(ALICE_SUB, note.id(), "{\"shared\":true}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_PARTNER"))
                .andExpect(jsonPath("$.detail").value(NoteController.NO_PARTNER_MESSAGE));
        share(ALICE_SUB, note.id(), "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SHARED_REQUIRED"));
        // A stranger gets 404 before any message.
        share(CAROL_SUB, note.id(), "{}").andExpect(status().isNotFound());

        assertThat(noteService.findFor(note.id(), aliceId).orElseThrow().shared())
                .isFalse();
    }

    @Test
    void shouldFlagNoteAsChangedWhenPartnerAddedItemUntilViewerVisitsIt() throws Exception {
        NoteResponse note = sharedWithCarol("Wspólna");
        noteService.recordVisit(note.id(), aliceId, Instant.now());
        itemService.addAll(note.id(), carolId, "mleko").orElseThrow();

        mockMvc.perform(asAlice(get("/api/notes")))
                .andExpect(jsonPath("$[0].changed").value(true));
        // Listing again without opening the note keeps the flag.
        mockMvc.perform(asAlice(get("/api/notes")))
                .andExpect(jsonPath("$[0].changed").value(true));

        mockMvc.perform(asAlice(post("/api/notes/{noteId}/visits", note.id()))).andExpect(status().isNoContent());

        mockMvc.perform(asAlice(get("/api/notes")))
                .andExpect(jsonPath("$[0].changed").value(false));
    }

    @Test
    void shouldSummarizeItemsWithCountsPreviewAndContents() throws Exception {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Tydzień");
        itemService
                .addAll(note.id(), aliceId, "mleko\nchleb\nser\njajka\nmasło")
                .orElseThrow();
        // Ticking items arrives in slice 4; until then the state is set straight in the table.
        jdbcTemplate.update("UPDATE items SET done = TRUE WHERE content IN ('Chleb', 'chleb')");
        NoteResponse empty = noteService.create(aliceId, NoteType.PACKING, "Pusta");

        mockMvc.perform(asAlice(get("/api/notes")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(empty.id()))
                .andExpect(jsonPath("$[0].itemCount").value(0))
                .andExpect(jsonPath("$[0].openCount").value(0))
                .andExpect(jsonPath("$[0].preview").isEmpty())
                .andExpect(jsonPath("$[0].contents").isEmpty())
                .andExpect(jsonPath("$[1].itemCount").value(5))
                .andExpect(jsonPath("$[1].openCount").value(4))
                .andExpect(jsonPath("$[1].preview.length()").value(3))
                .andExpect(jsonPath("$[1].preview[0]").value("mleko"))
                .andExpect(jsonPath("$[1].preview[1]").value("ser"))
                .andExpect(jsonPath("$[1].preview[2]").value("jajka"))
                .andExpect(jsonPath("$[1].contents.length()").value(5))
                .andExpect(jsonPath("$[1].contents[1]").value("chleb"));
    }

    @Test
    void shouldNotFlagNoteAsChangedForOwnItems() throws Exception {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Moja");
        itemService.addAll(note.id(), aliceId, "mleko").orElseThrow();

        mockMvc.perform(asAlice(get("/api/notes")))
                .andExpect(jsonPath("$[0].changed").value(false));
    }

    @Test
    void shouldRenameNoteWhenNameValid() throws Exception {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Stara");

        rename(note.id(), "{\"name\":\"Nowa\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Nowa"));

        assertThat(noteService.findFor(note.id(), aliceId).orElseThrow().name()).isEqualTo("Nowa");
    }

    @Test
    void shouldRefuseRenameWithMessageWhenNameBlankTooLongOrHoldsControlCharacter() throws Exception {
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Stara");

        rename(note.id(), "{\"name\":\" \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("NAME_EMPTY"))
                .andExpect(jsonPath("$.detail").value(NoteController.RENAME_EMPTY_MESSAGE));
        rename(note.id(), "{\"name\":\"" + "x".repeat(NoteService.MAX_NAME_LENGTH + 1) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("NAME_TOO_LONG"));
        rename(note.id(), "{\"name\":\"a\\u0007b\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("NAME_CONTROL_CHARACTER"));

        assertThat(noteService.findFor(note.id(), aliceId).orElseThrow().name()).isEqualTo("Stara");
    }

    @Test
    void shouldAnswerNotFoundWithoutMessageOrRenameWhenStrangerRenames() throws Exception {
        NoteResponse note = noteService.create(carolId, NoteType.SHOPPING, "Karoliny");

        rename(note.id(), "{\"name\":\" \"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").doesNotExist());
        rename(note.id(), "{\"name\":\"Przejęta\"}").andExpect(status().isNotFound());

        assertThat(noteService.findFor(note.id(), carolId).orElseThrow().name()).isEqualTo("Karoliny");
    }

    @Test
    void shouldDeleteNoteForBothAndAnswerNotFoundWhenDeletedAgain() throws Exception {
        NoteResponse note = sharedWithCarol("Do usunięcia");

        mockMvc.perform(as(CAROL_SUB, delete("/api/notes/{noteId}", note.id())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_OWNER"))
                .andExpect(jsonPath("$.detail").value(NoteController.NOT_OWNER_MESSAGE));
        mockMvc.perform(asAlice(delete("/api/notes/{noteId}", note.id()))).andExpect(status().isNoContent());

        assertThat(noteService.findFor(note.id(), carolId)).isEmpty();
        mockMvc.perform(asAlice(delete("/api/notes/{noteId}", note.id()))).andExpect(status().isNotFound());
        mockMvc.perform(asAlice(get("/api/notes/{noteId}", note.id()))).andExpect(status().isNotFound());
    }

    @Test
    void shouldAnswerNotFoundWithoutDeletingWhenStrangerDeletes() throws Exception {
        NoteResponse note = noteService.create(carolId, NoteType.SHOPPING, "Karoliny");

        mockMvc.perform(asAlice(delete("/api/notes/{noteId}", note.id()))).andExpect(status().isNotFound());

        assertThat(noteService.findFor(note.id(), carolId)).isPresent();
    }

    private ResultActions create(String body) throws Exception {
        return mockMvc.perform(asAlice(
                post("/api/notes").contentType(MediaType.APPLICATION_JSON).content(body)));
    }

    private ResultActions rename(long noteId, String body) throws Exception {
        return mockMvc.perform(asAlice(patch("/api/notes/{noteId}", noteId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)));
    }

    private ResultActions share(String sub, long noteId, String body) throws Exception {
        return mockMvc.perform(as(
                sub,
                put("/api/notes/{noteId}/sharing", noteId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)));
    }

    /** A note of Alice, linked with Carol, shared with her. */
    private NoteResponse sharedWithCarol(String name) {
        accountService.link(aliceId, CAROL_EMAIL);
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, name);
        noteService.changeSharing(note.id(), aliceId, true);
        return note;
    }

    private static MockHttpServletRequestBuilder asAlice(MockHttpServletRequestBuilder request) {
        return request.with(alice());
    }

    private static MockHttpServletRequestBuilder as(String sub, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(token -> token.subject(sub)));
    }

    private static RequestPostProcessor alice() {
        return jwt().jwt(token -> token.subject(ALICE_SUB));
    }
}
