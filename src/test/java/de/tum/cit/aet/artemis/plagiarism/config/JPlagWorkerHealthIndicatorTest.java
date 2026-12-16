package de.tum.cit.aet.artemis.plagiarism.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import de.tum.cit.aet.artemis.core.dto.health.HealthMetricDTO;
import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;
import de.tum.cit.aet.jplag.JplagClient;

class JPlagWorkerHealthIndicatorTest {

    private final JplagClient client = mock(JplagClient.class);

    private final JPlagWorkerHealthIndicator indicator = new JPlagWorkerHealthIndicator(client);

    @Test
    void isUpAndShowsTheNumberOfLiveWorkers() {
        when(client.liveWorkers()).thenReturn(OptionalInt.of(2));

        Health health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry(HealthDetails.METRICS, List.of(HealthMetricDTO.count("jplagWorkers", 2)));
    }

    @Test
    void isDegradedWhileNoWorkerIsAlive() {
        when(client.liveWorkers()).thenReturn(OptionalInt.of(0));

        Health health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(ConnectorHealth.DEGRADED);
        assertThat(health.getDetails()).containsEntry(HealthDetails.METRICS, List.of(HealthMetricDTO.count("jplagWorkers", 0)));
        assertThat(health.getDetails()).containsKey("error");
    }

    @Test
    void isUpWithoutWorkersWhenTheServerRunsTheAnalysisItself() {
        when(client.liveWorkers()).thenReturn(OptionalInt.empty());

        Health health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("mode", "embedded").doesNotContainKey(HealthDetails.METRICS);
    }

    @Test
    void isDegradedWithTheFixWhenTheEngineOfTheEmbeddedServerIsMissing() {
        when(client.liveWorkers()).thenReturn(OptionalInt.empty());
        when(client.problem()).thenReturn(Optional.of("The JPlag engine is not installed in /opt/artemis/artemis-jplag"));

        Health health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(ConnectorHealth.DEGRADED);
        assertThat(health.getDetails()).containsEntry("mode", "embedded").containsEntry("error", "The JPlag engine is not installed in /opt/artemis/artemis-jplag");
    }

    @Test
    void isDegradedWhenTheStoreCannotBeAsked() {
        when(client.liveWorkers()).thenThrow(new IllegalStateException("store unreachable"));

        assertThat(indicator.health().getStatus()).isEqualTo(ConnectorHealth.DEGRADED);
    }
}
