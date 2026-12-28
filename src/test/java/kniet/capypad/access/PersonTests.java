package kniet.capypad.access;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class PersonTests {

    @Test
    void shouldUseDisplayNameWhenPresent() {
        assertThat(Person.nameOf(user("Anna Nowak"))).isEqualTo("Anna Nowak");
    }

    @Test
    void shouldFallBackToEmailWhenNameMissingOrBlank() {
        assertThat(Person.nameOf(user(null))).isEqualTo("anna@example.com");
        assertThat(Person.nameOf(user("  "))).isEqualTo("anna@example.com");
        assertThat(Person.nameOf(user("  "))).isEqualTo("anna@example.com");
    }

    private static User user(String displayName) {
        return new User("sub-anna", "anna@example.com", displayName, Instant.EPOCH);
    }
}
