package kniet.capypad.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kniet.capypad.TestcontainersConfiguration;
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
class AccountControllerTests {

    private static final String ALICE_SUB = "sub-alice";
    private static final String CAROL_SUB = "sub-carol";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserService userService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private NoteService noteService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long aliceId;
    private long carolId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        aliceId =
                userService.recordLogin(ALICE_SUB, "alice@example.com", "Alice").getId();
        carolId =
                userService.recordLogin(CAROL_SUB, "carol@example.com", "Carol").getId();
        userService.recordLogin("sub-dave", "dave@example.com", "Dave");
    }

    @Test
    void shouldShowAccountWithoutPartner() throws Exception {
        mockMvc.perform(as(ALICE_SUB, get("/api/account")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Alice"))
                .andExpect(jsonPath("$.email").value("alice@example.com"))
                .andExpect(jsonPath("$.avatar").value("CAPY"))
                .andExpect(jsonPath("$.partner").isEmpty());
    }

    @Test
    void shouldChangeAvatarAndRefuseMissingOrUnknownOne() throws Exception {
        edit("{\"avatar\":\"FOX\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatar").value("FOX"));
        edit("{\"avatar\":\"DOG\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AVATAR_REQUIRED"))
                .andExpect(jsonPath("$.detail").value(AccountController.AVATAR_REQUIRED_MESSAGE));
        edit("{}").andExpect(status().isBadRequest());

        assertThat(accountService.find(aliceId).avatar()).isEqualTo(Avatar.FOX);
    }

    @Test
    void shouldLinkPartnerAndAnswerWithAccount() throws Exception {
        link(ALICE_SUB, "carol@example.com")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.partner.name").value("Carol"))
                .andExpect(jsonPath("$.partner.email").value("carol@example.com"))
                .andExpect(jsonPath("$.partner.avatar").value("CAPY"));
        mockMvc.perform(as(CAROL_SUB, get("/api/account")))
                .andExpect(jsonPath("$.partner.name").value("Alice"));
        // Again with the same partner: still fine.
        link(ALICE_SUB, "carol@example.com").andExpect(status().isOk());
    }

    @Test
    void shouldRefuseLinkWithCodeAndMessage() throws Exception {
        link(ALICE_SUB, " ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMAIL_REQUIRED"))
                .andExpect(jsonPath("$.field").value("email"));
        link(ALICE_SUB, "a".repeat(321))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMAIL_TOO_LONG"))
                .andExpect(jsonPath("$.field").value("email"));
        link(ALICE_SUB, "alice@example.com")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("SELF"))
                .andExpect(jsonPath("$.detail").value(AccountController.SELF_MESSAGE));
        link(ALICE_SUB, "stranger@example.com")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("NOT_ALLOWED"))
                .andExpect(jsonPath("$.detail").value(AccountController.NOT_ALLOWED_MESSAGE));
        link(ALICE_SUB, "allowed@example.com")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("NOT_REGISTERED"))
                .andExpect(jsonPath("$.detail").value(AccountController.NOT_REGISTERED_MESSAGE));
        accountService.link(carolId, "dave@example.com");
        link(ALICE_SUB, "carol@example.com")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PARTNER_TAKEN"))
                .andExpect(jsonPath("$.detail").value(AccountController.PARTNER_TAKEN_MESSAGE));
        link(CAROL_SUB, "alice@example.com")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_PAIRED"))
                .andExpect(jsonPath("$.detail").value(AccountController.ALREADY_PAIRED_MESSAGE));

        assertThat(accountService.find(aliceId).partner()).isNull();
    }

    @Test
    void shouldUnlinkAndTakeSharedNotesBack() throws Exception {
        accountService.link(aliceId, "carol@example.com");
        NoteResponse note = noteService.create(aliceId, NoteType.SHOPPING, "Wspólna");
        noteService.changeSharing(note.id(), aliceId, true);

        mockMvc.perform(as(CAROL_SUB, delete("/api/account/partner"))).andExpect(status().isNoContent());

        assertThat(accountService.find(aliceId).partner()).isNull();
        assertThat(noteService.findFor(note.id(), carolId)).isEmpty();
        assertThat(noteService.findFor(note.id(), aliceId).orElseThrow().shared())
                .isFalse();
        // Without a partner it is still 204.
        mockMvc.perform(as(CAROL_SUB, delete("/api/account/partner"))).andExpect(status().isNoContent());
    }

    private ResultActions edit(String body) throws Exception {
        return mockMvc.perform(as(
                ALICE_SUB,
                patch("/api/account").contentType(MediaType.APPLICATION_JSON).content(body)));
    }

    private ResultActions link(String sub, String email) throws Exception {
        return mockMvc.perform(as(
                sub,
                put("/api/account/partner")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}")));
    }

    private static MockHttpServletRequestBuilder as(String sub, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(token -> token.subject(sub)));
    }
}
