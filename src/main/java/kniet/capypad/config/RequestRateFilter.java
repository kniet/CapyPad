package kniet.capypad.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses a client address that sends too many requests with 429 and {@code Retry-After}: a strict limit for the login,
 * a generous one for everything else ({@link RateLimitProperties}).
 *
 * <p>The address is {@link HttpServletRequest#getRemoteAddr()}, which Tomcat takes from the {@code X-Real-IP} header of
 * the proxy ({@code server.tomcat.remoteip.remote-ip-header}), or from the connection when there is none. The header
 * can be trusted ONLY because the port is published on 127.0.0.1 alone ({@code compose.yaml}), so every request comes
 * through nginx on the host, which overwrites whatever the client sent. Publishing the port more widely would let
 * anyone choose their address and so escape the limits.
 */
class RequestRateFilter extends OncePerRequestFilter {

    static final int MAX_CLIENTS = 10_000;

    static final String TOO_MANY_BODY = "{\"type\":\"about:blank\",\"title\":\"Too Many Requests\",\"status\":429,"
            + "\"detail\":\"Zbyt wiele prób. Odczekaj chwilę i spróbuj ponownie.\",\"code\":\"TOO_MANY_REQUESTS\"}";

    /** The matcher the login wall uses too, so no spelling of the login path gets the generous limit. */
    private final RequestMatcher login =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, SecurityConfig.LOGIN_PATH);

    private final ClientRateLimiter loginLimiter;
    private final ClientRateLimiter generalLimiter;
    private final RateLimitLog log;

    RequestRateFilter(RateLimitProperties properties, Clock clock) {
        this.loginLimiter = new ClientRateLimiter(properties.loginPerMinute(), MAX_CLIENTS, clock);
        this.generalLimiter = new ClientRateLimiter(properties.generalPerMinute(), MAX_CLIENTS, clock);
        this.log = new RateLimitLog(clock);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean loggingIn = login.matches(request);
        ClientRateLimiter limiter = loggingIn ? loginLimiter : generalLimiter;
        long secondsToWait = limiter.secondsToWait(request.getRemoteAddr());
        if (secondsToWait > 0) {
            log.refused(loggingIn ? "login" : "general", request.getRemoteAddr());
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(secondsToWait));
            ProblemResponses.write(response, HttpStatus.TOO_MANY_REQUESTS.value(), TOO_MANY_BODY);
            return;
        }
        chain.doFilter(request, response);
    }
}
