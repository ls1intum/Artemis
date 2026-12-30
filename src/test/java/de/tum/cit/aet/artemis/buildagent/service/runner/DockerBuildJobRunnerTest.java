package de.tum.cit.aet.artemis.buildagent.service.runner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Optional;

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.github.dockerjava.api.command.CreateContainerResponse;

import com.github.dockerjava.api.DockerClient;

import de.tum.cit.aet.artemis.buildagent.BuildAgentConfiguration;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.BuildDownloadsDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.dto.DownloadGroupDTO;
import de.tum.cit.aet.artemis.buildagent.dto.RepositoryInfo;
import de.tum.cit.aet.artemis.buildagent.service.BuildAgentDockerService;
import de.tum.cit.aet.artemis.buildagent.service.BuildJobContainerService;
import de.tum.cit.aet.artemis.buildagent.service.BuildLogsMap;
import de.tum.cit.aet.artemis.localci.exception.DockerImagePullException;
import de.tum.cit.aet.artemis.localci.exception.LocalCIException;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;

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
    void readsTheDownloadsBeforeTheCleanupStopsTheContainer() throws Exception {
        when(buildJobContainerService.readNetworkBytesReceived("container-id")).thenReturn(Optional.of(178_000_000L));
        when(buildJobContainerService.readAddedPaths("container-id")).thenReturn(List.of("/root/.gradle/wrapper/dists/gradle-9.8.1-bin"));

        try (var result = runner.execute(finishedBuildJob(RepositoryType.TEMPLATE), new PreparedBuildJob(null, null, null, List.of()))) {
            verify(buildJobContainerService).getArchiveFromContainer(anyString(), anyString(), anyString());
            verify(buildJobContainerService, never()).readNetworkBytesReceived(anyString());
            assertThat(result.downloads().get()).isEqualTo(new BuildDownloadsDTO(178_000_000L, List.of(new DownloadGroupDTO("GRADLE_DISTRIBUTION", 1, List.of("Gradle 9.8.1")))));
            verify(buildJobContainerService, never()).stopContainer(anyString());
        }

        var order = inOrder(buildJobContainerService);
        order.verify(buildJobContainerService).readNetworkBytesReceived("container-id");
        order.verify(buildJobContainerService).readAddedPaths("container-id");
        order.verify(buildJobContainerService).stopContainer("local-ci-job-id");
    }

    @ParameterizedTest
    @EnumSource(value = RepositoryType.class, names = { "TESTS", "AUXILIARY", "USER" })
    void doesNotMeasureTheDownloadsOfOtherBuilds(RepositoryType repositoryType) throws Exception {
        try (var result = runner.execute(finishedBuildJob(repositoryType), new PreparedBuildJob(null, null, null, List.of()))) {
            assertThat(result.downloads()).isNull();
        }

        verify(buildJobContainerService, never()).readNetworkBytesReceived(anyString());
        verify(buildJobContainerService, never()).readAddedPaths(anyString());
    }

    @Test
    void doesNotListTheFilesOfABuildThatBarelyUsedTheNetwork() throws Exception {
        when(buildJobContainerService.readNetworkBytesReceived("container-id")).thenReturn(Optional.of(10_000L));

        try (var result = runner.execute(finishedBuildJob(RepositoryType.SOLUTION), new PreparedBuildJob(null, null, null, List.of()))) {
            assertThat(result.downloads().get()).isEqualTo(new BuildDownloadsDTO(10_000L, List.of()));
        }

        verify(buildJobContainerService, never()).readAddedPaths(anyString());
    }

    @Test
    void reportsNoDownloadsWhenDockerDoesNotKnowThem() throws Exception {
        when(buildJobContainerService.readNetworkBytesReceived("container-id")).thenReturn(Optional.empty());

        try (var result = runner.execute(finishedBuildJob(RepositoryType.TEMPLATE), new PreparedBuildJob(null, null, null, List.of()))) {
            assertThat(result.downloads().get()).isNull();
        }
    }

    private BuildJobQueueItem finishedBuildJob(RepositoryType repositoryType) {
        BuildJobQueueItem buildJob = mock(BuildJobQueueItem.class);
        BuildConfig buildConfig = mock(BuildConfig.class);
        RepositoryInfo repositoryInfo = mock(RepositoryInfo.class);
        CreateContainerResponse container = mock(CreateContainerResponse.class);
        when(buildJob.id()).thenReturn("job-id");
        when(buildJob.buildConfig()).thenReturn(buildConfig);
        when(buildJob.repositoryInfo()).thenReturn(repositoryInfo);
        when(repositoryInfo.auxiliaryRepositoryCheckoutDirectories()).thenReturn(new String[0]);
        when(repositoryInfo.repositoryType()).thenReturn(repositoryType);
        when(container.getId()).thenReturn("container-id");
        when(buildJobContainerService.configureContainer(anyString(), any(), any(), any())).thenReturn(container);
        when(buildJobContainerService.runScriptInContainer("container-id", "job-id")).thenReturn(0);
        when(buildJobContainerService.getArchiveFromContainer(anyString(), anyString(), anyString())).thenReturn(new TarArchiveInputStream(new ByteArrayInputStream(new byte[0])));
        return buildJob;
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
