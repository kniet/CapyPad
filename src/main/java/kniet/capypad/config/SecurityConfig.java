package kniet.capypad.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import kniet.capypad.access.AccessCheckingJwtConverter;
import kniet.capypad.access.AuthProperties;
import kniet.capypad.access.TokenService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

/**
 * Login wall: every request needs the app's bearer token ({@link TokenService}) of a person still on the allow-list
 * ({@link AccessCheckingJwtConverter}), except the login itself
 * ({@code POST /api/auth/google}), the error page and the health endpoint; anything else answers 401 with a fixed
 * problem detail. Before that a request passes the limits of {@link RequestRateFilter} and {@link RequestSizeFilter}.
 *
 * <p>No session and no cookie: the token is the only credential, sent by the app in a header a foreign page cannot
 * make the browser add. That is why CSRF protection is off: there is no ambient credential for it to guard.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    static final String LOGIN_PATH = "/api/auth/google";

    private static final String UNAUTHORIZED_BODY =
            "{\"type\":\"about:blank\",\"title\":\"Unauthorized\",\"status\":401}";

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtDecoder jwtDecoder,
            AccessCheckingJwtConverter accessCheckingJwtConverter,
            CorsProperties corsProperties,
            RateLimitProperties rateLimitProperties,
            Clock clock) {
        http.authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/error", "/actuator/health")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, LOGIN_PATH)
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.decoder(jwtDecoder).jwtAuthenticationConverter(accessCheckingJwtConverter))
                        .authenticationEntryPoint(SecurityConfig::unauthorized))
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(SecurityConfig::unauthorized))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource(corsProperties)))
                // Before the token is checked and before anything reads the body, but after CORS, so the app's WebView
                // can read the refusal. They are not beans, because Boot would register those for every request too.
                .addFilterAfter(new RequestRateFilter(rateLimitProperties, clock), CorsFilter.class)
                .addFilterAfter(new RequestSizeFilter(), RequestRateFilter.class);
        return http.build();
    }

    /** The decoder of the app's own tokens; a bean, so Boot does not configure a resource-server decoder of its own. */
    @Bean
    JwtDecoder jwtDecoder(AuthProperties authProperties, Clock clock) {
        return TokenService.decoder(authProperties, clock);
    }

    /** A fixed problem detail, the same for every request, so it cannot tell anything about the path asked for. */
    private static void unauthorized(
            HttpServletRequest request, HttpServletResponse response, AuthenticationException exception)
            throws IOException {
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        ProblemResponses.write(response, HttpServletResponse.SC_UNAUTHORIZED, UNAUTHORIZED_BODY);
    }

    /**
     * The WebView of the app is a page from another origin, so the browser asks before every call with a token. The
     * answer names only the configured origins and never allows credentials: the token travels in a header.
     */
    private static CorsConfigurationSource corsConfigurationSource(CorsProperties corsProperties) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(corsProperties.allowedOrigins());
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        configuration.setAllowedHeaders(
                List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, HttpHeaders.IF_NONE_MATCH));
        // Retry-After tells the app how long to leave the backend alone after a 429.
        configuration.setExposedHeaders(List.of(HttpHeaders.LOCATION, HttpHeaders.ETAG, HttpHeaders.RETRY_AFTER));
        configuration.setAllowCredentials(false);
        configuration.setMaxAge(Duration.ofHours(1));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
