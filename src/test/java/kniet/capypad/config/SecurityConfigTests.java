package kniet.capypad.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.AuthProperties;
import kniet.capypad.access.TokenService;
import kniet.capypad.access.UserService;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class SecurityConfigTests {

    private static final String SUB = "sub-home";

    /** Base64 of 32 bytes, but not the key of the test profile. */
    private static final String OTHER_SECRET = "b3RoZXItc2VjcmV0LW9mLWF0LWxlYXN0LTMyLWJ5dGVz";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserService userService;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private AuthProperties authProperties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void recordUser() {
        // The note list resolves the token's subject to a users row, so it has to exist. Memberships reference
        // users without a cascade; deleting notes first removes them too.
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        userService.recordLogin(SUB, "allowed@example.com", "Test User");
    }

    @Test
    void shouldAnswerUnauthorizedProblemWhenAnonymousRequestsApi() throws Exception {
        mockMvc.perform(get("/api/notes").accept(MediaType.TEXT_HTML))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @Test
    void shouldNotCreateSessionWhenAnonymousRequestIsRefused() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/notes"))
                .andExpect(status().isUnauthorized())
                .andReturn();

        assertThat(result.getRequest().getSession(false)).isNull();
    }

    @Test
    void shouldServeHealthWhenAnonymous() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(content().string(Matchers.containsString("\"status\":\"UP\"")));
    }

    @Test
    void shouldRequireLoginWhenAnonymousRequestsHealthDetails() throws Exception {
        mockMvc.perform(get("/actuator/health/db")).andExpect(status().isUnauthorized());
    }

    @Test
    void shouldListNotesAsJsonWhenTokenIssuedBySelfIsSent() throws Exception {
        String token = tokenService.issue(SUB).token();

        mockMvc.perform(get("/api/notes").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("[]"));
    }

    @Test
    void shouldAnswerUnauthorizedWhenValidTokenBelongsToEmailOffAllowList() throws Exception {
        // As if the address had been taken off the list after the login: the token itself is still valid.
        userService.recordLogin("sub-removed", "removed@example.com", "Removed");
        String token = tokenService.issue("sub-removed").token();

        mockMvc.perform(get("/api/notes").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string("{\"type\":\"about:blank\",\"title\":\"Unauthorized\",\"status\":401}"));
    }

    @Test
    void shouldAnswerUnauthorizedWhenValidTokenBelongsToSubjectWithoutUsersRow() throws Exception {
        String token = tokenService.issue("sub-never-logged-in").token();

        mockMvc.perform(get("/api/notes").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldAnswerFixedUnauthorizedWhenTokenIsGarbage() throws Exception {
        mockMvc.perform(get("/api/notes").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(content().string("{\"type\":\"about:blank\",\"title\":\"Unauthorized\",\"status\":401}"));
    }

    @Test
    void shouldAnswerUnauthorizedWhenTokenHasExpired() throws Exception {
        // Issued 31 days ago with the 30-day validity of the test profile.
        Clock past = Clock.fixed(Instant.now().minus(Duration.ofDays(31)), ZoneOffset.UTC);
        String token = new TokenService(authProperties, past).issue(SUB).token();

        mockMvc.perform(get("/api/notes").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldAnswerUnauthorizedWhenTokenIsSignedWithAnotherKey() throws Exception {
        AuthProperties other = new AuthProperties(List.of("test-client-id"), OTHER_SECRET, null, null);
        String token = new TokenService(other, Clock.systemUTC()).issue(SUB).token();

        mockMvc.perform(get("/api/notes").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldAllowPreflightWhenOriginIsTheApp() throws Exception {
        for (String origin : List.of("https://localhost", "capacitor://localhost", "http://localhost:4200")) {
            mockMvc.perform(options("/api/notes")
                            .header(HttpHeaders.ORIGIN, origin)
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin))
                    .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
        }
    }

    @Test
    void shouldAllowPreflightWhenAppPutsOrPollsWithVersion() throws Exception {
        mockMvc.perform(options("/api/notes/1/sharing")
                        .header(HttpHeaders.ORIGIN, "https://localhost")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PUT")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://localhost"));
        mockMvc.perform(options("/api/notes/1/items")
                        .header(HttpHeaders.ORIGIN, "https://localhost")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,if-none-match"))
                .andExpect(status().isOk());
    }

    @Test
    void shouldRefusePreflightWhenOriginIsForeign() throws Exception {
        mockMvc.perform(options("/api/notes")
                        .header(HttpHeaders.ORIGIN, "https://evil.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    void shouldNameOriginAndExposeLocationWhenAppCallsWithToken() throws Exception {
        String token = tokenService.issue(SUB).token();

        mockMvc.perform(get("/api/notes")
                        .header(HttpHeaders.ORIGIN, "capacitor://localhost")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "capacitor://localhost"))
                .andExpect(header().string(
                                HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                                Matchers.containsString(HttpHeaders.LOCATION)))
                .andExpect(header().string(
                                HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, Matchers.containsString(HttpHeaders.ETAG)))
                .andExpect(header().string(
                                HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                                Matchers.containsString(HttpHeaders.RETRY_AFTER)));
    }
}
