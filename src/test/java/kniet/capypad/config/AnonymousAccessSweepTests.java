package kniet.capypad.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import kniet.capypad.TestcontainersConfiguration;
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
import org.springframework.boot.actuate.endpoint.web.PathMappedEndpoints;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The login wall seen by someone without a valid token: no route of the catalog behind the wall answers them with
 * content or changes the database, and exactly the named routes are public. The wall is deny-by-default, so the way
 * it fails is the public set growing, not a forgotten endpoint; this class pins that set.
 */
// Same annotations as SecurityConfigTests, so both share one context and database.
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class AnonymousAccessSweepTests {

    /** The controller routes that answer without a token. A new one is a deliberate change here. */
    private static final Set<String> PUBLIC_ROUTES = Set.of("POST /api/auth/google");

    private static final String BOB_SUB = "sub-bob";

    /** The answer of the wall to every refused request, whatever the path. */
    private static final String UNAUTHORIZED_BODY =
            "{\"type\":\"about:blank\",\"title\":\"Unauthorized\",\"status\":401}";

    /**
     * Headers that must not change the answer: a client asking for JSON, a browser asking for a page, and credentials
     * that are not a token of the app.
     */
    private static final List<Flavour> FLAVOURS = List.of(
            new Flavour("plain", builder -> builder),
            new Flavour("Accept JSON", builder -> builder.accept(MediaType.APPLICATION_JSON)),
            new Flavour("Accept HTML", builder -> builder.accept(MediaType.TEXT_HTML)),
            new Flavour("garbage bearer", builder -> builder.header(HttpHeaders.AUTHORIZATION, "Bearer not-a-token")),
            new Flavour("basic auth", builder -> builder.header(HttpHeaders.AUTHORIZATION, "Basic Ym9iOmJvYg==")));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @Autowired
    private PathMappedEndpoints pathMappedEndpoints;

    @Autowired
    private FilterChainProxy filterChainProxy;

    @Autowired
    private UserService userService;

    @Autowired
    private NoteService noteService;

    @Autowired
    private ItemService itemService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Ids bobs;

    @BeforeEach
    void setUp() {
        // Items and visits go with their notes; users are referenced without a cascade, so they go last.
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        long bobId = userService.recordLogin(BOB_SUB, "bob@example.com", "Bob").getId();
        NoteResponse note = noteService.create(bobId, RouteExamples.NOTE_TYPE, "Bob's");
        NoteItemsResponse items =
                itemService.addAll(note.id(), bobId, "ładowarka").orElseThrow();
        bobs = new Ids(note.id(), items.groups().getFirst().items().getFirst().id());
    }

    @Test
    void shouldHaveExampleForEveryRouteWhenCatalogComparedWithRegistry() {
        Set<String> catalog = RouteCatalog.keys(handlerMapping);
        Set<String> registry = RouteExamples.all().keySet();

        Set<String> withoutExample = new TreeSet<>(catalog);
        withoutExample.removeAll(registry);
        Set<String> withoutRoute = new TreeSet<>(registry);
        withoutRoute.removeAll(catalog);

        assertThat(catalog)
                .as(
                        "Routes without an example (add them to RouteExamples): %s; examples without a route"
                                + " (remove them from RouteExamples): %s",
                        withoutExample, withoutRoute)
                .isEqualTo(registry);
    }

    @Test
    void shouldMarkExactlyPublicRoutesAsPublicWhenExamplesListed() {
        Set<String> markedPublic = RouteExamples.all().values().stream()
                .filter(Example::isPublic)
                .map(Example::key)
                .collect(Collectors.toSet());

        assertThat(markedPublic).isEqualTo(PUBLIC_ROUTES);
    }

    @Test
    void shouldAnswerUnauthorizedWithoutChangingDatabaseWhenAnonymousRequestsAnyRouteBehindWall() throws Exception {
        List<String> failures = new ArrayList<>();
        int swept = 0;
        for (String key : RouteCatalog.keys(handlerMapping)) {
            Example example = RouteExamples.forKey(key);
            if (PUBLIC_ROUTES.contains(key)) {
                continue;
            }
            for (Variant variant : example.variants()) {
                for (Flavour flavour : FLAVOURS) {
                    String label = key + " " + variant + " [" + flavour.name() + "]";
                    MockHttpServletResponse response =
                            send(failures, label, flavour.apply(example.request(bobs, variant)));
                    swept++;
                    if (response == null) {
                        continue;
                    }
                    if (response.getStatus() != HttpStatus.UNAUTHORIZED.value()
                            || !UNAUTHORIZED_BODY.equals(response.getContentAsString())) {
                        failures.add(label + ": expected the wall's 401, got " + response.getStatus() + " "
                                + response.getContentAsString());
                    }
                }
            }
        }

        assertThat(swept).as("Requests sent behind the wall").isPositive();
        assertThat(failures).as("Routes answering an anonymous request").isEmpty();
    }

    @Test
    void shouldReachControllerWithoutSuccessOrChangeWhenAnonymousSendsInvalidVariantToPublicRoute() throws Exception {
        // The public route is past the wall: it answers with its own refusal, not the wall's, yet logs nobody in.
        List<String> failures = new ArrayList<>();
        for (String key : PUBLIC_ROUTES) {
            Example example = RouteExamples.forKey(key);
            for (Variant variant : example.variants()) {
                for (Flavour flavour : FLAVOURS.subList(0, 3)) {
                    String label = key + " " + variant + " [" + flavour.name() + "]";
                    MockHttpServletResponse response =
                            send(failures, label, flavour.apply(example.request(bobs, variant)));
                    if (response == null) {
                        continue;
                    }
                    if (!HttpStatus.valueOf(response.getStatus()).is4xxClientError()
                            || UNAUTHORIZED_BODY.equals(response.getContentAsString())) {
                        failures.add(label + ": expected the route's own refusal, got " + response.getStatus() + " "
                                + response.getContentAsString());
                    }
                }
            }
        }

        assertThat(failures).as("Public routes with an unexpected answer").isEmpty();
    }

    @Test
    void shouldAnswerFixedProblemDetailWhenAnonymousRequestIsRefused() throws Exception {
        // The same body for a real route and an unknown one, so the answer does not even reveal which paths exist.
        for (String path : List.of("/api/notes", "/api/notes/" + bobs.noteId(), "/nie-ma-takiej")) {
            MockHttpServletResponse response =
                    mockMvc.perform(get(path)).andReturn().getResponse();

            assertThat(response.getStatus()).as(path).isEqualTo(HttpStatus.UNAUTHORIZED.value());
            assertThat(response.getContentType()).as(path).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            assertThat(response.getContentAsString()).as(path).isEqualTo(UNAUTHORIZED_BODY);
            assertThat(response.getHeader(HttpHeaders.LOCATION)).as(path).isNull();
        }
    }

    @Test
    void shouldAnswerAnonymousWithoutRefusalWhenErrorPageRequested() throws Exception {
        MockHttpServletResponse response =
                mockMvc.perform(get("/error")).andReturn().getResponse();

        assertThat(response.getRedirectedUrl()).isNull();
        assertThat(response.getStatus())
                .isNotIn(HttpStatus.FOUND.value(), HttpStatus.UNAUTHORIZED.value(), HttpStatus.FORBIDDEN.value());
    }

    @Test
    void shouldExposeOnlyHealthWhenActuatorEndpointsListed() throws Exception {
        assertThat(pathMappedEndpoints.getAllRootPaths())
                .as("Actuator endpoints exposed over the web; a new one needs a deliberate change here")
                .containsExactly("health");

        // Only "/actuator/health" itself is public: neither the index nor a health component matches it.
        mockMvc.perform(get("/actuator")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/health/db")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void shouldAnswerUnauthorizedWhenRoutesOfFormerSessionLoginRequested() throws Exception {
        // Spring Security served these through its filters while the login was a Google session. None is left: a
        // filter coming back with them would answer something else than the wall.
        mockMvc.perform(get("/login")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/oauth2/authorization/google")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/login/oauth2/code/google")
                        .param("code", "forged-code")
                        .param("state", "forged-state"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/logout")).andExpect(status().isUnauthorized());
    }

    @Test
    void shouldHaveExactlyOneFilterChainWhenSecurityIsConfigured() {
        // A second chain could permit what the login wall denies.
        assertThat(filterChainProxy.getFilterChains()).hasSize(1);
    }

    /**
     * Sends {@code request} between two snapshots, records a failure naming {@code label} when it threw, redirected
     * or changed the database, and returns the response, or {@code null} when it threw.
     */
    private MockHttpServletResponse send(List<String> failures, String label, MockHttpServletRequestBuilder request)
            throws Exception {
        DatabaseSnapshot before = DatabaseSnapshot.take(jdbcTemplate);
        MockHttpServletResponse response;
        try {
            response = mockMvc.perform(request).andReturn().getResponse();
        } catch (Exception e) {
            // MockMvc rethrows what the controller throws; record it against the route so the sweep goes on.
            failures.add(label + ": request threw " + e);
            return null;
        }
        DatabaseSnapshot after = DatabaseSnapshot.take(jdbcTemplate);
        if (response.getHeader(HttpHeaders.LOCATION) != null) {
            failures.add(label + ": redirected to " + response.getHeader(HttpHeaders.LOCATION));
        }
        if (!after.equals(before)) {
            failures.add(label + ": changed the database: " + after.changesSince(before));
        }
        return response;
    }

    /** A named change to the headers of a request. */
    private record Flavour(String name, UnaryOperator<MockHttpServletRequestBuilder> headers) {

        MockHttpServletRequestBuilder apply(MockHttpServletRequestBuilder builder) {
            return headers.apply(builder);
        }
    }
}
