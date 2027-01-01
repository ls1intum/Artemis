package de.tum.cit.aet.artemis.buildagent.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_BUILDAGENT;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.info.GitProperties;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.buildagent.BuildAgentConfiguration;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDetailsDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentInformation;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentStatus;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.service.runner.BuildJobRunner;
import de.tum.cit.aet.artemis.buildagent.service.runner.BuildRunnerType;
import de.tum.cit.aet.artemis.localci.service.DistributedDataAccessService;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;

@Profile(PROFILE_BUILDAGENT)
@Lazy(false)
@Service
public class BuildAgentInformationService {

    private static final Logger log = org.slf4j.LoggerFactory.getLogger(BuildAgentInformationService.class);

    private static final int DEFAULT_CONSECUTIVE_FAILURES = 0;

    private final BuildAgentConfiguration buildAgentConfiguration;

    /**
     * The Docker version running on this build agent.
     * Updated periodically by {@link #updateBuildRunnerStatus()} and included in build agent details.
     * Marked as volatile to ensure visibility across threads since it's updated by the scheduler
     * and read by request handling threads.
     */
    private volatile String dockerVersion;

    private volatile String buildRunnerVersion;

    private volatile boolean buildRunnerAvailable;

    /** The distribution name in an os-release file, whose value may be enclosed in single or double quotes. */
    private static final Pattern PRETTY_NAME_PATTERN = Pattern.compile("PRETTY_NAME=(?<quote>[\"']?)(?<value>.*)\\k<quote>\\s*");

    private static final Pattern ESCAPED_CHARACTER_PATTERN = Pattern.compile("\\\\([\"'$`\\\\])");

    /** The operating system this process sees, until the build runner reports the one of its host. */
    private volatile String operatingSystem = readOperatingSystem(Path.of("/etc/os-release"));

    private final BuildJobRunner buildJobRunner;

    private final BuildAgentSshKeyService buildAgentSSHKeyService;

    private final GitProperties gitProperties;

    private final DistributedDataAccessService distributedDataAccessService;

    @Value("${artemis.continuous-integration.build-agent.short-name}")
    private String buildAgentShortName;

    @Value("${artemis.continuous-integration.build-agent.display-name:}")
    private String buildAgentDisplayName;

    public BuildAgentInformationService(BuildAgentConfiguration buildAgentConfiguration, BuildAgentSshKeyService buildAgentSSHKeyService,
            DistributedDataAccessService distributedDataAccessService, GitProperties gitProperties, BuildJobRunner buildJobRunner) {
        this.buildAgentConfiguration = buildAgentConfiguration;
        this.buildAgentSSHKeyService = buildAgentSSHKeyService;
        this.gitProperties = gitProperties;
        this.distributedDataAccessService = distributedDataAccessService;
        this.buildJobRunner = buildJobRunner;
    }

    /**
     * Periodically checks whether the configured build runner is reachable and retrieves its version.
     * <p>
     * This method is scheduled to run:
     * <ul>
     * <li>10 seconds after application startup (to avoid blocking startup)</li>
     * <li>Every 60 seconds thereafter (using fixedDelay to prevent overlap if the runner is slow to answer)</li>
     * </ul>
     * <p>
     * For the Docker runner, availability is additionally published through {@link BuildAgentConfiguration#setDockerAvailable(boolean)}, which the rest of the agent uses to
     * decide whether it may accept builds. State transitions (available → unavailable and vice versa) are logged at WARN/INFO level; repeated failures log at DEBUG.
     * A refresh never changes the pause state of the agent: it republishes the pause state and consecutive failure count that are currently in the distributed map.
     */
    @Scheduled(initialDelayString = "10000", fixedDelayString = "60000")
    public void updateBuildRunnerStatus() {
        var status = buildJobRunner.status();
        boolean stateChanged = status.available() != buildRunnerAvailable;
        boolean versionChanged = status.available() && !Objects.equals(status.version(), buildRunnerVersion);
        boolean operatingSystemChanged = status.operatingSystem() != null && !status.operatingSystem().equals(operatingSystem);

        if (buildJobRunner.type() == BuildRunnerType.DOCKER) {
            buildAgentConfiguration.setDockerAvailable(status.available());
        }

        if (status.available()) {
            if (stateChanged || versionChanged) {
                log.info("{} build runner is available (version: {})", buildJobRunner.type().displayName(), status.version());
            }
            buildRunnerVersion = status.version();
            if (operatingSystemChanged) {
                operatingSystem = status.operatingSystem();
            }
            if (buildJobRunner.type() == BuildRunnerType.DOCKER) {
                dockerVersion = status.version();
            }
        }
        else if (buildRunnerAvailable) {
            log.warn("{} build runner is no longer available: {}", buildJobRunner.type().displayName(), status.message());
        }
        else {
            log.debug("{} build runner is unavailable: {}", buildJobRunner.type().displayName(), status.message());
        }
        buildRunnerAvailable = status.available();
        if (stateChanged || versionChanged || operatingSystemChanged) {
            // Read and republish the pause state under the same key lock as pause/resume updates. Otherwise a
            // refresh that read an active agent could overwrite a self-pause published before its later write.
            updateLocalBuildAgentInformation(currentInformation -> {
                boolean isPausedDueToFailures = currentInformation != null && currentInformation.status() == BuildAgentStatus.SELF_PAUSED;
                boolean isPaused = isPausedDueToFailures || (currentInformation != null && currentInformation.status() == BuildAgentStatus.PAUSED);
                int consecutiveFailures = currentInformation != null && currentInformation.buildAgentDetails() != null
                        ? currentInformation.buildAgentDetails().consecutiveBuildFailures()
                        : DEFAULT_CONSECUTIVE_FAILURES;
                return getUpdatedLocalBuildAgentInformation(currentInformation, null, isPaused, isPausedDueToFailures, consecutiveFailures);
            });
        }
    }

    /**
     * Returns the cached Docker version.
     * This version is periodically updated by {@link #updateBuildRunnerStatus()}.
     *
     * @return the Docker version string, or null if not yet retrieved or retrieval failed
     */
    public String getDockerVersion() {
        return dockerVersion;
    }

    public String getBuildRunnerVersion() {
        return buildRunnerVersion;
    }

    /**
     * Removes the build agent from the distributed map when the service is being destroyed.
     * This ensures proper cleanup when the build agent shuts down gracefully.
     */
    @PreDestroy
    public void removeLocalBuildAgentInformationOnShutdown() {
        try {
            if (distributedDataAccessService.isInstanceRunning()) {
                distributedDataAccessService.removeBuildAgentRegistration(buildAgentShortName, distributedDataAccessService.getLocalMemberAddress(), false);
            }
        }
        catch (Exception e) {
            log.warn("Error while removing build agent information for '{}' during shutdown: {}", buildAgentShortName, e.getMessage());
        }
    }

    public void updateLocalBuildAgentInformation(BooleanSupplier isPaused) {
        updateLocalBuildAgentInformationWithRecentJob(null, isPaused, false, DEFAULT_CONSECUTIVE_FAILURES);
    }

    public void updateLocalBuildAgentInformation(BooleanSupplier isPaused, boolean isPausedDueToFailures, int consecutiveFailures) {
        updateLocalBuildAgentInformationWithRecentJob(null, isPaused, isPausedDueToFailures, consecutiveFailures);
    }

    /**
     * Updates the local build agent information with the most recent build job.
     * Uses the build agent's short name as the stable map key.
     *
     * @param recentBuildJob        the most recent build job
     * @param isPaused              whether the build agent is paused. It is read only under the key lock: an update that read it before waiting for the lock could
     *                                  overwrite a pause that was published meanwhile.
     * @param isPausedDueToFailures whether the build agent is paused due to consecutive failures
     * @param consecutiveFailures   number of consecutive build failures on the build agent
     */
    public void updateLocalBuildAgentInformationWithRecentJob(BuildJobQueueItem recentBuildJob, BooleanSupplier isPaused, boolean isPausedDueToFailures, int consecutiveFailures) {
        updateLocalBuildAgentInformation(agent -> getUpdatedLocalBuildAgentInformation(agent, recentBuildJob, isPaused.getAsBoolean(), isPausedDueToFailures, consecutiveFailures));
    }

    /** Applies an update to the current agent record while holding its distributed key lock. */
    private void updateLocalBuildAgentInformation(UnaryOperator<BuildAgentInformation> update) {
        // Skip if not connected to cluster (happens when build agent starts before core nodes)
        if (!distributedDataAccessService.isConnectedToCluster()) {
            log.debug("Not connected to the distributed data provider yet. Skipping build agent information update.");
            return;
        }

        // Guard against missing/blank buildAgentShortName to prevent key collisions or exceptions
        if (buildAgentShortName == null || buildAgentShortName.isBlank()) {
            log.error("Build agent short name is not configured. Cannot update build agent information.");
            return;
        }

        String agentKey = buildAgentShortName;
        try {
            // Acquire lock before inner try block to ensure unlock() in finally only runs if lock() succeeded
            distributedDataAccessService.getDistributedBuildAgentInformation().lock(agentKey);
            try {
                // Add/update
                BuildAgentInformation info = update.apply(distributedDataAccessService.getDistributedBuildAgentInformation().get(agentKey));

                log.debug("Updating build agent info: key='{}', name='{}', memberAddress='{}', displayName='{}'", agentKey, info.buildAgent().name(),
                        info.buildAgent().memberAddress(), info.buildAgent().displayName());

                // Use the agent's short name as key for stable identification
                distributedDataAccessService.getDistributedBuildAgentInformation().put(agentKey, info);
                log.debug("Successfully stored build agent info with key '{}'. Current map size: {}", agentKey,
                        distributedDataAccessService.getDistributedBuildAgentInformation().size());
            }
            catch (Exception e) {
                log.error("Error while updating build agent information for agent {}", agentKey, e);
            }
            finally {
                distributedDataAccessService.getDistributedBuildAgentInformation().unlock(agentKey);
            }
        }
        catch (Exception e) {
            // Lock acquisition failed (e.g., cluster disconnected) - log and continue
            log.error("Failed to acquire lock for build agent information update for agent {}", agentKey, e);
        }
    }

    private BuildAgentInformation getUpdatedLocalBuildAgentInformation(BuildAgentInformation agent, BuildJobQueueItem recentBuildJob, boolean isPaused,
            boolean isPausedDueToFailures, int consecutiveFailures) {
        String memberAddress = distributedDataAccessService.getLocalMemberAddress();
        List<BuildJobQueueItem> processingJobsOfMember = getProcessingJobsOfNode(buildAgentShortName);
        int numberOfCurrentBuildJobs = processingJobsOfMember.size();
        int maxNumberOfConcurrentBuilds = buildAgentConfiguration.getBuildExecutor() != null ? buildAgentConfiguration.getBuildExecutor().getMaximumPoolSize()
                : buildAgentConfiguration.getThreadPoolSize();
        boolean hasJobs = numberOfCurrentBuildJobs > 0;
        BuildAgentStatus status;
        if (isPaused) {
            boolean isAlreadySelfPaused = agent != null && agent.status() == BuildAgentStatus.SELF_PAUSED;
            status = (isPausedDueToFailures || isAlreadySelfPaused) ? BuildAgentStatus.SELF_PAUSED : BuildAgentStatus.PAUSED;
        }
        else {
            status = hasJobs ? BuildAgentStatus.ACTIVE : BuildAgentStatus.IDLE;
        }
        String publicSshKey = buildAgentSSHKeyService.getPublicKeyAsString();

        BuildAgentDTO agentInfo = new BuildAgentDTO(buildAgentShortName, memberAddress, buildAgentDisplayName);

        BuildAgentDetailsDTO agentDetails = getBuildAgentDetails(agent, recentBuildJob, consecutiveFailures);

        int pauseAfterConsecutiveFailedJobs = buildAgentConfiguration.getPauseAfterConsecutiveFailedJobs();
        return new BuildAgentInformation(agentInfo, maxNumberOfConcurrentBuilds, numberOfCurrentBuildJobs, processingJobsOfMember, status, publicSshKey, agentDetails,
                pauseAfterConsecutiveFailedJobs);
    }

    private BuildAgentDetailsDTO getBuildAgentDetails(BuildAgentInformation agent, BuildJobQueueItem recentBuildJob, int consecutiveFailures) {
        var gitRevision = gitProperties.getShortCommitId();
        var lastBuildDate = getLastBuildDate(agent, recentBuildJob);
        var startDate = getStartDate(agent);
        var currentBuildDuration = getCurrentBuildDuration(recentBuildJob);
        var averageBuildDuration = getAverageBuildDuration(agent, currentBuildDuration);
        var totalsBuilds = getTotalBuilds(agent, recentBuildJob);
        var successfulBuilds = getSuccessfulBuilds(agent, recentBuildJob);
        var failedBuilds = getFailedBuilds(agent, recentBuildJob);
        var cancelledBuilds = getCancelledBuilds(agent, recentBuildJob);
        var timedOutBuilds = getTimedOutBuilds(agent, recentBuildJob);

        return new BuildAgentDetailsDTO(averageBuildDuration, successfulBuilds, failedBuilds, cancelledBuilds, timedOutBuilds, totalsBuilds, lastBuildDate, startDate, gitRevision,
                consecutiveFailures, dockerVersion, buildJobRunner.type().displayName(), buildRunnerVersion, operatingSystem);
    }

    /**
     * Determines the operating system together with its kernel version, for example {@code Ubuntu 26.04.1 LTS (Linux 7.0.0-56-generic)}.
     *
     * @param osReleaseFile the os-release file that contains the name of the Linux distribution
     * @return the name of the distribution and the kernel, or only the latter if there is no readable distribution name (e.g. on macOS)
     */
    static String readOperatingSystem(Path osReleaseFile) {
        String kernel = System.getProperty("os.name") + " " + System.getProperty("os.version");
        try (var lines = Files.lines(osReleaseFile)) {
            return lines.map(PRETTY_NAME_PATTERN::matcher).filter(Matcher::matches).map(BuildAgentInformationService::unquote).filter(name -> !name.isBlank()).findFirst()
                    .map(name -> name + " (" + kernel + ")").orElse(kernel);
        }
        catch (IOException | UncheckedIOException e) {
            log.debug("Could not read the operating system name from {}: {}", osReleaseFile, e.getMessage());
            return kernel;
        }
    }

    /** Backslash escapes are only resolved outside single quotes, as in a shell. */
    private static String unquote(Matcher prettyName) {
        String value = prettyName.group("value");
        return "'".equals(prettyName.group("quote")) ? value : ESCAPED_CHARACTER_PATTERN.matcher(value).replaceAll("$1");
    }

    private ZonedDateTime getLastBuildDate(BuildAgentInformation agent, BuildJobQueueItem recentBuildJob) {
        return recentBuildJob != null ? recentBuildJob.jobTimingInfo().buildStartDate()
                : (agent != null && agent.buildAgentDetails() != null ? agent.buildAgentDetails().lastBuildDate() : null);
    }

    private ZonedDateTime getStartDate(BuildAgentInformation agent) {
        return agent != null && agent.buildAgentDetails() != null ? agent.buildAgentDetails().startDate() : ZonedDateTime.now();
    }

    private long getCurrentBuildDuration(BuildJobQueueItem recentBuildJob) {
        return recentBuildJob != null ? Duration.between(recentBuildJob.jobTimingInfo().buildStartDate(), recentBuildJob.jobTimingInfo().buildCompletionDate()).toSeconds() : 0;
    }

    private long getAverageBuildDuration(BuildAgentInformation agent, long currentBuildDuration) {
        if (agent == null || agent.buildAgentDetails() == null) {
            return currentBuildDuration;
        }
        else if (currentBuildDuration == 0) {
            return agent.buildAgentDetails().averageBuildDuration();
        }
        return (agent.buildAgentDetails().averageBuildDuration() * agent.buildAgentDetails().totalBuilds() + currentBuildDuration) / (agent.buildAgentDetails().totalBuilds() + 1);
    }

    private long getTotalBuilds(BuildAgentInformation agent, BuildJobQueueItem recentBuildJob) {
        return (agent != null && agent.buildAgentDetails() != null ? agent.buildAgentDetails().totalBuilds() : 0) + (recentBuildJob != null ? 1 : 0);
    }

    private long getSuccessfulBuilds(BuildAgentInformation agent, BuildJobQueueItem recentBuildJob) {
        return (agent != null && agent.buildAgentDetails() != null ? agent.buildAgentDetails().successfulBuilds() : 0)
                + (recentBuildJob != null && recentBuildJob.status() == BuildStatus.SUCCESSFUL ? 1 : 0);
    }

    private long getFailedBuilds(BuildAgentInformation agent, BuildJobQueueItem recentBuildJob) {
        return (agent != null && agent.buildAgentDetails() != null ? agent.buildAgentDetails().failedBuilds() : 0)
                + (recentBuildJob != null && recentBuildJob.status() == BuildStatus.FAILED ? 1 : 0);
    }

    private long getCancelledBuilds(BuildAgentInformation agent, BuildJobQueueItem recentBuildJob) {
        return (agent != null && agent.buildAgentDetails() != null ? agent.buildAgentDetails().cancelledBuilds() : 0)
                + (recentBuildJob != null && recentBuildJob.status() == BuildStatus.CANCELLED ? 1 : 0);
    }

    private long getTimedOutBuilds(BuildAgentInformation agent, BuildJobQueueItem recentBuildJob) {
        return (agent != null && agent.buildAgentDetails() != null ? agent.buildAgentDetails().timedOutBuild() : 0)
                + (recentBuildJob != null && recentBuildJob.status() == BuildStatus.TIMEOUT ? 1 : 0);
    }

    /**
     * Gets the processing jobs assigned to a specific build agent by its name.
     *
     * @param agentName the build agent's short name (stable identifier)
     * @return list of build jobs currently being processed by this agent
     */
    private List<BuildJobQueueItem> getProcessingJobsOfNode(String agentName) {
        return distributedDataAccessService.getProcessingJobs().stream().filter(job -> job.buildAgent() != null && Objects.equals(job.buildAgent().name(), agentName)).toList();
    }
}
