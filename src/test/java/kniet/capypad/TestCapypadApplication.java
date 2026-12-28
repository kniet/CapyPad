package kniet.capypad;

import org.springframework.boot.SpringApplication;

/**
 * Entry point for {@code spring-boot:test-run}: the real application backed by a Testcontainers Postgres on
 * the fixed host port from {@link LocalContainersConfiguration}.
 * The {@code local} profile loads the Google client IDs, the token key and the allow-list from the gitignored
 * {@code application-local.properties}; without that file startup fails on the checks of {@code AuthProperties}.
 */
public class TestCapypadApplication {

    public static void main(String[] args) {
        SpringApplication.from(CapypadApplication::main)
                .with(LocalContainersConfiguration.class)
                .withAdditionalProfiles("local")
                .run(args);
    }
}
