package kniet.capypad.config;

import org.springframework.http.HttpStatus;

/**
 * A refusal the API answers with a problem detail ({@code application/problem+json}): the HTTP status, a stable
 * {@code code} the app can branch on, the input {@code field} it concerns, if any, and a Polish message for the person
 * as the {@code detail}. {@link ApiExceptionHandler} renders it.
 */
public class ApiProblemException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final HttpStatus status;
    private final String code;
    private final String field;

    private ApiProblemException(HttpStatus status, String code, String field, String detail) {
        super(detail);
        this.status = status;
        this.code = code;
        this.field = field;
    }

    /** Input the request carries is refused: 400, naming the field. */
    public static ApiProblemException invalid(String field, String code, String detail) {
        return new ApiProblemException(HttpStatus.BAD_REQUEST, code, field, detail);
    }

    /** A well-formed request the current state refuses, with no single field to blame. */
    public static ApiProblemException refused(HttpStatus status, String code, String detail) {
        return new ApiProblemException(status, code, null, detail);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    /** The name of the refused input field, or {@code null}. */
    public String getField() {
        return field;
    }
}
