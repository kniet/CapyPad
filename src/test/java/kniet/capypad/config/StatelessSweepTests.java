package kniet.capypad.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.TokenService;
import kniet.capypad.access.UserService;
import kniet.capypad.config.RouteExamples.Example;
import kniet.capypad.config.RouteExamples.Ids;
import kniet.capypad.config.RouteExamples.Variant;
import kniet.capypad.item.ItemService;
import kniet.capypad.item.NoteItemsResponse;
import kniet.capypad.note.NoteResponse;
import kniet.capypad.note.NoteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The API keeps no state about who is calling: no route, with a token or without one, opens a session or sets a
 * cookie, and a session is never taken for a login. This is what lets {@code SecurityConfig} switch CSRF protection
 * off: a forged request from a foreign page can only carry what the browser adds by itself, cookies, and none of them
 * authenticates; the token lives in a header only the app sets.
 *
 * <p>Requests carry real tokens from {@link TokenService}, so they pass through the bearer token filter as the app's
 * would.
 */
// Same annotations as SecurityConfigTests and the other sweeps, so all share one context and database.
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class StatelessSweepTests {

    private static final String ALICE_SUB = "sub-alice";
    private static final String BOB_SUB = "sub-bob";
    private static final String CAROL_SUB = "sub-carol";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private UserService userService;

    @Autowired
    private NoteService noteService;

    @Autowired
    private ItemService itemService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Ids alices;

    @BeforeEach
    void setUp() {
        resetFixture();
    }

    @Test
    void shouldOpenNoSessionNorSetCookieWhenAnyRouteIsRequestedWithOrWithoutToken() throws Exception {
        String token = tokenService.issue(ALICE_SUB).token();
        List<Caller> callers = List.of(
                new Caller("Alice with token", builder -> builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)),
                new Caller("anonymous", builder -> builder));
        List<String> failures = new ArrayList<>();
        int sent = 0;
        for (String key : RouteCatalog.keys(handlerMapping)) {
            Example example = RouteExamples.forKey(key);
            for (Variant variant : example.variants()) {
                for (Caller caller : callers) {
                    String label = key + " " + variant + " [" + caller.name() + "]";
                    // A fresh fixture each time, so a delete does not turn the later requests into 404s.
                    resetFixture();
                    MvcResult result;
                    try {
                        result = mockMvc.perform(caller.apply(example.request(alices, variant)))
                                .andReturn();
                    } catch (Exception e) {
                        failures.add(label + ": request threw " + e);
                        continue;
                    }
                    sent++;
                    if (result.getRequest().getSession(false) != null) {
                        failures.add(label + ": opened a session");
                    }
                    if (!result.getResponse().getHeaders(HttpHeaders.SET_COOKIE).isEmpty()) {
                        failures.add(
                                label + ": set a cookie " + result.getResponse().getHeaders(HttpHeaders.SET_COOKIE));
                    }
                }
            }
        }

        assertThat(sent).as("Requests sent").isPositive();
        assertThat(failures).as("Routes keeping state about the caller").isEmpty();
    }

    @Test
    void shouldRefuseWithoutChangeWhenSessionHoldsLoginButNoTokenIsSent() throws Exception {
        // What a forged cross-site request could carry at most: a session cookie. Even a session holding Alice's
        // authentication, as a session login used to leave it, opens nothing.
        MockHttpSession session = sessionHoldingAlice();
        DatabaseSnapshot before = DatabaseSnapshot.take(jdbcTemplate);

        mockMvc.perform(get("/api/notes").session(session)).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/notes")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SHOPPING\",\"name\":\"Forged\"}"))
                .andExpect(status().isUnauthorized());

        assertThat(DatabaseSnapshot.take(jdbcTemplate)).isEqualTo(before);
    }

    @Test
    void shouldAcceptUnsafeRequestWithoutCsrfTokenWhenTokenIsSent() throws Exception {
        // CSRF protection is off on purpose (see the class comment); the app sends no CSRF token and must not need
        // one.
        String token = tokenService.issue(ALICE_SUB).token();

        mockMvc.perform(post("/api/notes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SHOPPING\",\"name\":\"Bez CSRF\"}"))
                .andExpect(status().isCreated());
    }

    /**
     * Rebuilds the fixture from scratch: Alice, Bob and Carol with their {@code users} rows, and a note of Alice with
     * one item, which the path variables point at.
     */
    private void resetFixture() {
        // Items and visits go with their notes; users are referenced without a cascade, so they go last.
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        long aliceId =
                userService.recordLogin(ALICE_SUB, "alice@example.com", "Alice").getId();
        userService.recordLogin(BOB_SUB, "bob@example.com", "Bob");
        userService.recordLogin(CAROL_SUB, "carol@example.com", "Carol");
        String run = UUID.randomUUID().toString().substring(0, 8);
        NoteResponse note = noteService.create(aliceId, RouteExamples.NOTE_TYPE, "alice-note-" + run);
        NoteItemsResponse items =
                itemService.addAll(note.id(), aliceId, "alice-item-" + run).orElseThrow();
        alices = new Ids(note.id(), items.groups().getFirst().items().getFirst().id());
    }

    /** A session holding a {@code SecurityContext} with Alice's authentication, as a session login would leave it. */
    private static MockHttpSession sessionHoldingAlice() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "HS256")
                .subject(ALICE_SUB)
                .build();
        JwtAuthenticationToken authentication =
                new JwtAuthenticationToken(jwt, AuthorityUtils.createAuthorityList("ROLE_USER"));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(authentication));
        return session;
    }

    /** Who sends a request: the headers it carries. */
    private record Caller(String name, UnaryOperator<MockHttpServletRequestBuilder> credentials) {

        MockHttpServletRequestBuilder apply(MockHttpServletRequestBuilder builder) {
            return credentials.apply(builder);
        }
    }
}
