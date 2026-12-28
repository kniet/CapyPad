package kniet.capypad.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import kniet.capypad.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The whole login through {@code POST /api/auth/google}: the real security filter chain, controller, allow-list,
 * database and token, then the token on the API. Only Google is faked: its signing key, through a
 * {@link GoogleIdTokenVerifier} that checks {@link GoogleIdTokens}' key instead of fetching Google's. The checks of
 * issuer, audience and expiry are the real ones.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class LoginFlowTests {

    private static final GoogleIdTokens GOOGLE = new GoogleIdTokens();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TestBean
    private GoogleIdTokenVerifier googleIdTokenVerifier;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    static GoogleIdTokenVerifier googleIdTokenVerifier() {
        // The client ID of the test profile, as the real verifier would get it from AuthProperties.
        return GOOGLE.verifier(List.of(GoogleIdTokens.CLIENT_ID));
    }

    @BeforeEach
    void cleanDatabase() {
        // Memberships reference users without a cascade; deleting notes first removes them too.
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    void shouldIssueTokenThatOpensApiWhenEmailAllowedAndVerified() throws Exception {
        MockHttpServletResponse response = login(GoogleIdTokens.claims("sub-allowed", "allowed@example.com", true))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andReturn()
                .getResponse();

        JsonNode body = JSON.readTree(response.getContentAsString());
        String token = body.get("token").asString();
        Instant expiresAt = Instant.parse(body.get("expiresAt").asString());
        assertThat(expiresAt)
                .isBetween(
                        Instant.now().plus(Duration.ofDays(29)), Instant.now().plus(Duration.ofDays(31)));
        assertThat(jdbcTemplate.queryForList("SELECT google_sub FROM users", String.class))
                .containsExactly("sub-allowed");
        mockMvc.perform(get("/api/notes").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test
    void shouldNotAcceptGoogleIdTokenAsBearerWhenSentToApi() throws Exception {
        String idToken = GOOGLE.sign(GoogleIdTokens.claims("sub-allowed", "allowed@example.com", true));
        login(GoogleIdTokens.claims("sub-allowed", "allowed@example.com", true)).andExpect(status().isOk());

        mockMvc.perform(get("/api/notes").header(HttpHeaders.AUTHORIZATION, "Bearer " + idToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRefreshProfileWithoutSecondRowWhenSameAccountLogsInAgain() throws Exception {
        login(GoogleIdTokens.claims("sub-allowed", "allowed@example.com", true)).andExpect(status().isOk());
        Map<String, Object> again = GoogleIdTokens.claims("sub-allowed", "Allowed@Example.com", true);
        again.put("name", "New Name");

        login(again).andExpect(status().isOk());

        assertThat(jdbcTemplate.queryForList("SELECT display_name FROM users", String.class))
                .containsExactly("New Name");
    }

    @Test
    void shouldAuthenticateWhenAllowedEmailDiffersInCase() throws Exception {
        login(GoogleIdTokens.claims("sub-upper", "ALLOWED@example.com", true)).andExpect(status().isOk());

        assertThat(jdbcTemplate.queryForList("SELECT email FROM users", String.class))
                .containsExactly("allowed@example.com");
    }

    @Test
    void shouldRefuseWithoutRecordingUserWhenEmailNotAllowed() throws Exception {
        assertAccessDenied(GoogleIdTokens.claims("sub-stranger", "stranger@example.com", true));
    }

    @Test
    void shouldRefuseWithoutRecordingUserWhenAllowedEmailNotVerified() throws Exception {
        assertAccessDenied(GoogleIdTokens.claims("sub-unverified", "allowed@example.com", false));
    }

    @Test
    void shouldRefuseWithoutRecordingUserWhenEmailOnlyStartsWithAllowedAddress() throws Exception {
        assertAccessDenied(GoogleIdTokens.claims("sub-suffix", "allowed@example.com.evil.test", true));
    }

    @Test
    void shouldRefuseWithoutRecordingUserWhenEmailClaimMissing() throws Exception {
        assertAccessDenied(GoogleIdTokens.claims("sub-no-email", null, true));
    }

    @Test
    void shouldAnswerUnauthorizedWithoutRecordingUserWhenTokenIsForAnotherClient() throws Exception {
        Map<String, Object> claims = GoogleIdTokens.claims("sub-allowed", "allowed@example.com", true);
        claims.put("aud", "client-of-another-app");

        assertInvalidIdToken(GOOGLE.sign(claims));
    }

    @Test
    void shouldAnswerUnauthorizedWithoutRecordingUserWhenTokenIsSignedByAnotherKey() throws Exception {
        assertInvalidIdToken(
                new GoogleIdTokens().sign(GoogleIdTokens.claims("sub-allowed", "allowed@example.com", true)));
    }

    @Test
    void shouldAnswerUnauthorizedWithoutRecordingUserWhenTokenHasExpired() throws Exception {
        Map<String, Object> claims = GoogleIdTokens.claims("sub-allowed", "allowed@example.com", true);
        claims.put("iat", Instant.now().minusSeconds(7200));
        claims.put("exp", Instant.now().minusSeconds(3600));

        assertInvalidIdToken(GOOGLE.sign(claims));
    }

    @Test
    void shouldLogAddressWithoutTokenWhenLoginIsRefused(CapturedOutput output) throws Exception {
        String idToken = GOOGLE.sign(GoogleIdTokens.claims("sub-stranger", "stranger@example.com", true));

        mockMvc.perform(post("/api/auth/google")
                        .with(request -> {
                            request.setRemoteAddr("192.0.2.7\r\nLogin succeeded for eve");
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("idToken", idToken))))
                .andExpect(status().isForbidden());

        assertThat(output)
                .contains("Login refused (ACCESS_DENIED) from 192.0.2.7??")
                .doesNotContain("Login succeeded for eve")
                .doesNotContain(idToken);
    }

    @Test
    void shouldAnswerBadRequestWhenIdTokenIsMissingOrBlank() throws Exception {
        for (String body : List.of("{}", "{\"idToken\":\"  \"}")) {
            send(body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ID_TOKEN_REQUIRED"))
                    .andExpect(jsonPath("$.field").value("idToken"))
                    .andExpect(jsonPath("$.detail").value(AuthController.ID_TOKEN_REQUIRED_MESSAGE));
        }
    }

    @Test
    void shouldAnswerBadRequestWhenBodyIsMissing() throws Exception {
        mockMvc.perform(post("/api/auth/google")).andExpect(status().isBadRequest());
    }

    private void assertAccessDenied(Map<String, Object> claims) throws Exception {
        login(claims)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.detail").value(AuthController.ACCESS_DENIED_MESSAGE))
                .andExpect(jsonPath("$.token").doesNotExist());
        assertNoUsers();
    }

    private void assertInvalidIdToken(String idToken) throws Exception {
        send(JSON.writeValueAsString(Map.of("idToken", idToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ID_TOKEN_INVALID"))
                .andExpect(jsonPath("$.detail").value(AuthController.ID_TOKEN_INVALID_MESSAGE));
        assertNoUsers();
    }

    private void assertNoUsers() {
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM users", Long.class))
                .isZero();
    }

    private ResultActions login(Map<String, Object> claims) throws Exception {
        return send(JSON.writeValueAsString(Map.of("idToken", GOOGLE.sign(claims))));
    }

    private ResultActions send(String body) throws Exception {
        return mockMvc.perform(
                post("/api/auth/google").contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
