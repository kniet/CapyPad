package kniet.capypad.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import kniet.capypad.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.actuate.endpoint.HealthEndpointGroups;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;

/**
 * Pins the two premises the deploy gate relies on: the primary {@code /actuator/health} status includes the
 * database, and any DOWN component turns the endpoint into a bare HTTP 503, so {@code curl -f} in the container
 * healthcheck and the grep in the host step both fail. Runs against the real Tomcat port because the status
 * code mapping is what the pipeline sees.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class HealthGateTests {

    @LocalServerPort
    private int port;

    @Autowired
    private HealthContributorRegistry registry;

    @Autowired
    private HealthEndpointGroups groups;

    @Autowired
    private SwitchableHealthIndicator gateProbe;

    @Test
    void shouldIncludeDatabaseInPrimaryHealthGroupWhenContextStarts() {
        assertThat(registry.getContributor("db")).isNotNull();
        assertThat(groups.getPrimary().isMember("db")).isTrue();
    }

    @Test
    void shouldReturnBare503WhenAnyHealthComponentIsDown() throws Exception {
        // A component other than db goes DOWN: this proves aggregation into the primary status, which is
        // what makes db DOWN fail the gate, without touching the Postgres container.
        HttpResponse<String> baseline = getHealth();
        assertThat(baseline.statusCode()).isEqualTo(200);

        gateProbe.setUp(false);
        try {
            HttpResponse<String> response = getHealth();

            assertThat(response.statusCode()).isEqualTo(503);
            assertThat(response.body())
                    .contains("\"status\":\"DOWN\"")
                    .doesNotContain("components")
                    .doesNotContain("db")
                    .doesNotContain("gateProbe");
        } finally {
            gateProbe.setUp(true);
        }
    }

    private HttpResponse<String> getHealth() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/actuator/health"))
                .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .GET()
                .build();
        try (HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .build()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }
    }

    /** Health indicator whose status the test flips; UP by default so the context starts healthy. */
    static final class SwitchableHealthIndicator implements HealthIndicator {

        private volatile boolean up = true;

        void setUp(boolean up) {
            this.up = up;
        }

        @Override
        public Health health() {
            return up ? Health.up().build() : Health.down().build();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class GateProbeConfiguration {

        @Bean
        SwitchableHealthIndicator gateProbeHealthIndicator() {
            return new SwitchableHealthIndicator();
        }
    }
}
