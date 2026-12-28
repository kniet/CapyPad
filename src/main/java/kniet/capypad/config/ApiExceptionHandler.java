package kniet.capypad.config;

import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Renders {@link ApiProblemException} as a problem detail. The exceptions of Spring MVC itself, such as a
 * {@code ResponseStatusException} or an unreadable body, are rendered by Boot's own handler, switched on by
 * {@code spring.mvc.problemdetails.enabled}.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(ApiProblemException.class)
    public ResponseEntity<ProblemDetail> handleApiProblem(ApiProblemException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(exception.getStatus(), exception.getMessage());
        problem.setProperty("code", exception.getCode());
        if (exception.getField() != null) {
            problem.setProperty("field", exception.getField());
        }
        return ResponseEntity.status(exception.getStatus()).body(problem);
    }
}
