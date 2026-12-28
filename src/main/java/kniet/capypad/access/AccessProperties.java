package kniet.capypad.access;

import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The e-mail addresses allowed to log in, compared case-insensitively and without surrounding whitespace.
 * Startup fails when the list is empty or still holds the literal {@code ${CAPYPAD_ALLOWED_EMAILS}}
 * placeholder, which the binder passes through as a one-element list when the variable is unset.
 */
@ConfigurationProperties("capypad.access")
public record AccessProperties(List<String> allowedEmails) {

    public AccessProperties {
        List<String> normalized = allowedEmails == null
                ? List.of()
                : allowedEmails.stream()
                        .map(AccessProperties::normalize)
                        .filter(email -> !email.isEmpty())
                        .toList();
        if (normalized.isEmpty()) {
            throw new IllegalStateException(
                    "capypad.access.allowed-emails is empty; set CAPYPAD_ALLOWED_EMAILS to at least one address");
        }
        if (normalized.stream().anyMatch(email -> email.startsWith("${"))) {
            throw new IllegalStateException("CAPYPAD_ALLOWED_EMAILS is not set; nobody would be able to log in");
        }
        allowedEmails = List.copyOf(normalized);
    }

    /** Whether the given address is on the list; {@code null} is never allowed. */
    public boolean isAllowed(String email) {
        return email != null && allowedEmails.contains(normalize(email));
    }

    /** Trims and lower-cases an address the same way the list is normalized; {@code null} becomes empty. */
    static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}
