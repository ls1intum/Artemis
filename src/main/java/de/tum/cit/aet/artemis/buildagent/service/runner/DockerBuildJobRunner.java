package de.tum.cit.aet.artemis.buildagent.service.runner;

import static de.tum.cit.aet.artemis.core.config.Constants.LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY;
import static de.tum.cit.aet.artemis.core.config.Constants.LOCAL_CI_RESULTS_DIRECTORY;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_BUILDAGENT;

import java.io.InputStream;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.concurrent.CancellationException;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.github.dockerjava.api.exception.NotFoundException;

import de.tum.cit.aet.artemis.buildagent.BuildAgentConfiguration;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.dto.DockerRunConfig;
import de.tum.cit.aet.artemis.buildagent.service.BuildAgentDockerService;
import de.tum.cit.aet.artemis.buildagent.service.BuildJobContainerService;
import de.tum.cit.aet.artemis.buildagent.service.BuildLogsMap;
import de.tum.cit.aet.artemis.buildagent.service.GradleContainerPoolService;
import de.tum.cit.aet.artemis.localci.exception.DockerImagePullException;
import de.tum.cit.aet.artemis.localci.exception.LocalCIException;

/**
 * LocalCI runner that preserves the existing Docker container execution flow.
 */
// Exactly one build job runner exists at runtime, because the Docker runner is conditioned on artemis.continuous-integration.build-runner
// being docker (or unset) and the Kubernetes runner on it being kubernetes. Static analysis cannot evaluate the conditions and reports every
// injection of BuildJobRunner as ambiguous (Sonar java:S9352); @Primary names the default runner for it and changes nothing at runtime.
@Lazy(false)
@Component
@Primary
@Profile(PROFILE_BUILDAGENT)
@ConditionalOnProperty(prefix = "artemis.continuous-integration", name = "build-runner", havingValue = "docker", matchIfMissing = true)
public class DockerBuildJobRunner implements BuildJobRunner {

    private static final Logger log = LoggerFactory.getLogger(DockerBuildJobRunner.class);

    private final BuildAgentConfiguration buildAgentConfiguration;

    private final BuildJobContainerService buildJobContainerService;

    private final BuildAgentDockerService buildAgentDockerService;

    private final BuildLogsMap buildLogsMap;

    private final Optional<GradleContainerPoolService> gradleContainerPool;

    private final String buildContainerPrefix;

    public DockerBuildJobRunner(BuildAgentConfiguration buildAgentConfiguration, BuildJobContainerService buildJobContainerService, BuildAgentDockerService buildAgentDockerService,
            BuildLogsMap buildLogsMap, Optional<GradleContainerPoolService> gradleContainerPool,
            @Value("${artemis.continuous-integration.build-container-prefix:local-ci-}") String buildContainerPrefix) {
        this.buildAgentConfiguration = buildAgentConfiguration;
        this.buildJobContainerService = buildJobContainerService;
        this.buildAgentDockerService = buildAgentDockerService;
        this.buildLogsMap = buildLogsMap;
        this.gradleContainerPool = gradleContainerPool;
        this.buildContainerPrefix = buildContainerPrefix;
    }

    @Override
    public BuildRunnerType type() {
        return BuildRunnerType.DOCKER;
    }

    @Override
    public BuildRunnerStatus status() {
        if (buildAgentConfiguration.getDockerClient() == null) {
            return BuildRunnerStatus.unavailable("Docker is unavailable");
        }
        try {
            return BuildRunnerStatus.available(buildAgentConfiguration.getDockerClient().versionCmd().exec().getVersion(), hostOperatingSystem());
        }
        catch (Exception e) {
            return BuildRunnerStatus.unavailable(e.getMessage());
        }
    }

    /**
     * Asks the Docker daemon for the operating system of its host. Unlike the file system of the agent, this is also correct when the agent itself runs in a container.
     */
    @Nullable
    private String hostOperatingSystem() {
        try {
            var info = buildAgentConfiguration.getDockerClient().infoCmd().exec();
            return info.getOperatingSystem() == null ? null : info.getOperatingSystem() + " (Linux " + info.getKernelVersion() + ")";
        }
        catch (Exception e) {
            // The operating system is only informational and must not make the runner unavailable.
            log.debug("Could not determine the operating system of the Docker host: {}", e.getMessage());
            return null;
        }
    }

    @Override
    public BuildJobRunnerResult execute(BuildJobQueueItem buildJob, PreparedBuildJob preparedBuildJob) {
        String containerName = executionName(buildJob.id());
        String containerId = null;
        boolean resultHandedOff = false;
        try {
            try {
                buildAgentDockerService.pullDockerImage(buildJob, buildLogsMap);
            }
            catch (LocalCIException e) {
                String message = "Could not pull Docker image " + buildJob.buildConfig().dockerImage();
                buildLogsMap.appendBuildLogEntry(buildJob.id(), message);
                throw new DockerImagePullException(message, e);
            }

            BuildConfig buildConfig = buildJob.buildConfig();
            DockerRunConfig runConfig = buildConfig.dockerRunConfig() != null ? buildConfig.dockerRunConfig() : new DockerRunConfig(null, null, 0, 0, 0);
            boolean standardRepositories = preparedBuildJob.auxiliaryRepositories().isEmpty() && preparedBuildJob.solutionRepository() == null;
            containerId = gradleContainerPool.map(pool -> pool.claim(buildConfig, containerName, standardRepositories ? preparedBuildJob.testRepository() : null)).orElse(null);
            boolean prewarmed = containerId != null;
            if (prewarmed) {
                append(buildJob.id(), "Using a prewarmed Gradle container");
            }
            else {
                containerId = buildJobContainerService.configureContainer(containerName, buildConfig.dockerImage(), buildConfig.buildScript(), runConfig).getId();
                buildJobContainerService.startContainer(containerId);
            }

            append(buildJob.id(), "~~~~~~~~~~~~~~~~~~~~ Started Docker execution ~~~~~~~~~~~~~~~~~~~~");
            append(buildJob.id(), "~~~~~~~~~~~~~~~~~~~~ Populating build environment with repositories and build script ~~~~~~~~~~~~~~~~~~~~");
            buildJobContainerService.populateBuildJobContainer(containerId, buildJob.id(), preparedBuildJob.assignmentRepository(), preparedBuildJob.testRepository(),
                    preparedBuildJob.solutionRepository(), preparedBuildJob.auxiliaryRepositories().toArray(Path[]::new),
                    buildJob.repositoryInfo().auxiliaryRepositoryCheckoutDirectories(), buildConfig.programmingLanguage(), buildConfig.assignmentCheckoutPath(),
                    buildConfig.testCheckoutPath(), buildConfig.solutionCheckoutPath(), prewarmed ? buildConfig.buildScript() : null);
            buildJobContainerService.markBuildStart(containerId);

            append(buildJob.id(), "~~~~~~~~~~~~~~~~~~~~ Executing build script for build job " + buildJob.id() + " ~~~~~~~~~~~~~~~~~~~~");
            int exitCode = prewarmed ? buildJobContainerService.runScriptInContainer(containerId, buildJob.id(), buildConfig.buildScript(), runConfig)
                    : buildJobContainerService.runScriptInContainer(containerId, buildJob.id());
            ZonedDateTime completedAt = ZonedDateTime.now();
            append(buildJob.id(), "~~~~~~~~~~~~~~~~~~~~ Finished executing build script for build job " + buildJob.id() + " ~~~~~~~~~~~~~~~~~~~~");

            buildJobContainerService.moveResultsToSpecifiedDirectory(containerId, buildConfig.resultPaths(),
                    LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + LOCAL_CI_RESULTS_DIRECTORY);
            InputStream archive;
            try {
                archive = buildJobContainerService.getArchiveFromContainer(containerId, LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + LOCAL_CI_RESULTS_DIRECTORY, buildJob.id());
            }
            catch (NotFoundException e) {
                log.warn("No result archive was produced by Docker execution {}", containerName, e);
                archive = null;
            }
            String completedContainerId = containerId;
            BuildJobRunnerResult result = new BuildJobRunnerResult(archive, exitCode, completedAt, () -> stopContainer(containerName, completedContainerId));
            resultHandedOff = true;
            return result;
        }
        catch (LocalCIException e) {
            throw e;
        }
        catch (CancellationException e) {
            // The build was cancelled, for example because it timed out, and its container is being stopped. That is the expected end of the execution, not a failure of Docker.
            log.info("Docker execution {} was cancelled: {}", containerName, e.getMessage());
            throw e;
        }
        catch (Exception e) {
            throw new LocalCIException("Docker execution failed for build job " + buildJob.id(), e);
        }
        finally {
            if (containerId != null && !resultHandedOff) {
                stopContainer(containerName, containerId);
            }
        }
    }

    @Override
    public void cancel(String buildJobId) {
        String containerId = buildJobContainerService.getIDOfRunningContainer(executionName(buildJobId));
        if (containerId != null) {
            buildJobContainerService.stopUnresponsiveContainer(containerId);
        }
    }

    @Override
    public boolean isActive(String buildJobId) {
        return buildJobContainerService.getIDOfRunningContainer(executionName(buildJobId)) != null;
    }

    @Override
    public boolean isFetchingImage(String buildJobId) {
        return buildAgentDockerService.isImagePullInProgress(buildJobId);
    }

    @Override
    public void cleanupOrphans() {
        buildAgentDockerService.cleanUpContainers();
    }

    @Override
    public void prepareWhenIdle() {
        gradleContainerPool.ifPresent(GradleContainerPoolService::replenish);
    }

    @Override
    public boolean yieldToWarmAgent(BuildJobQueueItem job) {
        return gradleContainerPool.isPresent() && gradleContainerPool.get().yieldToWarmAgent(job.buildConfig());
    }

    @Override
    public void releaseIdleResources() {
        gradleContainerPool.ifPresent(GradleContainerPoolService::drain);
    }

    private void stopContainer(String containerName, String containerId) {
        try {
            buildJobContainerService.stopContainer(containerName);
        }
        finally {
            gradleContainerPool.ifPresent(pool -> pool.release(containerId));
        }
    }

    private String executionName(String buildJobId) {
        return buildContainerPrefix + buildJobId;
    }

    private void append(String buildJobId, String message) {
        buildLogsMap.appendBuildLogEntry(buildJobId, message);
        log.info(message);
    }
}
