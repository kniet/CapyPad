package kniet.capypad.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestRateFilterTests {

    private static final String CLIENT = "192.0.2.1";

    private final RequestRateFilter filter = new RequestRateFilter(
            new RateLimitProperties(2, 4), Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));

    @Test
    void shouldAnswerProblemWithRetryAfterWhenLoginsAreOverLimit() throws Exception {
        send("POST", SecurityConfig.LOGIN_PATH, CLIENT);
        send("POST", SecurityConfig.LOGIN_PATH, CLIENT);

        MockHttpServletResponse response = send("POST", SecurityConfig.LOGIN_PATH, CLIENT);

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("30");
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getContentAsString()).contains("\"code\":\"TOO_MANY_REQUESTS\"");
    }

    @Test
    void shouldLimitLoginWhenPathIsPercentEncoded() throws Exception {
        send("POST", SecurityConfig.LOGIN_PATH, CLIENT);
        send("POST", "/api/auth/%67oogle", CLIENT);

        assertThat(send("POST", "/api/%61uth/google", CLIENT).getStatus()).isEqualTo(429);
    }

    @Test
    void shouldCountLoginsAndOtherRequestsSeparatelyWhenClientIsTheSame() throws Exception {
        for (int i = 0; i < 4; i++) {
            assertThat(send("GET", "/api/notes", CLIENT).getStatus()).isEqualTo(200);
        }
        assertThat(send("GET", "/api/notes", CLIENT).getStatus()).isEqualTo(429);

        assertThat(send("POST", SecurityConfig.LOGIN_PATH, CLIENT).getStatus()).isEqualTo(200);
    }

    @Test
    void shouldNotAffectOthersWhenOneAddressIsOverLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            send("POST", SecurityConfig.LOGIN_PATH, CLIENT);
        }

        assertThat(send("POST", SecurityConfig.LOGIN_PATH, "192.0.2.2").getStatus())
                .isEqualTo(200);
    }

    private MockHttpServletResponse send(String method, String path, String address) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setRemoteAddr(address);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
