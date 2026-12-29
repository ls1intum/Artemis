package de.tum.cit.aet.artemis.buildagent.service.runner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.dockerjava.api.DockerClient;

import de.tum.cit.aet.artemis.buildagent.BuildAgentConfiguration;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.service.BuildAgentDockerService;
import de.tum.cit.aet.artemis.buildagent.service.BuildJobContainerService;
import de.tum.cit.aet.artemis.buildagent.service.BuildLogsMap;
import de.tum.cit.aet.artemis.localci.exception.DockerImagePullException;
import de.tum.cit.aet.artemis.localci.exception.LocalCIException;

class DockerBuildJobRunnerTest {

    private final DockerClient dockerClient = mock(DockerClient.class, RETURNS_DEEP_STUBS);

    private BuildJobContainerService buildJobContainerService;

    private BuildAgentDockerService buildAgentDockerService;

    private BuildLogsMap buildLogsMap;

    private DockerBuildJobRunner runner;

    @BeforeEach
    void setUp() {
        buildJobContainerService = mock(BuildJobContainerService.class);
        buildAgentDockerService = mock(BuildAgentDockerService.class);
        buildLogsMap = mock(BuildLogsMap.class);
        BuildAgentConfiguration buildAgentConfiguration = mock(BuildAgentConfiguration.class);
        when(buildAgentConfiguration.getDockerClient()).thenReturn(dockerClient);
        when(dockerClient.versionCmd().exec().getVersion()).thenReturn("29.10.2");
        runner = new DockerBuildJobRunner(buildAgentConfiguration, buildJobContainerService, buildAgentDockerService, buildLogsMap, "local-ci-");
    }

    @Test
    void reportsTheOperatingSystemOfTheDockerHost() {
        when(dockerClient.infoCmd().exec().getOperatingSystem()).thenReturn("Ubuntu 26.04.1 LTS");
        when(dockerClient.infoCmd().exec().getKernelVersion()).thenReturn("7.0.0-56-generic");

        assertThat(runner.status()).isEqualTo(BuildRunnerStatus.available("29.10.2", "Ubuntu 26.04.1 LTS (Linux 7.0.0-56-generic)"));
    }

    @Test
    void staysAvailableWhenTheOperatingSystemCannotBeDetermined() {
        when(dockerClient.infoCmd().exec()).thenThrow(new IllegalStateException("info failed"));

        assertThat(runner.status()).isEqualTo(BuildRunnerStatus.available("29.10.2"));
    }

    @Test
    void classifiesDockerImagePreparationFailures() {
        BuildJobQueueItem buildJob = mock(BuildJobQueueItem.class);
        BuildConfig buildConfig = mock(BuildConfig.class);
        when(buildJob.id()).thenReturn("job-id");
        when(buildJob.buildConfig()).thenReturn(buildConfig);
        when(buildConfig.dockerImage()).thenReturn("image:test");
        doThrow(new LocalCIException("registry unavailable")).when(buildAgentDockerService).pullDockerImage(any(), any());

        assertThatThrownBy(() -> runner.execute(buildJob, null)).isInstanceOf(DockerImagePullException.class).hasMessage("Could not pull Docker image image:test")
                .hasRootCauseMessage("registry unavailable");
        verify(buildLogsMap).appendBuildLogEntry("job-id", "Could not pull Docker image image:test");
    }

    @Test
    void cancellationForceStopsAnActiveContainer() {
        when(buildJobContainerService.getIDOfRunningContainer("local-ci-job-id")).thenReturn("container-id");

        runner.cancel("job-id");

        verify(buildJobContainerService).stopUnresponsiveContainer("container-id");
    }

    @Test
    void cancellationIgnoresAnAlreadyRemovedContainer() {
        runner.cancel("job-id");

        verify(buildJobContainerService, never()).stopUnresponsiveContainer(anyString());
    }
}
