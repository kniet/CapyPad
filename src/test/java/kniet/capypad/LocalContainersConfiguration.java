package kniet.capypad;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import org.springframework.boot.devtools.restart.RestartScope;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Postgres container for local runs through {@link TestCapypadApplication}, bound to a fixed host port so a
 * database client can connect to it. The test suite keeps {@link TestcontainersConfiguration} with random
 * ports, so tests do not collide with a running local app.
 */
@TestConfiguration(proxyBeanMethods = false)
class LocalContainersConfiguration {

    /** Not 5432, to stay clear of a locally installed Postgres. */
    private static final int LOCAL_DB_PORT = 15432;

    private static final int POSTGRES_PORT = 5432;

    @Bean
    @ServiceConnection
    @RestartScope
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(TestcontainersConfiguration.POSTGRES_IMAGE)
                .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig()
                        .withPortBindings(new PortBinding(
                                Ports.Binding.bindPort(LOCAL_DB_PORT), new ExposedPort(POSTGRES_PORT))));
    }
}
