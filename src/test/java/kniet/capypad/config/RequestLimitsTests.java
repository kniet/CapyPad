package kniet.capypad.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.concurrent.atomic.AtomicInteger;
import kniet.capypad.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;

/**
 * The limits of size and rate over the real Tomcat port, without a login, as a stranger meets them. MockMvc knows
 * neither chunked bodies nor the valve that takes the client's address from the proxy's header.
 */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {"capypad.rate-limit.login-per-minute=3", "capypad.rate-limit.general-per-minute=5"})
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class RequestLimitsTests {

    private static final String APP_ORIGIN = "https://localhost";
    private static final byte[] TOO_LARGE = new byte[RequestSizeFilter.MAX_BODY_BYTES + 1];

    /** Every test takes addresses of its own, because the counters live as long as the context. */
    private static final AtomicInteger ADDRESSES = new AtomicInteger();

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @AfterEach
    void closeClient() {
        client.close();
    }

    @Test
    void shouldAnswerTooLargeWhenDeclaredBodyIsOverLimitBeforeLogin() throws Exception {
        assertTooLarge(login(newAddress(), BodyPublishers.ofByteArray(TOO_LARGE)));
    }

    @Test
    void shouldAnswerTooLargeWhenChunkedBodyIsOverLimitBeforeLogin() throws Exception {
        assertTooLarge(login(newAddress(), chunked(TOO_LARGE)));
    }

    @Test
    void shouldAnswerTooLargeInsteadOfUnauthorizedWhenRouteNeedsLogin() throws Exception {
        assertTooLarge(send(request("/api/notes", newAddress()).POST(chunked(TOO_LARGE))));
    }

    @Test
    void shouldReachControllerWhenChunkedBodyIsWithinLimit() throws Exception {
        HttpResponse<String> response = login(newAddress(), chunked("{\"idToken\":\" \"}".getBytes()));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("ID_TOKEN_REQUIRED");
    }

    @Test
    void shouldRefuseBeforeControllerWhenJsonIsNestedTooDeep() throws Exception {
        String nested = "{\"idToken\":\" \",\"other\":" + "[".repeat(40) + "]".repeat(40) + "}";

        HttpResponse<String> response = login(newAddress(), BodyPublishers.ofString(nested));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).doesNotContain("ID_TOKEN_REQUIRED");
    }

    @Test
    void shouldAnswerTooManyWithoutAffectingOtherAddressWhenLoginsAreOverLimit() throws Exception {
        String address = newAddress();
        for (int i = 0; i < 3; i++) {
            assertThat(login(address, BodyPublishers.ofString("{}")).statusCode())
                    .isEqualTo(400);
        }

        assertTooMany(login(address, BodyPublishers.ofString("{}")));
        assertThat(login(newAddress(), BodyPublishers.ofString("{}")).statusCode())
                .isEqualTo(400);
        assertThat(send(request("/api/notes", address)).statusCode()).isEqualTo(401);
    }

    @Test
    void shouldAnswerTooManyWithoutAffectingOtherAddressWhenOtherRequestsAreOverLimit() throws Exception {
        String address = newAddress();
        for (int i = 0; i < 5; i++) {
            assertThat(send(request("/api/notes", address)).statusCode()).isEqualTo(401);
        }

        assertTooMany(send(request("/api/notes", address)));
        assertThat(send(request("/api/notes", newAddress())).statusCode()).isEqualTo(401);
    }

    @Test
    void shouldIgnoreForwardedForWhenProxySendsRealAddress() throws Exception {
        String address = newAddress();
        for (int i = 0; i < 5; i++) {
            send(request("/api/notes", address).header("X-Forwarded-For", newAddress()));
        }

        assertTooMany(send(request("/api/notes", address).header("X-Forwarded-For", newAddress())));
    }

    @Test
    void shouldLogAddressOfProxyHeaderWhenLoginIsRefused(CapturedOutput output) throws Exception {
        String address = newAddress();

        login(address, BodyPublishers.ofString("{}"));
        login(address, BodyPublishers.ofString("{\"idToken\":\"not-a-token\"}"));

        assertThat(output)
                .contains("Login refused (ID_TOKEN_REQUIRED) from " + address)
                .contains("Login refused (ID_TOKEN_INVALID) from " + address)
                .doesNotContain("not-a-token");
    }

    @Test
    void shouldLogAddressOnceWhenItKeepsGoingOverLimit(CapturedOutput output) throws Exception {
        String address = newAddress();
        for (int i = 0; i < 10; i++) {
            send(request("/api/notes", address));
        }

        assertThat(output.toString()).containsOnlyOnce("Rate limit exceeded (general) by " + address);
    }

    private static void assertTooLarge(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(413);
        assertProblem(response, "REQUEST_TOO_LARGE");
    }

    private static void assertTooMany(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(429);
        assertThat(response.headers().firstValueAsLong(HttpHeaders.RETRY_AFTER).orElse(0))
                .isBetween(1L, 60L);
        // The filter answers before the login wall, but after CORS: the app may read how long to wait.
        assertThat(response.headers().firstValue(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS))
                .hasValueSatisfying(exposed -> assertThat(exposed).contains(HttpHeaders.RETRY_AFTER));
        assertProblem(response, "TOO_MANY_REQUESTS");
    }

    /** A problem detail the app's WebView, a page of another origin, may read. */
    private static void assertProblem(HttpResponse<String> response, String code) {
        assertThat(response.headers().firstValue(HttpHeaders.CONTENT_TYPE))
                .hasValueSatisfying(type -> assertThat(type).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE));
        assertThat(response.headers().firstValue(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
                .contains(APP_ORIGIN);
        assertThat(response.body())
                .contains("\"status\":" + response.statusCode(), "\"code\":\"" + code + "\"", "\"detail\":");
    }

    private HttpResponse<String> login(String address, BodyPublisher body) throws Exception {
        return send(request(SecurityConfig.LOGIN_PATH, address).POST(body));
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return client.send(request.build(), BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path, String address) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .version(HttpClient.Version.HTTP_1_1)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .header(HttpHeaders.ORIGIN, APP_ORIGIN)
                .header("X-Real-IP", address);
    }

    /** A body of unknown length, which the client sends chunked. */
    private static BodyPublisher chunked(byte[] body) {
        return BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body));
    }

    private static String newAddress() {
        return "198.51.100." + ADDRESSES.incrementAndGet();
    }
}
