package kniet.capypad.config;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;

/**
 * Writes the refusals of the security filter chain, which come before Spring MVC and so before
 * {@link ApiExceptionHandler}, in the same format as the other errors of the API.
 */
final class ProblemResponses {

    private ProblemResponses() {}

    /** Answers with {@code body}, a fixed JSON problem detail that carries the same {@code status}. */
    static void write(HttpServletResponse response, int status, String body) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(body);
    }
}
