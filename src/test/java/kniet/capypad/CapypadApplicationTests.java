package kniet.capypad;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class CapypadApplicationTests {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void contextLoads() {}

    @Test
    void shouldApplyBaselineMigrationWhenContextStarts() {
        Integer baselineRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM databasechangelog WHERE id = '0000-baseline' AND tag = 'baseline'",
                Integer.class);

        assertThat(baselineRows).isEqualTo(1);
    }

    @Test
    void shouldApplyUsersMigrationWhenContextStarts() {
        Integer usersRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM databasechangelog WHERE id = '0001-create-users' AND author = 'capypad'",
                Integer.class);

        assertThat(usersRows).isEqualTo(1);
    }

    @Test
    void shouldApplyNotesMigrationWhenContextStarts() {
        Integer notesRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM databasechangelog WHERE id = '0002-create-notes' AND author = 'capypad'",
                Integer.class);

        assertThat(notesRows).isEqualTo(1);
    }

    @Test
    void shouldApplyItemsMigrationWhenContextStarts() {
        Integer itemsRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM databasechangelog WHERE id = '0003-create-items' AND author = 'capypad'",
                Integer.class);

        assertThat(itemsRows).isEqualTo(1);
    }
}
