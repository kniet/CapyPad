package kniet.capypad.config;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import kniet.capypad.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.web.ErrorProperties;
import org.springframework.boot.autoconfigure.web.ErrorProperties.IncludeAttribute;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Proves that no 4xx/5xx response leaks the exception, its message, a stack trace or configuration, on each of the
 * three paths an error body can take: Boot's default HTML error view, the JSON error body (for any client that does
 * not ask for HTML) and Tomcat's {@code ErrorReportValve} for requests Spring never sees.
 *
 * <p>Runs against the real Tomcat port, because MockMvc neither dispatches to {@code /error} nor passes through the
 * valve. Every case pairs the list of forbidden markers with a positive control proving the response came from the
 * intended path, so an empty or unrelated body cannot pass as "nothing leaked". No canary ever appears in a URL,
 * because the error model echoes the request path.
 */
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {
            "capypad.auth.jwt-secret=" + ErrorLeakTests.SECRET_CANARY,
            "capypad.access.allowed-emails=" + ErrorLeakTests.EMAIL_CANARY
        })
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ErrorLeakTests {

    // Base64 of more than 32 bytes, so it passes as the token key.
    static final String SECRET_CANARY = "leakCanaryJwtSecret5d1e9bLeakCanaryJwtSecret5d1e9b00";
    static final String TOKEN_CANARY = "leak-canary-token-3f7a21";
    static final String EMAIL_CANARY = "leak-canary@example.com";
    static final String MESSAGE_CANARY = "leak-canary-message-8c42f0";
    static final String CANARY_HEADER = "X-Leak-Canary";

    /** Parent of the per-servlet loggers such as {@code ...ContainerBase.[Tomcat].[localhost].[/].[dispatcherServlet]}. */
    private static final String TOMCAT_CONTAINER_LOGGER = "org.apache.catalina.core.ContainerBase";

    /**
     * Markers that must not appear anywhere in an error body, whatever the path. JSON field names carry their quotes,
     * so HTML class names such as {@code message-body} do not match.
     */
    private static final List<String> FORBIDDEN_MARKERS = List.of(
            MESSAGE_CANARY,
            LeakCanaryException.class.getSimpleName(),
            "Exception",
            "\tat ",
            "kniet.",
            "org.springframework",
            "\"trace\"",
            "\"exception\"",
            "\"message\"",
            "\"errors\"",
            "Apache Tomcat",
            SECRET_CANARY,
            TOKEN_CANARY,
            EMAIL_CANARY);

    @LocalServerPort
    private int port;

    @Autowired
    private WebProperties webProperties;

    @Autowired
    private ConfigurableEnvironment environment;

    /**
     * Tomcat logs every exception that escapes the {@code DispatcherServlet} at ERROR with its stack trace, so each
     * canary case would put a full trace into the build log and bury real failures. Levels are JVM-wide and survive
     * into later test contexts, so the logger is muted per test here and restored after the class rather than set
     * through {@code logging.level} properties.
     */
    @BeforeEach
    void muteTomcatExceptionLogging() {
        loggingSystem().setLogLevel(TOMCAT_CONTAINER_LOGGER, LogLevel.OFF);
    }

    @AfterAll
    static void restoreTomcatExceptionLogging() {
        loggingSystem().setLogLevel(TOMCAT_CONTAINER_LOGGER, null);
    }

    private static LoggingSystem loggingSystem() {
        return LoggingSystem.get(ErrorLeakTests.class.getClassLoader());
    }

    static Stream<Arguments> errorCases() {
        return Arrays.stream(Failure.values())
                .flatMap(failure -> Arrays.stream(Client.values()).map(client -> Arguments.of(failure, client)));
    }

    @ParameterizedTest(name = "{0} with {1}")
    @MethodSource("errorCases")
    void shouldReturnOnlyFixedErrorContentWhenRequestFailsThroughSpring(Failure failure, Client client)
            throws Exception {
        String label = failure + " with " + client;
        HttpResponse<String> response = send(failure, client);

        // The leak check runs first so that a leaking body is reported as a leak; the positive control below
        // still rejects an empty or foreign body that would pass it trivially.
        assertNoLeak(label, response.body());
        assertNoVersionedServerHeader(label, response.headers().allValues(HttpHeaders.SERVER));
        assertThat(response.statusCode()).as("%s: status", label).isEqualTo(failure.status);
        String contentType = response.headers()
                .firstValue(HttpHeaders.CONTENT_TYPE)
                .orElseThrow(() -> new AssertionError(label + ": error response has no Content-Type"));
        MediaType mediaType = MediaType.parseMediaType(contentType);
        if (client == Client.HTML && !failure.alwaysJson()) {
            // Positive control: Boot's default HTML error view rendered, not an empty or foreign body.
            assertThat(mediaType.isCompatibleWith(MediaType.TEXT_HTML))
                    .as("%s: Content-Type %s is HTML", label, contentType)
                    .isTrue();
            assertThat(response.body()).as("%s: error view", label).contains("status=" + failure.status);
        } else {
            // Positive control: a JSON error body, BasicErrorController's or the login wall's problem detail.
            assertThat("json".equals(mediaType.getSubtype()) || "json".equals(mediaType.getSubtypeSuffix()))
                    .as("%s: Content-Type %s is JSON", label, contentType)
                    .isTrue();
            assertThat(response.body()).as("%s: JSON error body", label).contains("\"status\":" + failure.status);
        }
    }

    @Test
    void shouldReturnBareTomcatReportWhenRequestIsRejectedBeforeSpring() throws Exception {
        // "/%" is an invalid percent-encoding, rejected by Tomcat's CoyoteAdapter before any filter runs, so the
        // body comes from ErrorReportValve. HttpClient refuses such a URI, hence the raw socket.
        String response = sendRaw("GET /% HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n");

        int separator = response.indexOf("\r\n\r\n");
        assertThat(separator).as("response has a header block").isPositive();
        String head = response.substring(0, separator);
        String body = response.substring(separator + 4);

        assertThat(head).startsWith("HTTP/1.1 400");
        assertThat(body).contains("HTTP Status 400");
        assertNoLeak("Tomcat ErrorReportValve", body);
        List<String> serverHeaders = head.lines()
                .filter(line -> line.toLowerCase(Locale.ROOT).startsWith("server:"))
                .map(line -> line.substring("server:".length()).trim())
                .toList();
        assertNoVersionedServerHeader("Tomcat ErrorReportValve", serverHeaders);
    }

    @Test
    void shouldKeepErrorDetailsExcludedWhenContextStarts() {
        ErrorProperties error = webProperties.getError();
        String reason = "anything but NEVER/false adds fields to the JSON error body or makes Spring Boot install"
                + " Tomcat's default ErrorReportValve with its version and message, neither of which the HTML"
                + " error page would show";

        assertThat(error.getIncludeStacktrace()).as(reason).isEqualTo(IncludeAttribute.NEVER);
        assertThat(error.getIncludeMessage()).as(reason).isEqualTo(IncludeAttribute.NEVER);
        assertThat(error.getIncludeBindingErrors()).as(reason).isEqualTo(IncludeAttribute.NEVER);
        assertThat(error.isIncludeException()).as(reason).isFalse();

        // server.error.include-* is the name retired in Spring Boot 4: setting it would give a false sense of
        // configuration, so any such key is a mistake.
        List<String> retiredKeys = new ArrayList<>();
        for (PropertySource<?> source : environment.getPropertySources()) {
            if (source instanceof EnumerablePropertySource<?> enumerable) {
                for (String name : enumerable.getPropertyNames()) {
                    String normalized = name.toLowerCase(Locale.ROOT).replace('_', '.');
                    if (normalized.startsWith("server.error.include")) {
                        retiredKeys.add(source.getName() + ": " + name);
                    }
                }
            }
        }
        assertThat(retiredKeys)
                .as("retired server.error.include-* keys; use spring.web.error.include-*")
                .isEmpty();
    }

    private static void assertNoLeak(String label, String body) {
        List<String> found = FORBIDDEN_MARKERS.stream().filter(body::contains).toList();
        assertThat(found)
                .as("%s: forbidden markers in error body:%n%s", label, body)
                .isEmpty();
    }

    private static void assertNoVersionedServerHeader(String label, List<String> serverHeaders) {
        assertThat(serverHeaders)
                .as("%s: Server header must not reveal a version", label)
                .noneMatch(value -> value.matches(".*\\d.*"));
    }

    private HttpResponse<String> send(Failure failure, Client client) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + failure.path))
                .header(HttpHeaders.ACCEPT, client.accept)
                .method(failure.method, HttpRequest.BodyPublishers.noBody());
        if (failure.canary) {
            builder.header(CANARY_HEADER, "on");
        }
        if (failure == Failure.BAD_TOKEN_401) {
            builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_CANARY);
        }
        try (HttpClient httpClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .build()) {
            return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }
    }

    private String sendRaw(String request) throws Exception {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 5_000);
            socket.setSoTimeout(10_000);
            OutputStream out = socket.getOutputStream();
            out.write(request.getBytes(StandardCharsets.US_ASCII));
            out.flush();
            InputStream in = socket.getInputStream();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** The error paths an anonymous client reaches through Spring, each with its expected status. */
    enum Failure {
        /** The canary exception, thrown past every handler exception resolver. */
        CANARY_500("GET", "/error", 500, true),
        /** With {@code NEVER}, the {@code ON_PARAM} switches must not turn any detail on. */
        CANARY_500_WITH_INCLUDE_PARAMS("GET", "/error?trace=true&message=true&errors=true", 500, true),
        /** The login wall, which answers with a fixed problem detail of its own whatever the client accepts. */
        UNAUTHORIZED_401("GET", "/api/notes", 401, false),
        /** A bearer token that is not one of ours, which must not be echoed back. */
        BAD_TOKEN_401("GET", "/api/notes", 401, false),
        /**
         * An encoded percent: Tomcat decodes it without complaint, while {@code StrictHttpFirewall} rejects the raw
         * URI and {@code HttpStatusRequestRejectedHandler} sends 400 through the {@code /error} dispatch.
         */
        FIREWALL_400("GET", "/api%25", 400, false);

        final String method;
        final String path;
        final int status;
        final boolean canary;

        Failure(String method, String path, int status, boolean canary) {
            this.method = method;
            this.path = path;
            this.status = status;
            this.canary = canary;
        }

        /** Whether the answer is JSON for every client, not only for one that accepts it. */
        boolean alwaysJson() {
            return this == UNAUTHORIZED_401 || this == BAD_TOKEN_401;
        }
    }

    /** The {@code Accept} variants real clients send. */
    enum Client {
        HTML(MediaType.TEXT_HTML_VALUE),
        JSON(MediaType.APPLICATION_JSON_VALUE),
        ANY(MediaType.ALL_VALUE);

        final String accept;

        Client(String accept) {
            this.accept = accept;
        }

        @Override
        public String toString() {
            return "Accept " + accept;
        }
    }

    /** Thrown by the canary interceptor; its name and message are what must never reach a client. */
    static final class LeakCanaryException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        LeakCanaryException(String message) {
            super(message);
        }
    }

    /**
     * Throws {@link LeakCanaryException} on a request for {@code /error} when the canary header is present. It is the
     * one public path that reaches the {@code DispatcherServlet} anonymously; the exception passes every
     * {@code HandlerExceptionResolver}, a future {@code @ControllerAdvice} included, before the {@code /error}
     * dispatch. Only the original request throws, never that error dispatch, which carries the same header and must
     * render the error body. No controller mapping is added, so {@link RouteCatalog} and the sweeps stay unchanged.
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class LeakCanaryConfiguration {

        @Bean
        WebMvcConfigurer leakCanaryInterceptor() {
            return new WebMvcConfigurer() {
                @Override
                public void addInterceptors(InterceptorRegistry registry) {
                    registry.addInterceptor(new HandlerInterceptor() {
                                @Override
                                public boolean preHandle(
                                        HttpServletRequest request, HttpServletResponse response, Object handler) {
                                    if (request.getDispatcherType() == DispatcherType.REQUEST
                                            && request.getHeader(CANARY_HEADER) != null) {
                                        throw new LeakCanaryException(MESSAGE_CANARY);
                                    }
                                    return true;
                                }
                            })
                            .addPathPatterns("/error");
                }
            };
        }
    }
}
