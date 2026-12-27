package de.tum.cit.aet.artemis.localci.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentInformation;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentStatus;
import de.tum.cit.aet.artemis.core.dto.health.HealthMetricDTO;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;

class LocalCIServiceHealthTest {

    private final DistributedDataAccessService distributedData = mock(DistributedDataAccessService.class);

    private final LocalCIService service = new LocalCIService(null, distributedData, null);

    private static BuildAgentInformation agent(String name, BuildAgentStatus status, int running, int max) {
        return new BuildAgentInformation(new BuildAgentDTO(name, "address-" + name, name), max, running, List.of(), status, null, null, 0);
    }

    @Test
    void countsOnlyAgentsThatTakeJobsAsAvailable() {
        when(distributedData.getBuildAgentInformation()).thenReturn(List.of(agent("a", BuildAgentStatus.ACTIVE, 2, 4), agent("b", BuildAgentStatus.IDLE, 0, 4),
                agent("c", BuildAgentStatus.PAUSED, 1, 4), agent("d", BuildAgentStatus.SELF_PAUSED, 0, 8)));
        when(distributedData.getQueuedJobsSize()).thenReturn(5);

        var health = service.health();

        assertThat(health.isUp()).isTrue();
        assertThat(health.additionalInfo()).containsEntry(HealthDetails.PRODUCT, "Artemis Local CI");
        assertThat(health.additionalInfo().get(HealthDetails.METRICS))
                .isEqualTo(List.of(HealthMetricDTO.count("buildAgents", 2, 4), HealthMetricDTO.count("buildJobs", 3, 8), HealthMetricDTO.count("queuedJobs", 5)));
    }

    @Test
    void reportsZeroAvailableAgentsWhenNoneIsConnected() {
        when(distributedData.getBuildAgentInformation()).thenReturn(List.of());
        when(distributedData.getQueuedJobsSize()).thenReturn(0);

        var metrics = service.health().additionalInfo().get(HealthDetails.METRICS);

        assertThat(metrics).isEqualTo(List.of(HealthMetricDTO.count("buildAgents", 0, 0), HealthMetricDTO.count("buildJobs", 0, 0), HealthMetricDTO.count("queuedJobs", 0)));
    }
}
