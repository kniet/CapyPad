package kniet.capypad.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import kniet.capypad.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class UserServiceTests {

    private static final Instant FIRST_LOGIN = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant SECOND_LOGIN = Instant.parse("2026-01-02T12:30:00Z");

    @MockitoBean
    private Clock clock;

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        // Other classes sharing this context and database leave notes that reference users as their owners;
        // deleting notes first takes their items and visits along, so users can be deleted afterwards.
        jdbcTemplate.update("DELETE FROM notes");
        userRepository.deleteAll();
        when(clock.instant()).thenReturn(FIRST_LOGIN, SECOND_LOGIN);
    }

    @Test
    void shouldGrantAccessWhenRecordedEmailIsOnAllowList() {
        userService.recordLogin("sub-allowed", "Allowed@Example.com", "Allowed");

        assertThat(userService.hasAccess("sub-allowed")).isTrue();
    }

    @Test
    void shouldDenyAccessWhenRecordedEmailIsOffAllowList() {
        // Recorded while it was allowed; the test profile's list no longer holds it.
        userService.recordLogin("sub-removed", "removed@example.com", "Removed");

        assertThat(userService.hasAccess("sub-removed")).isFalse();
    }

    @Test
    void shouldDenyAccessWhenSubjectHasNoUsersRow() {
        assertThat(userService.hasAccess("sub-unknown")).isFalse();
    }

    @Test
    void shouldCreateUserWhenSubjectLogsInFirstTime() {
        userService.recordLogin("sub-first-time", " First@Example.com ", "First User");

        User user = userRepository.findByGoogleSub("sub-first-time").orElseThrow();
        assertThat(user.getEmail()).isEqualTo("first@example.com");
        assertThat(user.getDisplayName()).isEqualTo("First User");
        assertThat(user.getCreatedAt()).isEqualTo(FIRST_LOGIN);
        assertThat(user.getLastLoginAt()).isEqualTo(FIRST_LOGIN);
        assertThat(userRepository.count()).isEqualTo(1);
    }

    @Test
    void shouldUpdateEmailAndNameWhenSubjectAlreadyKnown() {
        userService.recordLogin("sub-known", "old@example.com", "Old Name");

        userService.recordLogin("sub-known", "new@example.com", "New Name");

        User user = userRepository.findByGoogleSub("sub-known").orElseThrow();
        assertThat(user.getEmail()).isEqualTo("new@example.com");
        assertThat(user.getDisplayName()).isEqualTo("New Name");
        assertThat(userRepository.count()).isEqualTo(1);
    }

    @Test
    void shouldRefreshLastLoginAtWhenSubjectLogsInAgain() {
        userService.recordLogin("sub-again", "again@example.com", "Again User");

        userService.recordLogin("sub-again", "again@example.com", "Again User");

        User user = userRepository.findByGoogleSub("sub-again").orElseThrow();
        assertThat(user.getCreatedAt()).isEqualTo(FIRST_LOGIN);
        assertThat(user.getLastLoginAt()).isEqualTo(SECOND_LOGIN);
    }

    @Test
    void shouldReturnIdWhenSubjectKnown() {
        User user = userService.recordLogin("sub-known-id", "known@example.com", "Known User");

        assertThat(userService.requireIdByGoogleSub("sub-known-id")).isEqualTo(user.getId());
    }

    @Test
    void shouldThrowWhenSubjectUnknown() {
        assertThatThrownBy(() -> userService.requireIdByGoogleSub("sub-unknown"))
                .isInstanceOf(IllegalStateException.class);
    }
}
