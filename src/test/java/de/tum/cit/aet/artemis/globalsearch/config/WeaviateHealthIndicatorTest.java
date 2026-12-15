package de.tum.cit.aet.artemis.globalsearch.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;
import io.weaviate.client6.v1.api.InstanceMetadata;
import io.weaviate.client6.v1.api.WeaviateClient;

/**
 * Unit tests for {@link WeaviateHealthIndicator}.
 */
@ExtendWith(MockitoExtension.class)
class WeaviateHealthIndicatorTest {

    private static final String EXPECTED_ADDRESS = "http://localhost:8001";

    @Mock
    private WeaviateClient client;

    private WeaviateHealthIndicator healthIndicator;

    @BeforeEach
    void setUp() {
        WeaviateConfigurationProperties properties = new WeaviateConfigurationProperties(true, "localhost", 8001, 50051, "http", "Artemis_", "none", null, null, null);
        healthIndicator = new WeaviateHealthIndicator(client, properties);
    }

    @Test
    void healthUp_whenWeaviateReportsReady() throws Exception {
        when(client.isReady()).thenReturn(true);

        Health health = healthIndicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry(HealthDetails.URL, EXPECTED_ADDRESS).containsEntry(HealthDetails.PRODUCT, "Weaviate");
    }

    @Test
    void healthUp_reportsTheVersionOfTheInstance() throws Exception {
        when(client.isReady()).thenReturn(true);
        when(client.meta()).thenReturn(new InstanceMetadata("node1", " 1.33.4 ", Map.of(), null));

        Health health = healthIndicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry(HealthDetails.VERSION, "1.33.4");
    }

    @Test
    void healthUp_withoutVersion_whenTheInstanceReportsNone() throws Exception {
        when(client.isReady()).thenReturn(true);
        when(client.meta()).thenReturn(new InstanceMetadata("node1", " ", Map.of(), null));

        Health health = healthIndicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).doesNotContainKey(HealthDetails.VERSION);
    }

    @Test
    void healthUp_withoutVersion_whenReadingTheMetadataFails() throws Exception {
        when(client.isReady()).thenReturn(true);
        when(client.meta()).thenThrow(new IOException("meta endpoint not reachable"));

        Health health = healthIndicator.health();

        // The instance answered the readiness check, so a missing version must not degrade it
        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).doesNotContainKey(HealthDetails.VERSION).doesNotContainKey("error");
    }

    @Test
    void healthUp_withoutVersion_whenTheMetadataIsTooSlow() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        when(client.isReady()).thenReturn(true);
        when(client.meta()).thenAnswer(_ -> {
            release.await(30, TimeUnit.SECONDS);
            return new InstanceMetadata("node1", "1.33.4", Map.of(), null);
        });
        var indicator = new WeaviateHealthIndicator(client, new WeaviateConfigurationProperties(true, "localhost", 8001, 50051, "http", "Artemis_", "none", null, null, null),
                Duration.ofMillis(100));

        Health health;
        try {
            health = indicator.health();
        }
        finally {
            release.countDown();
        }

        // A ready instance stays UP, only the version is missing
        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).doesNotContainKey(HealthDetails.VERSION).doesNotContainKey("error");
    }

    @Test
    void healthDegraded_whenWeaviateReportsNotReady() throws Exception {
        when(client.isReady()).thenReturn(false);

        Health health = healthIndicator.health();

        verify(client, never()).meta();

        assertThat(health.getStatus()).isEqualTo(ConnectorHealth.DEGRADED);
        assertThat(health.getDetails()).containsEntry(HealthDetails.URL, EXPECTED_ADDRESS).containsEntry(HealthDetails.PRODUCT, "Weaviate");
        assertThat(health.getDetails()).containsEntry("ready", false);
    }

    @Test
    void healthDegraded_whenIsReadyThrows() throws Exception {
        when(client.isReady()).thenThrow(new RuntimeException("Connection refused"));

        Health health = healthIndicator.health();

        assertThat(health.getStatus()).isEqualTo(ConnectorHealth.DEGRADED);
        assertThat(health.getDetails()).containsEntry(HealthDetails.URL, EXPECTED_ADDRESS).containsEntry(HealthDetails.PRODUCT, "Weaviate");
        assertThat(health.getDetails()).containsKey("error");
    }
}
