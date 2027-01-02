package de.tum.cit.aet.artemis.buildagent.service;

import static de.tum.cit.aet.artemis.buildagent.dto.BuildConfig.GRADLE_PREWARM_JVM_OPTIONS;
import static de.tum.cit.aet.artemis.core.config.Constants.LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_BUILDAGENT;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.command.CreateContainerResponse;
import com.github.dockerjava.api.command.ExecCreateCmdResponse;
import com.github.dockerjava.api.command.InspectExecResponse;
import com.github.dockerjava.api.exception.ConflictException;
import com.github.dockerjava.api.exception.NotFoundException;
import com.github.dockerjava.api.exception.NotModifiedException;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.model.HostConfig;

import de.tum.cit.aet.artemis.buildagent.BuildAgentConfiguration;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.BuildLogDTO;
import de.tum.cit.aet.artemis.buildagent.dto.DockerRunConfig;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.localci.exception.ContainerNetworkNotAllowedException;
import de.tum.cit.aet.artemis.localci.exception.LocalCIException;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.service.RepositoryCheckoutService.RepositoryCheckoutPath;

/**
 * Service responsible for managing Docker container lifecycle and file operations during build job execution.
 * <p>
 * This service handles all Docker container interactions for the local CI system, including:
 * <ul>
 * <li>Creating and configuring containers with appropriate resource limits and environment variables</li>
 * <li>Starting containers and executing build scripts within them</li>
 * <li>Copying repository files into containers (via tar archives)</li>
 * <li>Retrieving build results from containers</li>
 * <li>Stopping and cleaning up containers (gracefully or forcefully)</li>
 * </ul>
 * <p>
 * <b>Architecture:</b> This service works in conjunction with:
 * <ul>
 * <li>{@link BuildJobExecutionService} - orchestrates the overall build job flow and calls this service for container operations</li>
 * <li>{@link BuildAgentConfiguration} - provides Docker client and host configuration</li>
 * <li>{@link BuildLogsMap} - stores build logs that are captured from container output</li>
 * </ul>
 * <p>
 * <b>Container Lifecycle:</b>
 * <ol>
 * <li>{@link #configureContainer} - creates container with resource limits and build script</li>
 * <li>{@link #startContainer} - starts the container</li>
 * <li>{@link #populateBuildJobContainer} - copies repositories into container</li>
 * <li>{@link #runScriptInContainer} - executes the build script</li>
 * <li>{@link #getArchiveFromContainer} - retrieves build results</li>
 * <li>{@link #stopContainer} or {@link #stopUnresponsiveContainer} - stops and removes container</li>
 * </ol>
 * <p>
 * <b>Retry Logic:</b> File operations (tar creation, archive retrieval) include retry logic with exponential
 * backoff to handle transient failures. See {@link #executeWithRetry} for details.
 *
 * @see BuildJobExecutionService
 * @see BuildAgentConfiguration
 */
@Lazy(false)
@Service
@Profile(PROFILE_BUILDAGENT)
@ConditionalOnProperty(prefix = "artemis.continuous-integration", name = "build-runner", havingValue = "docker", matchIfMissing = true)
public class BuildJobContainerService implements EnvironmentAware {

    private static final Logger log = LoggerFactory.getLogger(BuildJobContainerService.class);

    /** The characters a path inside a build container may consist of. */
    private static final Pattern SAFE_CONTAINER_PATH = Pattern.compile("[a-zA-Z0-9_*./-]+");

    /**
     * Timeout in minutes for Docker exec setup commands (mkdir, chmod, cp, etc.).
     * If a setup command does not complete within this time, an exception is thrown.
     */
    private static final int DOCKER_SETUP_TIMEOUT_MINUTES = 5;

    /**
     * Timeout in minutes for the build script execution. This is intentionally longer than setup commands
     * because build scripts may legitimately run for extended periods. The actual build timeout is enforced
     * by the outer {@code future.get(buildJobTimeoutSeconds, ...)} in {@link BuildJobManagementService};
     * this timeout serves only as a safety net to prevent permanently stuck threads if the outer timeout
     * mechanism fails.
     */
    private static final int DOCKER_BUILD_SCRIPT_TIMEOUT_MINUTES = 20;

    /**
     * Subdirectory within the container's working directory where repositories are placed during build setup.
     */
    private static final String TESTING_DIR = "testing-dir";

    /** Touched right before the build script runs, so that files that existed before the build can be told apart from its results. */
    public static final String BUILD_START_MARKER_FILE = LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/.build-start";

    /**
     * Maximum number of retry attempts for tar archive operations (creation and retrieval).
     * Operations will be retried with exponential backoff before failing permanently.
     */
    private static final int MAX_TAR_OPERATION_RETRIES = 3;

    /**
     * Base delay in milliseconds for retry backoff. Actual delays are: 100ms, 200ms, 400ms (exponential).
     */
    private static final int TAR_RETRY_BASE_DELAY_MS = 100;

    // Run only the matching distribution already installed by the image, in a fresh project outside the grading workspace.
    private static final String GRADLE_WARMUP = """
            distribution=$1
            options=$2
            if [ -n "$options" ]; then
                [ "${JAVA_TOOL_OPTIONS:-$options}" = "$options" ]
                export JAVA_TOOL_OPTIONS="$options"
            fi
            reserve=$3
            check_space() {
                free=$(df -Pk /var/tmp | awk 'END { print $4 }')
                inodes=$(df -Pi /var/tmp | awk 'END { print $4 }')
                [ "$free" -ge "$reserve" ] && [ "$inodes" -gt 0 ] || exit 75
            }
            check_space
            set -- "${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists/$distribution"/*/*/bin/gradle
            [ "$#" -eq 1 ] && [ -x "$1" ] || exit 1
            project=$(mktemp -d)
            trap 'rm -rf "$project"' EXIT
            cd "$project"
            : > settings.gradle
            "$1" --offline --daemon help
            check_space
            """;

    private final BuildAgentConfiguration buildAgentConfiguration;

    private final BuildLogsMap buildLogsMap;

    private final TempFileUtilService tempFileUtilService;

    @Value("${artemis.continuous-integration.image-cleanup.disk-space-threshold-mb:2000}")
    private int imageCleanupDiskSpaceThresholdMb;

    @Value("${artemis.continuous-integration.proxies.use-system-proxy:false}")
    private boolean useSystemProxy;

    @Value("${artemis.continuous-integration.proxies.default.http-proxy:}")
    private String httpProxy;

    @Value("${artemis.continuous-integration.proxies.default.https-proxy:}")
    private String httpsProxy;

    @Value("${artemis.continuous-integration.proxies.default.no-proxy:}")
    private String noProxy;

    @Value("${artemis.continuous-integration.container-flags-limit.max-cpu-count:0}")
    private int maxCpuCount;

    @Value("${artemis.continuous-integration.container-flags-limit.max-memory:0}")
    private int maxMemory;

    @Value("${artemis.continuous-integration.container-flags-limit.max-memory-swap:0}")
    private int maxMemorySwap;

    @Value("${artemis.continuous-integration.container-defaults.network:}")
    private String defaultBuildNetwork;

    /** The network that Docker uses for a container that leaves the network unspecified. */
    private static final String DEFAULT_DOCKER_NETWORK = "bridge";

    private static final String ALLOWED_NETWORKS_PROPERTY = "artemis.continuous-integration.container-flags-limit.allowed-custom-networks";

    /**
     * The networks that a build on this agent may use, as configured on the agent. Empty if the agent does not configure the list, in which case the agent does not check the
     * network and relies on the check of the core node.
     */
    private List<String> allowedCustomNetworks = List.of();

    @Override
    public void setEnvironment(@NonNull Environment environment) {
        List<String> configured = Binder.get(environment).bind(ALLOWED_NETWORKS_PROPERTY, Bindable.listOf(String.class)).orElse(List.of());
        allowedCustomNetworks = configured.stream().filter(Objects::nonNull).map(String::trim).filter(entry -> !entry.isEmpty()).toList();
        if (!configured.isEmpty() && allowedCustomNetworks.isEmpty()) {
            // a list that is set, but names no network, is a mistake: it must neither switch the check off nor refuse every network without a hint
            throw new LocalCIException("The property " + ALLOWED_NETWORKS_PROPERTY + " is set but names no network. Remove it or list at least one network.");
        }
        if (allowedCustomNetworks.isEmpty()) {
            log.info("The build agent does not configure the allowed container networks and does not check the network of a build");
        }
        else {
            log.info("The build agent only runs builds on the container networks {} (and none)", allowedCustomNetworks);
        }
    }

    public BuildJobContainerService(BuildAgentConfiguration buildAgentConfiguration, BuildLogsMap buildLogsMap, TempFileUtilService tempFileUtilService) {
        this.buildAgentConfiguration = buildAgentConfiguration;
        this.buildLogsMap = buildLogsMap;
        this.tempFileUtilService = tempFileUtilService;
    }

    /**
     * Configure a container with the Docker image, the container name, optional proxy config variables, and set the command that runs when the container starts.
     * <p>
     * This method first removes any existing container with the same name to handle cases where:
     * <ul>
     * <li>A previous build job was interrupted and the container wasn't cleaned up</li>
     * <li>A re-queued job (after agent disconnect) is picked up by the same or different agent</li>
     * </ul>
     *
     * @param containerName the name of the container to be created
     * @param image         the Docker image to use for the container
     * @param buildScript   the build script to be executed in the container
     * @param runConfig     the run config container the docker flags
     * @return {@link CreateContainerResponse} that can be used to start the container
     */
    public CreateContainerResponse configureContainer(String containerName, String image, String buildScript, DockerRunConfig runConfig) {
        if (!buildAgentConfiguration.isDockerAvailable()) {
            throw new LocalCIException("Docker is not available. Cannot configure container " + containerName);
        }
        // Remove any existing container with the same name to avoid ConflictException.
        // This can happen when a job is re-queued after agent disconnect (same job ID = same container name).
        removeExistingContainer(containerName);
        // get all record fields here because we need them more than once
        List<String> exerciseEnvVars = runConfig.env();
        String network = StringUtils.trimToNull(runConfig.network());
        String effectiveNetwork = network == null ? DEFAULT_DOCKER_NETWORK : network;
        // The named networks are limited to the allowed list when the exercise is saved and when the job is created on the server. The agent additionally refuses the values
        // that do not give the build a network of its own.
        if (DockerRunConfig.sharesNetworkNamespace(network)) {
            throw new ContainerNetworkNotAllowedException("The container network '" + effectiveNetwork + "' is not allowed");
        }
        if (!isNetworkAllowedOnThisAgent(network)) {
            throw new ContainerNetworkNotAllowedException("The container network '" + effectiveNetwork + "' is not allowed on this build agent");
        }

        List<String> envVars = new ArrayList<>();
        if (useSystemProxy) {
            envVars.add("HTTP_PROXY=" + httpProxy);
            envVars.add("HTTPS_PROXY=" + httpsProxy);
            envVars.add("NO_PROXY=" + noProxy);
        }
        envVars.add("SCRIPT=" + buildScript);
        if (exerciseEnvVars != null && !exerciseEnvVars.isEmpty()) {
            envVars.addAll(exerciseEnvVars);
        }

        HostConfig customHostConfig = effectiveHostConfig(buildAgentConfiguration.hostConfig(), network, runConfig, containerName);
        log.debug("Set docker network to {}", customHostConfig.getNetworkMode());

        try (final var createCommand = buildAgentConfiguration.getDockerClient().createContainerCmd(image)) {
            return createCommand.withName(containerName).withHostConfig(customHostConfig).withEnv(envVars)
                    // Command to run when the container starts. This is the command that will be executed in the container's main process, which runs in the foreground and blocks
                    // the
                    // container from exiting until it finishes.
                    // It waits until the script that is running the tests (see below execCreateCmdResponse) is completed, and until the result files are extracted which is
                    // indicated
                    // by the creation of a file "stop_container.txt" in the container's root directory.
                    .withEntrypoint().withCmd("sh", "-c", "while [ ! -f " + LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/stop_container.txt ]; do sleep 0.5; done")
                    // .withCmd("tail", "-f", "/dev/null") // Activate for debugging purposes instead of the above command to get a running container that you can peek into using
                    // "docker exec -it <container-id> /bin/bash".
                    .exec();
        }
    }

    private String gradleNetwork() {
        return StringUtils.defaultIfBlank(StringUtils.trim(defaultBuildNetwork), DEFAULT_DOCKER_NETWORK);
    }

    /**
     * Checks whether the job can run with the network, limits and environment of a prepared Gradle container.
     * The job may explicitly request the effective defaults. Its only optional environment override is the same JVM
     * setting that the standard grading phases use. The build process receives that override only if the job supplied it.
     *
     * @param config the job's requested container settings
     * @return whether the job can adopt a prepared container on this agent
     */
    public boolean matchesGradleContainerConfig(@Nullable DockerRunConfig config) {
        if (useSystemProxy) {
            return false;
        }
        if (config == null) {
            return DEFAULT_DOCKER_NETWORK.equals(gradleNetwork()) && isNetworkAllowedOnThisAgent(null);
        }
        String network = StringUtils.trimToNull(config.network());
        if (!gradleNetwork().equals(StringUtils.defaultIfBlank(network, DEFAULT_DOCKER_NETWORK)) || !isNetworkAllowedOnThisAgent(network)) {
            return false;
        }
        List<String> env = config.env();
        if (env != null && !env.isEmpty() && !env.equals(List.of("JAVA_TOOL_OPTIONS=" + GRADLE_PREWARM_JVM_OPTIONS))) {
            return false;
        }
        HostConfig defaults = buildAgentConfiguration.hostConfig();
        HostConfig requested = effectiveHostConfig(defaults, network, config, null);
        if (network != null && defaults.getNetworkMode() == null) {
            // The network already matched. Normalize the separate copy so only the remaining limits are compared.
            requested.withNetworkMode(null);
        }
        return requested.equals(defaults);
    }

    @Nullable
    GradleGradingWrapper gradleWrapper(Path testRepository) {
        return GradleGradingWrapper.detect(testRepository);
    }

    /**
     * Starts one generic Gradle daemon with the same user, JVM options and local distribution as the standard grading phases.
     * Images without the template's wrapper distribution cannot be prepared. No wrapper or dependency is downloaded.
     *
     * @param name        the unique name of the spare container
     * @param warmup      the approved image, distribution and JVM settings
     * @param discardIdle schedules disposal of the container if preparation fails
     * @return the ID of the running container
     */
    String prepareGradleContainer(String name, GradleWarmup warmup, Consumer<String> discardIdle) {
        if (useSystemProxy) {
            throw new LocalCIException("Gradle prewarming requires an agent without a system proxy");
        }
        String network = gradleNetwork();
        if (!DEFAULT_DOCKER_NETWORK.equals(network) && !"none".equals(network)) {
            throw new LocalCIException("Gradle prewarming requires the bridge or none network");
        }
        String id = configureContainer(name, warmup.image(), "", new DockerRunConfig(List.of(), DEFAULT_DOCKER_NETWORK.equals(network) ? null : network, 0, 0, 0)).getId();
        try {
            startContainer(id);
            String reserveKiB = Long.toString(imageCleanupDiskSpaceThresholdMb * 1024L);
            int exit = executeDockerCommand(id, null, false, "sh", "-ec", GRADLE_WARMUP, "artemis-gradle-warmup", warmup.wrapper().distribution,
                    warmup.tuned() ? GRADLE_PREWARM_JVM_OPTIONS : "", reserveKiB);
            if (exit == 75) {
                throw new LocalCIException("Insufficient Docker disk space or inodes for Gradle prewarming");
            }
            if (exit != 0) {
                throw new LocalCIException("Gradle daemon preparation failed in image " + warmup.image());
            }
            return id;
        }
        catch (RuntimeException e) {
            discardIdle.accept(id);
            throw e;
        }
    }

    /**
     * Verifies that the spare is still running the locally selected image and gives it the job's execution name.
     * A pull may have changed what the image tag refers to since preparation. The caller owns cleanup on failure.
     *
     * @param id               the container ID claimed from the pool
     * @param jobContainerName the name used by cancellation and result cleanup
     */
    public void adoptGradleContainer(String id, String jobContainerName) {
        DockerClient client = buildAgentConfiguration.getDockerClient();
        try (var inspect = client.inspectContainerCmd(id)) {
            var container = inspect.exec();
            if (!Boolean.TRUE.equals(container.getState().getRunning())) {
                throw new LocalCIException("Prepared Gradle container is no longer running");
            }
            var settings = container.getNetworkSettings();
            if (settings == null || settings.getNetworks() == null || settings.getNetworks().size() != 1 || !settings.getNetworks().containsKey(gradleNetwork())) {
                throw new LocalCIException("Prepared Gradle container no longer has the expected network");
            }
            String image = container.getConfig().getImage();
            if (image == null || image.isBlank()) {
                throw new LocalCIException("Prepared Gradle container has no configured image");
            }
            try (var inspectImage = client.inspectImageCmd(image)) {
                if (!inspectImage.exec().getId().equals(container.getImageId())) {
                    throw new LocalCIException("The selected build image changed after Gradle daemon preparation");
                }
            }
        }
        removeExistingContainer(jobContainerName);
        try (var rename = client.renameContainerCmd(id)) {
            rename.withName(jobContainerName).exec();
        }
    }

    /**
     * Whether the network of a build is in the list of allowed networks of this agent. Nothing is refused if the agent does not configure the list. A build without a network
     * (none) is always allowed. A build that requests no network runs on the default network of Docker, which is named bridge, so it is allowed only if the list names that
     * network.
     */
    private boolean isNetworkAllowedOnThisAgent(String network) {
        if (allowedCustomNetworks.isEmpty()) {
            return true;
        }
        String effectiveNetwork = network == null || network.isBlank() ? DEFAULT_DOCKER_NETWORK : network.trim();
        return "none".equals(effectiveNetwork) || allowedCustomNetworks.contains(effectiveNetwork);
    }

    private HostConfig effectiveHostConfig(HostConfig defaultHostConfig, String network, DockerRunConfig runConfig, @Nullable String containerName) {
        int cpuCount = runConfig.cpuCount();
        int memory = runConfig.memory();
        int memorySwap = runConfig.memorySwap();
        if (network != null || cpuCount > 0 || memory > 0 || memorySwap > 0) {
            // Use provided values if they are greater than 0 and less than the maximum values, otherwise use either the maximum values or the default values from the host config.
            long adjustedCpuCount = (cpuCount > 0) ? ((maxCpuCount > 0) ? Math.min(cpuCount, maxCpuCount) : cpuCount)
                    : (defaultHostConfig.getCpuQuota() / defaultHostConfig.getCpuPeriod());

            long adjustedMemory = (memory > 0)
                    ? ((maxMemory > 0) ? Math.min(convertMemoryFromMBToBytes(memory), convertMemoryFromMBToBytes(maxMemory)) : convertMemoryFromMBToBytes(memory))
                    : defaultHostConfig.getMemory();

            long adjustedMemorySwap = (memorySwap > 0)
                    ? ((maxMemorySwap > 0) ? Math.min(convertMemoryFromMBToBytes(memorySwap), convertMemoryFromMBToBytes(maxMemorySwap)) : convertMemoryFromMBToBytes(memorySwap))
                    : defaultHostConfig.getMemorySwap();

            // Docker reads the swap limit as the total of memory and swap and refuses to create a container whose total is
            // below its memory. A job that sets only its memory inherits the default total, so the total is raised to the
            // memory, which leaves the job without swap instead of without a container. Where the administrator's maximum
            // total forbids that, the memory is lowered to the total instead, so neither maximum is exceeded.
            if (adjustedMemory > 0 && adjustedMemorySwap > 0 && adjustedMemorySwap < adjustedMemory) {
                long maxTotal = maxMemorySwap > 0 ? convertMemoryFromMBToBytes(maxMemorySwap) : Long.MAX_VALUE;
                if (adjustedMemory <= maxTotal) {
                    if (containerName != null && log.isWarnEnabled()) {
                        log.warn("The memory swap limit {} of container {} is below its memory limit {}; the container runs without swap",
                                BuildAgentConfiguration.formatMemory(adjustedMemorySwap), containerName, BuildAgentConfiguration.formatMemory(adjustedMemory));
                    }
                    adjustedMemorySwap = adjustedMemory;
                }
                else {
                    if (containerName != null && log.isWarnEnabled()) {
                        log.warn("The memory limit {} of container {} exceeds the maximum total memory and swap limit {} of this build agent; both are set to the maximum",
                                BuildAgentConfiguration.formatMemory(adjustedMemory), containerName, BuildAgentConfiguration.formatMemory(maxTotal));
                    }
                    adjustedMemory = maxTotal;
                    adjustedMemorySwap = maxTotal;
                }
            }

            return copyAndAdjustHostConfig(defaultHostConfig, network, adjustedCpuCount, adjustedMemory, adjustedMemorySwap);
        }
        return defaultHostConfig;
    }

    private HostConfig copyAndAdjustHostConfig(HostConfig defaultHostConfig, String network, long cpuCount, long memory, long memorySwap) {
        long cpuPeriod = defaultHostConfig.getCpuPeriod();
        HostConfig host = HostConfig.newHostConfig().withCpuQuota(cpuCount * cpuPeriod).withCpuPeriod(cpuPeriod).withMemory(memory).withMemorySwap(memorySwap)
                .withPidsLimit(defaultHostConfig.getPidsLimit()).withAutoRemove(true);
        if (network != null && !network.trim().isBlank()) {
            host.withNetworkMode(network);
        }
        return buildAgentConfiguration.applyStorageLimit(BuildAgentConfiguration.restrictPrivileges(host, buildAgentConfiguration.isPrivilegeEscalationAllowed()));
    }

    private long convertMemoryFromMBToBytes(long memory) {
        return memory * 1024L * 1024L;
    }

    /**
     * Start the container with the given ID.
     *
     * @param containerId the ID of the container to be started
     */
    public void startContainer(String containerId) {
        if (!buildAgentConfiguration.isDockerAvailable()) {
            throw new LocalCIException("Docker is not available. Cannot start container " + containerId);
        }
        try (final var startCommand = buildAgentConfiguration.getDockerClient().startContainerCmd(containerId)) {
            startCommand.exec();
        }
    }

    /**
     * Run the script in the container and wait for it to finish before returning.
     *
     * @param containerId the id of the container in which the script should be run
     * @param buildJobId  the id of the build job that is currently being executed
     * @return the exit code of the build script (0 = success, non-zero = failure)
     */
    public int runScriptInContainer(String containerId, String buildJobId) {
        log.info("Started running the build script for build job in container with id {}", containerId);
        // The build script is executed as an additional process inside the container (docker exec), independent of the container's main process.
        // The call blocks until the script finishes, so it is safe to extract results after it returns.
        // forceRoot=false: the build script runs as the container's default user (not root) for security.
        return executeDockerCommand(containerId, buildJobId, false, DOCKER_BUILD_SCRIPT_TIMEOUT_MINUTES, "bash", LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/script.sh");
    }

    /**
     * Records the moment right before the build script runs. Only result files written after it are collected, see {@link #moveResultsToSpecifiedDirectory}.
     *
     * @param containerId the id of the container that was populated with the repositories
     */
    public void markBuildStart(String containerId) {
        int exitCode = executeDockerCommand(containerId, null, true, "sh", "-c", buildStartMarkerCommand());
        if (exitCode != 0) {
            throw new LocalCIException("Could not record the start of the build in container " + containerId);
        }
    }

    /**
     * Builds the command that writes the build start marker. It returns only once a file written afterwards counts as newer than the marker in the comparison of
     * {@link #staleResultRemovalCommand}, so that a result file written right at the start of a fast build is not taken for one that was there before. That
     * comparison is as coarse as the clock of the file system, or whole seconds where {@code find} is the BusyBox one, so this can take up to a second.
     *
     * @return the shell command, which exits with a non-zero code if the marker could not be written or no later file counts as newer
     */
    public static String buildStartMarkerCommand() {
        String probe = BUILD_START_MARKER_FILE + ".probe";
        return "touch " + BUILD_START_MARKER_FILE + " && i=0 && until [ -n \"$(find " + probe + " -newer " + BUILD_START_MARKER_FILE
                + " 2>/dev/null)\" ]; do i=$((i+1)); if [ $i -gt 300 ]; then exit 1; fi; sleep 0.01 2>/dev/null || sleep 1; touch " + probe + "; done; rm -f " + probe;
    }

    /**
     * Builds the command that removes the collected files that were not written by the build, which are those that are not newer than the build start marker.
     * Folders are kept. Without a marker nothing is removed.
     *
     * @param resultsDirectory the folder the result files were moved to
     * @return the shell command
     */
    public static String staleResultRemovalCommand(String resultsDirectory) {
        return "if [ -e " + BUILD_START_MARKER_FILE + " ]; then find " + resultsDirectory + " -mindepth 1 ! -type d ! -newer " + BUILD_START_MARKER_FILE + " -delete; fi";
    }

    /**
     * Runs the grading script in a claimed container. Docker sets the job environment for this process and its children,
     * since the environment of the running container was created before the job arrived.
     *
     * @param containerId the claimed container
     * @param buildJobId  the job whose output to capture
     * @param config      the job accepted by the Gradle pool, including its original script
     * @return the exit code of the grading script
     */
    public int runScriptInContainer(String containerId, String buildJobId, BuildConfig config) {
        List<String> env = new ArrayList<>();
        env.add("SCRIPT=" + config.buildScript());
        if (GradleWarmup.tuneLegacyScript(config)) {
            env.add("JAVA_TOOL_OPTIONS=" + GRADLE_PREWARM_JVM_OPTIONS);
        }
        else if (config.dockerRunConfig() != null && config.dockerRunConfig().env() != null) {
            env.addAll(config.dockerRunConfig().env());
        }
        return executeDockerCommand(containerId, buildJobId, false, DOCKER_BUILD_SCRIPT_TIMEOUT_MINUTES, env, "bash", LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/script.sh");
    }

    /**
     * Moves the generated result files to a specified directory so it can easily be retrieved
     *
     * @param containerId     the id of the container which generated the files
     * @param sourcePaths     the list of paths in the container where the generated files can be found
     * @param destinationPath the path of the directory where the files shall be moved
     */
    public void moveResultsToSpecifiedDirectory(String containerId, List<String> sourcePaths, String destinationPath) {
        checkPath(destinationPath);
        String command = "shopt -s globstar && mkdir -p " + destinationPath;
        executeDockerCommand(containerId, null, true, "bash", "-c", command);

        for (String sourcePath : sourcePaths) {
            checkPath(sourcePath);
            command = "shopt -s globstar && mv " + sourcePath + " " + destinationPath;
            executeDockerCommand(containerId, null, true, "bash", "-c", command);
        }
        int exitCode = executeDockerCommand(containerId, null, true, "bash", "-c", staleResultRemovalCommand(destinationPath));
        if (exitCode != 0) {
            throw new LocalCIException("Could not prepare the result files in container " + containerId);
        }
    }

    /**
     * Retrieve an archive from a running Docker container with retry logic.
     *
     * @param containerId the id of the container.
     * @param path        the path to the file or directory to be retrieved.
     * @param buildJobId  the build job ID for logging purposes (can be null).
     * @return a {@link TarArchiveInputStream} that can be used to read the archive.
     * @throws NotFoundException if the path does not exist in the container after all retries.
     */
    public TarArchiveInputStream getArchiveFromContainer(String containerId, String path, String buildJobId) throws NotFoundException {
        log.debug("Retrieving archive from container {} at path {}", containerId, path);

        try {
            return executeWithRetry(() -> {
                try (final var copyArchiveCommand = buildAgentConfiguration.getDockerClient().copyArchiveFromContainerCmd(containerId, path)) {
                    InputStream archiveStream = copyArchiveCommand.exec();
                    if (archiveStream == null) {
                        throw new IOException("Failed to retrieve archive from container " + containerId + " at path " + path + ": exec() returned null InputStream");
                    }
                    TarArchiveInputStream result;
                    try {
                        result = new TarArchiveInputStream(archiveStream);
                    }
                    catch (Exception e) {
                        // Ensure archiveStream is closed if TarArchiveInputStream constructor fails
                        try {
                            archiveStream.close();
                        }
                        catch (IOException closeException) {
                            e.addSuppressed(closeException);
                        }
                        throw e;
                    }
                    log.debug("Successfully retrieved archive from container {} at path {}", containerId, path);
                    return result;
                }
                catch (NotFoundException e) {
                    // Don't retry NotFoundException - the path genuinely doesn't exist
                    throw e;
                }
                catch (RuntimeException e) {
                    // Wrap runtime exceptions (e.g., Docker connectivity issues) for retry handling
                    throw new IOException("Failed to retrieve archive from container: " + e.getMessage(), e);
                }
            }, "Retrieve archive from container " + containerId, buildJobId);
        }
        catch (NotFoundException e) {
            // Re-throw NotFoundException as-is (not wrapped in retry)
            throw e;
        }
        catch (IOException e) {
            // Check if the underlying cause was NotFoundException
            if (e.getCause() instanceof NotFoundException nfe) {
                throw nfe;
            }
            String errorMessage = "Could not retrieve archive from container " + containerId + " at path " + path + " after " + MAX_TAR_OPERATION_RETRIES + " attempts";
            if (DockerUtil.isDockerNotAvailable(e)) {
                log.warn("Docker is not available. {}: {}", errorMessage, e.getMessage());
            }
            else {
                log.error(errorMessage, e);
            }
            if (buildJobId != null) {
                buildLogsMap.appendBuildLogEntry(buildJobId,
                        "Failed to retrieve build results after multiple attempts. This is an infrastructure issue, not a problem with your code. Please try rerunning your build.");
            }
            throw new LocalCIException(errorMessage, e);
        }
    }

    /**
     * Stops the container with the given name by creating a file "stop_container.txt" in its root directory.
     * The container must be created in such a way that it waits for this file to appear and then stops running, causing it to be removed at the same time.
     * In case the container is not responding, we can force remove it using {@link DockerClient#removeContainerCmd(String)}.
     * This takes significantly longer than using the approach with the file because of increased overhead for the removeContainerCmd() method.
     *
     * @param containerName The name of the container to stop. Cannot use the container ID, because this method might have to be called from the main thread (not the thread started
     *                          for the build job) where the container ID is not available.
     */
    public void stopContainer(String containerName) {
        // List all containers, including the non-running ones.
        Container container = getContainerForName(containerName);

        // Check if the container exists. Return if it does not.
        if (container == null) {
            return;
        }

        // Check if the container is running. Return if it's not.
        boolean isContainerRunning = "running".equals(container.getState());
        if (!isContainerRunning) {
            return;
        }

        // Get the container ID.
        String containerId = container.getId();

        log.info("Stopping container with id {}", containerId);

        // Create a file "stop_container.txt" in the root directory of the container to indicate that the test results have been extracted or that the container should be stopped
        // for some other reason.
        // The container's main process is waiting for this file to appear and then stops the main process, thus stopping and removing the container.
        try {
            executeDockerCommandWithoutAwaitingResponse(containerId, "touch", LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/stop_container.txt");
        }
        catch (Exception e) {
            // The container may have been stopped/removed between the state check and this exec (TOCTOU race).
            // This is expected in concurrent scenarios and not an error.
            log.warn("Could not send stop signal to container {}, it may have already stopped: {}", containerId, e.getMessage());
        }
    }

    /**
     * Stops, kills or removes a container in case a build job has failed or the container is unresponsive.
     * Adding a file "stop_container.txt" like in {@link #stopContainer(String)} might not work for unresponsive containers, thus we use
     * {@link DockerClient#stopContainerCmd(String)}, {@link DockerClient#killContainerCmd(String)} and {@link DockerClient#removeContainerCmd(String)} to stop, kill or remove the
     * container.
     * <p>
     * Runs to the end even when the calling thread has been interrupted, because it is reached during cancellation and
     * stopping the container is exactly the work that still has to happen.
     *
     * @param containerId The ID of the container to stop or kill.
     */
    public void stopUnresponsiveContainer(String containerId) {
        boolean interrupted = Thread.interrupted();
        try {
            final var executor = Executors.newSingleThreadExecutor();
            try {
                // Attempt to stop the container. It should stop the container and auto-remove it.
                // {@link DockerClient#stopContainerCmd(String)} first sends a SIGTERM command to the container to gracefully stop it,
                // and if it does not stop within the timeout, it sends a SIGKILL command to kill the container.
                log.warn("Stopping unresponsive container with id {}", containerId);

                // Submit Docker stop command to executor service
                CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                    try (final var stopCommand = buildAgentConfiguration.getDockerClient().stopContainerCmd(containerId)) {
                        stopCommand.withTimeout(15).exec();
                    }
                }, executor);

                // join preserves interruption while cleanup finishes. Time out a copy so queued cleanup still runs.
                future.copy().orTimeout(20, TimeUnit.SECONDS).join();
            }
            catch (Exception e) {
                Throwable cause = e.getCause();
                // CompletionException wraps failures from the submitted Docker command.
                // We are interested in the underlying cause in this case
                if (e instanceof CompletionException && (cause instanceof NotFoundException || cause instanceof NotModifiedException)) {
                    log.warn("Container with id {} is already stopped. Attempting to remove container.", containerId, cause);
                    // this can also happen for containers that are stuck in "Ready" state so they can not be stopped or killed
                    // try to remove the container so it won't show up in the next cleanup again
                    removeContainer(containerId, executor);
                }
                else {
                    log.error("Failed to stop container with id {}. Attempting to kill container.", containerId, e);

                    // Attempt to kill the container if stop fails
                    killContainer(containerId, executor);
                }
            }
            finally {
                // Keep queued fallback commands even when cancellation interrupts the caller while the executor drains.
                executor.shutdown();
                boolean terminated = false;
                while (!terminated) {
                    try {
                        terminated = executor.awaitTermination(1, TimeUnit.DAYS);
                    }
                    catch (InterruptedException e) {
                        interrupted = true;
                    }
                }
            }
        }
        finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Removes an existing container with the given name if it exists.
     * This is used to clean up leftover containers before creating a new one with the same name,
     * which can happen when a job is re-queued after agent disconnect (the job ID and thus container
     * name remain the same).
     *
     * @param containerName The name of the container to remove if it exists.
     */
    private void removeExistingContainer(String containerName) {
        Container existingContainer = getContainerForName(containerName);
        if (existingContainer != null) {
            String containerId = existingContainer.getId();
            log.warn("Found existing container with name '{}' (id: {}). Removing it before creating new container.", containerName, containerId);
            stopUnresponsiveContainer(containerId);
        }
    }

    /**
     * Kills a Docker container asynchronously using the given container ID and executor.
     * Waits up to 10 seconds for completion. Logs an error if the operation fails.
     *
     * @param containerId The ID of the container to kill.
     * @param executor    The ExecutorService for running the command.
     */
    private void killContainer(String containerId, ExecutorService executor) {
        try {
            CompletableFuture<Void> killFuture = CompletableFuture.runAsync(() -> {
                try (final var killCommand = buildAgentConfiguration.getDockerClient().killContainerCmd(containerId)) {
                    killCommand.exec();
                }
            }, executor);
            killFuture.copy().orTimeout(10, TimeUnit.SECONDS).join();
        }
        catch (Exception e) {
            log.error("Failed to kill container with id {}.", containerId, e);
        }
    }

    /**
     * Removes a Docker container asynchronously using the given container ID and executor.
     * Waits up to 10 seconds for completion. Logs an error if the operation fails.
     *
     * @param containerId The ID of the container to remove.
     * @param executor    The ExecutorService for running the command.
     */
    private void removeContainer(String containerId, ExecutorService executor) {
        try {
            CompletableFuture<Void> removeFuture = CompletableFuture.runAsync(() -> {
                try (final var removeCommand = buildAgentConfiguration.getDockerClient().removeContainerCmd(containerId)) {
                    removeCommand.exec();
                }
            }, executor);
            removeFuture.copy().orTimeout(10, TimeUnit.SECONDS).join();
        }
        catch (Exception e) {
            log.error("Failed to remove container with id {}", containerId, e);
        }
    }

    /**
     * Get the ID of a container by its name.
     *
     * @param containerName The name of the container.
     * @return The ID of the container or null if no container with the given name was found.
     */
    public String getIDOfRunningContainer(String containerName) {
        Container container = getContainerForName(containerName);
        // Return id if container not null
        return Optional.ofNullable(container).map(Container::getId).orElse(null);
    }

    /**
     * Prepares a Docker container for a build job by setting up the required directories and repositories within the container.
     * This includes setting up directories for assignment, tests, solutions, and any auxiliary repositories provided.
     * Directories are created and permissions are set to ensure they are fully accessible.
     * <p>
     * Steps involved:
     * 1. Ensures the existence of a working directory within the container.
     * 2. Sets directory permissions to be fully accessible (chmod 777).
     * 3. Adds and prepares directories for the test, assignment, and optionally the solution repositories based on their respective paths.
     * 4. Processes auxiliary repositories, if any, by setting up their specified directories.
     * 5. Converts DOS-style line endings to Unix style to ensure file compatibility within the container.
     * 6. Creates a script file for further processing or setup within the container.
     *
     * @param buildJobContainerId                    The identifier for the Docker container being prepared.
     * @param buildJobId                             The identifier for the build job, used for logging purposes.
     * @param assignmentRepositoryPath               The filesystem path to the assignment repository.
     * @param testRepositoryPath                     The filesystem path to the test repository, or null if the container does not list it.
     * @param solutionRepositoryPath                 The optional filesystem path to the solution repository; can be null if not applicable.
     * @param auxiliaryRepositoriesPaths             An array of paths for auxiliary repositories to be included in the build process.
     * @param auxiliaryRepositoryCheckoutDirectories An array of directory names within the container where each auxiliary repository should be checked out.
     * @param programmingLanguage                    The programming language of the repositories, which influences directory naming conventions.
     * @param assignmentCheckoutPath                 The directory within the container where the assignment repository should be checked out; can be null if not applicable,
     *                                                   default would be used.
     * @param testCheckoutPath                       The directory within the container where the test repository should be checked out; can be null if not applicable, default
     *                                                   would be used.
     * @param solutionCheckoutPath                   The directory within the container where the solution repository should be checked out; can be null if not applicable, default
     *                                                   would be used.
     * @param adoptedBuildScript                     the script supplied after preparation for an adopted container, or null when already set in the container environment
     */
    public void populateBuildJobContainer(String buildJobContainerId, String buildJobId, Path assignmentRepositoryPath, Path testRepositoryPath, Path solutionRepositoryPath,
            Path[] auxiliaryRepositoriesPaths, String[] auxiliaryRepositoryCheckoutDirectories, ProgrammingLanguage programmingLanguage, String assignmentCheckoutPath,
            String testCheckoutPath, String solutionCheckoutPath, @Nullable String adoptedBuildScript) {

        log.debug("Populating build job container {} for build job {} with repositories: assignment={}, test={}, solution={}", buildJobContainerId, buildJobId,
                assignmentRepositoryPath, testRepositoryPath, solutionRepositoryPath);

        assignmentCheckoutPath = (!StringUtils.isBlank(assignmentCheckoutPath)) ? assignmentCheckoutPath
                : RepositoryCheckoutPath.ASSIGNMENT.forProgrammingLanguage(programmingLanguage);

        String defaultTestCheckoutPath = RepositoryCheckoutPath.TEST.forProgrammingLanguage(programmingLanguage);
        testCheckoutPath = (!StringUtils.isBlank(testCheckoutPath)) ? testCheckoutPath : defaultTestCheckoutPath;

        if (adoptedBuildScript != null && testRepositoryPath != null && solutionRepositoryPath == null && auxiliaryRepositoriesPaths.length == 0) {
            // Like the Go runner, set up both checkouts in one Docker exec. Keep paths as positional arguments and the script as data.
            copyToContainer(testRepositoryPath, buildJobContainerId, buildJobId);
            copyToContainer(assignmentRepositoryPath, buildJobContainerId, buildJobId);
            String workspace = LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/" + TESTING_DIR;
            int exit = executeDockerCommand(buildJobContainerId, null, true, DOCKER_SETUP_TIMEOUT_MINUTES, List.of("SCRIPT=" + adoptedBuildScript), "bash", "-ec", """
                    mkdir -p "$1"
                    chmod -R 777 "$1"
                    mkdir -p "$3"
                    cp -r "$2/." "$3"
                    mkdir -p "$5"
                    cp -r "$4/." "$5"
                    printf '%s\\n' "$SCRIPT" > "$6"
                    chmod +x "$6"
                    """, "prepare", workspace, LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/" + testRepositoryPath.getFileName(), workspace + "/" + testCheckoutPath,
                    LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/" + assignmentRepositoryPath.getFileName(), workspace + "/" + assignmentCheckoutPath,
                    LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/script.sh");
            if (exit != 0) {
                throw new LocalCIException("Could not prepare Gradle checkouts in container " + buildJobContainerId);
            }
            return;
        }

        // Create the testing directory inside the container's working directory.
        // This must always be created so that the subsequent chmod and repository copy operations have a valid target.
        addDirectory(buildJobContainerId, LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/" + TESTING_DIR, true);
        // Make sure the working directory and all subdirectories are accessible
        executeDockerCommand(buildJobContainerId, null, true, "chmod", "-R", "777", LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/" + TESTING_DIR);

        // Copy the test repository to the container and move it to the test checkout path (may be the working directory)
        if (testRepositoryPath != null) {
            addAndPrepareDirectoryAndReplaceContent(buildJobContainerId, testRepositoryPath,
                    LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/" + TESTING_DIR + "/" + testCheckoutPath, buildJobId);
        }
        // Copy the assignment repository to the container and move it to the assignment checkout path
        addAndPrepareDirectoryAndReplaceContent(buildJobContainerId, assignmentRepositoryPath,
                LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/" + TESTING_DIR + "/" + assignmentCheckoutPath, buildJobId);
        if (solutionRepositoryPath != null) {
            solutionCheckoutPath = (!StringUtils.isBlank(solutionCheckoutPath)) ? solutionCheckoutPath
                    : RepositoryCheckoutPath.SOLUTION.forProgrammingLanguage(programmingLanguage);
            addAndPrepareDirectoryAndReplaceContent(buildJobContainerId, solutionRepositoryPath,
                    LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/" + TESTING_DIR + "/" + solutionCheckoutPath, buildJobId);
        }
        for (int i = 0; i < auxiliaryRepositoriesPaths.length; i++) {
            addAndPrepareDirectoryAndReplaceContent(buildJobContainerId, auxiliaryRepositoriesPaths[i],
                    LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/" + TESTING_DIR + "/" + auxiliaryRepositoryCheckoutDirectories[i], buildJobId);
        }

        createScriptFile(buildJobContainerId, adoptedBuildScript);
        log.debug("Successfully populated build job container {} for build job {}", buildJobContainerId, buildJobId);
    }

    private void createScriptFile(String buildJobContainerId, @Nullable String adoptedBuildScript) {
        List<String> env = adoptedBuildScript == null ? List.of() : List.of("SCRIPT=" + adoptedBuildScript);
        executeDockerCommand(buildJobContainerId, null, true, DOCKER_SETUP_TIMEOUT_MINUTES, env, "bash", "-c",
                "echo \"$SCRIPT\" > " + LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/script.sh");
        executeDockerCommand(buildJobContainerId, null, true, "bash", "-c", "chmod +x " + LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/script.sh");
    }

    /**
     * Copies a repository into the container and moves its contents to the specified directory.
     * <p>
     * This method performs three steps:
     * <ol>
     * <li>Copies the repository as a tar archive to the container's working directory</li>
     * <li>Creates the target directory structure</li>
     * <li>Moves repository contents from the temporary location to the target directory</li>
     * </ol>
     *
     * @param containerId      the Docker container ID
     * @param repositoryPath   the local filesystem path to the repository to copy
     * @param newDirectoryName the target directory path inside the container
     * @param buildJobId       the build job ID for logging purposes
     */
    private void addAndPrepareDirectoryAndReplaceContent(String containerId, Path repositoryPath, String newDirectoryName, String buildJobId) {
        copyToContainer(repositoryPath, containerId, buildJobId);
        addDirectory(containerId, newDirectoryName, true);
        insertRepositoryFiles(containerId, LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/" + repositoryPath.getFileName().toString(), newDirectoryName);
    }

    /**
     * Copies all files from a source directory to a destination directory inside the container.
     * Uses {@code cp -r source/. destination} to copy contents without creating a nested directory.
     *
     * @param containerId the Docker container ID
     * @param oldName     the source directory path inside the container
     * @param newName     the destination directory path inside the container
     */
    private void insertRepositoryFiles(String containerId, String oldName, String newName) {
        executeDockerCommand(containerId, null, true, "cp", "-r", oldName + (oldName.endsWith("/") ? "." : "/."), newName);
    }

    /**
     * Creates a directory inside the container.
     *
     * @param containerId              the Docker container ID
     * @param directoryName            the path of the directory to create
     * @param createParentsIfNecessary if true, creates parent directories as needed (mkdir -p); otherwise fails if parent doesn't exist
     */
    private void addDirectory(String containerId, String directoryName, boolean createParentsIfNecessary) {
        String[] command = createParentsIfNecessary ? new String[] { "mkdir", "-p", directoryName } : new String[] { "mkdir", directoryName };
        executeDockerCommand(containerId, null, true, command);
    }

    /**
     * Functional interface for operations that can throw IOException and need retry logic.
     *
     * @param <T> the return type of the operation
     */
    @FunctionalInterface
    private interface IOOperation<T> {

        T execute() throws IOException;
    }

    /**
     * Executes an IO operation with retry logic and exponential backoff.
     * This method will retry the operation up to MAX_TAR_OPERATION_RETRIES times with delays of 100ms, 200ms, 400ms.
     *
     * @param <T>           the return type of the operation
     * @param operation     the operation to execute
     * @param operationName a descriptive name for the operation (used in logging)
     * @param buildJobId    the build job ID for logging to build logs (can be null)
     * @return the result of the operation
     * @throws IOException if all retry attempts fail
     */
    private <T> T executeWithRetry(IOOperation<T> operation, String operationName, String buildJobId) throws IOException {
        IOException lastException = null;

        for (int attempt = 1; attempt <= MAX_TAR_OPERATION_RETRIES; attempt++) {
            // The build is cancelled by interrupting its thread, and its container is stopped. Another attempt would only fail on the stopped container.
            throwIfCancelled(operationName);
            try {
                T result = operation.execute();
                if (attempt > 1) {
                    log.info("{} succeeded on attempt {} of {}", operationName, attempt, MAX_TAR_OPERATION_RETRIES);
                    if (buildJobId != null) {
                        buildLogsMap.appendBuildLogEntry(buildJobId, operationName + " succeeded after " + attempt + " attempt(s).");
                    }
                }
                return result;
            }
            catch (IOException e) {
                // The failure comes from the container being stopped by the cancellation, so it is not an infrastructure problem
                throwIfCancelled(operationName);
                lastException = e;
                log.warn("{} failed on attempt {} of {}: {} - {}", operationName, attempt, MAX_TAR_OPERATION_RETRIES, e.getClass().getSimpleName(), e.getMessage());

                if (attempt < MAX_TAR_OPERATION_RETRIES) {
                    int delayMs = TAR_RETRY_BASE_DELAY_MS * (1 << (attempt - 1)); // Exponential backoff: 100, 200, 400
                    log.debug("Retrying {} in {}ms...", operationName, delayMs);
                    if (buildJobId != null) {
                        buildLogsMap.appendBuildLogEntry(buildJobId, "Retrying " + operationName + " (attempt " + (attempt + 1) + " of " + MAX_TAR_OPERATION_RETRIES + ")...");
                    }
                    try {
                        Thread.sleep(delayMs);
                    }
                    catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new CancellationException(operationName + " was cancelled while waiting to retry");
                    }
                }
            }
        }

        // All retries exhausted — callers handle Docker-unavailability vs. generic error logging
        throw lastException;
    }

    /**
     * Stops an operation of a build that has been cancelled, for example because it timed out. The cancellation interrupts the thread of the build, and
     * the container is stopped at the same time, so the operation fails for a reason that neither needs a retry nor says anything about the infrastructure.
     *
     * @param operationName the operation that would continue
     * @throws CancellationException if the current thread has been interrupted
     */
    private static void throwIfCancelled(String operationName) {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException(operationName + " was cancelled");
        }
    }

    /**
     * Copies a local directory to the Docker container as a tar archive.
     * <p>
     * This method creates a tar archive of the source path and uploads it to the container's
     * working directory. The operation includes retry logic to handle transient failures
     * (e.g., file system race conditions, Docker connectivity issues).
     * <p>
     * <b>Important:</b> The source path should be a directory containing repository files.
     * The entire directory is archived and uploaded, preserving the directory structure.
     *
     * @param sourcePath  the local filesystem path to copy (typically a repository directory)
     * @param containerId the Docker container ID to copy files into
     * @param buildJobId  the build job ID for logging purposes (can be null)
     * @throws LocalCIException if the copy operation fails after all retry attempts
     */
    private void copyToContainer(Path sourcePath, String containerId, String buildJobId) {
        log.debug("Copying source path {} to container {}", sourcePath.toAbsolutePath(), containerId);

        try {
            // Use retry mechanism for the entire copy operation (tar creation + upload)
            executeWithRetry(() -> {
                // The archive is written to a temporary file instead of being held in memory, as the repository was changed by the code of the student and can be large
                Path tarArchive = createTarArchiveWithRetry(sourcePath);
                try {
                    log.debug("Created tar archive of size {} bytes for source path {} to upload to container {}", Files.size(tarArchive), sourcePath.toAbsolutePath(),
                            containerId);

                    try (final var uploadStream = new BufferedInputStream(Files.newInputStream(tarArchive));
                            final var copyToContainerCommand = buildAgentConfiguration.getDockerClient().copyArchiveToContainerCmd(containerId)
                                    .withRemotePath(LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY).withTarInputStream(uploadStream)) {
                        copyToContainerCommand.exec();
                        log.debug("Successfully copied tar archive to container {}", containerId);
                    }
                    catch (RuntimeException e) {
                        // Wrap runtime exceptions (e.g., Docker connectivity issues) for retry handling
                        throw new IOException("Failed to copy archive to container: " + e.getMessage(), e);
                    }
                }
                finally {
                    FileUtils.deleteQuietly(tarArchive.toFile());
                }
                return null;
            }, "Copy to container " + containerId, buildJobId);
        }
        catch (IOException e) {
            String errorMessage = "Could not copy to container " + containerId + " from source path " + sourcePath.toAbsolutePath() + " after " + MAX_TAR_OPERATION_RETRIES
                    + " attempts";
            if (DockerUtil.isDockerNotAvailable(e)) {
                log.warn("Docker is not available. {}: {}", errorMessage, e.getMessage());
            }
            else {
                log.error(errorMessage, e);
            }
            if (buildJobId != null) {
                buildLogsMap.appendBuildLogEntry(buildJobId,
                        "Failed to copy files to build container after multiple attempts. This is an infrastructure issue, not a problem with your code. Please try rerunning your build.");
            }
            throw new LocalCIException(errorMessage, e);
        }
    }

    /**
     * Creates a tar archive with retry-compatible exception handling.
     * <p>
     * This is a wrapper around {@link #createTarArchive} that converts {@link LocalCIException}
     * to {@link IOException} to enable the retry mechanism in {@link #executeWithRetry}.
     *
     * @param sourcePath the path to archive
     * @return the temporary file containing the tar archive, which the caller has to delete
     * @throws IOException if archive creation fails (enables retry handling)
     */
    private Path createTarArchiveWithRetry(Path sourcePath) throws IOException {
        try {
            return createTarArchive(sourcePath);
        }
        catch (LocalCIException e) {
            // Extract the underlying IOException for retry handling
            if (e.getCause() instanceof IOException ioException) {
                throw ioException;
            }
            throw new IOException(e.getMessage(), e);
        }
    }

    /**
     * Creates a tar archive from a filesystem path in a temporary file.
     * <p>
     * The archive is written to disk so that the size of the repository does not determine the memory the build agent needs.
     * Uses POSIX long file mode to support files with long names.
     *
     * @param sourcePath the path to archive (can be a file or directory)
     * @return the temporary file containing the complete tar archive, which the caller has to delete
     * @throws LocalCIException if any IO error occurs during archive creation
     */
    private Path createTarArchive(Path sourcePath) {

        Path tarFile;
        try {
            tarFile = tempFileUtilService.createTempFile("artemis-build-copy-", ".tar");
        }
        catch (IOException e) {
            throw new LocalCIException("Could not create a temporary file for the tar archive of source path: " + sourcePath.toAbsolutePath(), e);
        }

        boolean created = false;
        try {
            try (TarArchiveOutputStream tarArchiveOutputStream = new TarArchiveOutputStream(new BufferedOutputStream(Files.newOutputStream(tarFile)))) {
                // Enable POSIX long file mode to support files with names > 100 characters
                tarArchiveOutputStream.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);

                addFileToTar(tarArchiveOutputStream, sourcePath.toAbsolutePath().normalize(), sourcePath, "");
                tarArchiveOutputStream.finish();
            }
            created = true;
        }
        catch (IOException e) {
            // Only log to application logs here - user-facing messages are logged by the caller after all retries fail
            String errorMessage = "Could not create tar archive for source path: " + sourcePath.toAbsolutePath() + " (Exception: " + e.getClass().getSimpleName() + " - "
                    + e.getMessage() + ")";
            log.warn(errorMessage, e);
            throw new LocalCIException(errorMessage, e);
        }
        finally {
            if (!created) {
                // Also covers unchecked failures while listing directories and a failing close, so that failed attempts do not accumulate partial archives
                FileUtils.deleteQuietly(tarFile.toFile());
            }
        }
        return tarFile;
    }

    /**
     * Recursively adds a file or directory to a tar archive.
     * <p>
     * For regular files: reads the file content and writes it to the archive.
     * For directories: creates a directory entry and recursively processes all children.
     * Symbolic links are never followed: a link whose target lies inside the source root is added as a link entry, any other link is skipped.
     * <p>
     * <b>Note:</b> This method can fail with {@link java.nio.file.NoSuchFileException} if files
     * are deleted during traversal (e.g., by concurrent cleanup operations). The caller should
     * handle such failures with retry logic.
     *
     * @param tarArchiveOutputStream the tar output stream to write to
     * @param sourceRoot             the normalized absolute root of the archived source, which links must not leave
     * @param path                   the file or directory to add
     * @param parent                 the parent path prefix for the archive entry name
     * @throws IOException if reading files or listing directories fails
     */
    private void addFileToTar(TarArchiveOutputStream tarArchiveOutputStream, Path sourceRoot, Path path, String parent) throws IOException {
        try {
            BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            String entryName = parent + path.getFileName();
            if (attributes.isSymbolicLink()) {
                addSymbolicLinkToTar(tarArchiveOutputStream, sourceRoot, path, entryName);
                return;
            }
            TarArchiveEntry tarEntry = new TarArchiveEntry(path, entryName, LinkOption.NOFOLLOW_LINKS);
            tarArchiveOutputStream.putArchiveEntry(tarEntry);

            if (attributes.isRegularFile()) {
                // For regular files: read content and write to archive
                try (InputStream is = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = is.read(buffer)) != -1) {
                        tarArchiveOutputStream.write(buffer, 0, count);
                    }
                }
                tarArchiveOutputStream.closeArchiveEntry();
            }
            else {
                // For directories: close the directory entry and recursively process children
                tarArchiveOutputStream.closeArchiveEntry();
                if (attributes.isDirectory()) {
                    try (Stream<Path> children = Files.list(path)) {
                        for (Path child : children.toList()) {
                            addFileToTar(tarArchiveOutputStream, sourceRoot, child, parent + path.getFileName() + "/");
                        }
                    }
                }
            }
        }
        catch (IOException e) {
            String operation = Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) ? "reading file" : "listing directory";
            throw new IOException("Failed " + operation + " while adding to tar archive: " + path.toAbsolutePath(), e);
        }
    }

    private void addSymbolicLinkToTar(TarArchiveOutputStream tarArchiveOutputStream, Path sourceRoot, Path link, String entryName) throws IOException {
        Path linkTarget = Files.readSymbolicLink(link);
        Path parentDirectory = link.toAbsolutePath().getParent();
        Path resolvedTarget = (parentDirectory == null ? linkTarget.toAbsolutePath() : parentDirectory.resolve(linkTarget)).normalize();
        if (!resolvedTarget.startsWith(sourceRoot)) {
            log.warn("Skipping symbolic link {} because its target {} points outside the repository", link, linkTarget);
            return;
        }
        TarArchiveEntry entry = new TarArchiveEntry(entryName, TarConstants.LF_SYMLINK);
        // An absolute target is a path on this host. It is written relative to the directory of the link, so that it still leads to the copied file in the container.
        Path archivedTarget = linkTarget.isAbsolute() && parentDirectory != null ? parentDirectory.relativize(resolvedTarget) : linkTarget;
        String linkName = archivedTarget.toString().replace(link.getFileSystem().getSeparator(), "/");
        entry.setLinkName(linkName.isEmpty() ? "." : linkName);
        entry.setMode(0777);
        tarArchiveOutputStream.putArchiveEntry(entry);
        tarArchiveOutputStream.closeArchiveEntry();
    }

    /**
     * Executes a command in a Docker container without waiting for it to complete (fire-and-forget).
     * <p>
     * This is used for commands where we don't need the result, such as creating the stop signal file.
     * The command is executed in detached mode.
     *
     * @param containerId the Docker container ID
     * @param command     the command and arguments to execute
     */
    private void executeDockerCommandWithoutAwaitingResponse(String containerId, String... command) {
        DockerClient dockerClient = buildAgentConfiguration.getDockerClient();
        try (final var createCommand = dockerClient.execCreateCmd(containerId).withCmd(command)) {
            final var createCommandResponse = createCommand.exec();
            dockerClient.execStartCmd(createCommandResponse.getId()).withDetach(true).exec(new ResultCallback.Adapter<>());
        }
    }

    /**
     * Executes a command in a Docker container and waits for it to complete.
     * <p>
     * This method is the core Docker command execution mechanism. It always attaches to stdout/stderr
     * and runs synchronously (non-detached), ensuring each command completes before control returns.
     * This prevents race conditions where subsequent commands or the build script could start before
     * container setup operations (mkdir, cp, chmod) have finished.
     * <p>
     * If {@code buildJobId} is provided, command output is captured and stored in the build logs
     * via {@link BuildLogsMap}.
     *
     * @param containerId the Docker container ID
     * @param buildJobId  the build job ID for logging (can be null if output capture not needed)
     * @param forceRoot   if true, execute the command as root user
     * @param command     the command and arguments to execute
     * @return the exit code of the command (0 = success, non-zero = failure)
     * @throws LocalCIException if the command execution fails or is interrupted
     */
    private int executeDockerCommand(String containerId, String buildJobId, boolean forceRoot, String... command) {
        return executeDockerCommand(containerId, buildJobId, forceRoot, DOCKER_SETUP_TIMEOUT_MINUTES, command);
    }

    private int executeDockerCommand(String containerId, String buildJobId, boolean forceRoot, int timeoutMinutes, String... command) {
        return executeDockerCommand(containerId, buildJobId, forceRoot, timeoutMinutes, List.of(), command);
    }

    private int executeDockerCommand(String containerId, String buildJobId, boolean forceRoot, int timeoutMinutes, List<String> env, String... command) {
        DockerClient dockerClient = buildAgentConfiguration.getDockerClient();
        try (var execCreateCommandTemp = dockerClient.execCreateCmd(containerId).withAttachStdout(true).withAttachStderr(true).withCmd(command)) {
            final var execCreateCommand = forceRoot ? execCreateCommandTemp.withUser("root") : execCreateCommandTemp;
            if (!env.isEmpty()) {
                execCreateCommand.withEnv(env);
            }
            ExecCreateCmdResponse execCreateCmdResponse = execCreateCommand.exec();
            final String execId = execCreateCmdResponse.getId();
            final CountDownLatch latch = new CountDownLatch(1);
            final AtomicReference<Throwable> errorRef = new AtomicReference<>();
            try {
                // IMPORTANT: withDetach(false) is critical here. It ensures the Docker daemon keeps the HTTP response stream open
                // until the exec process finishes inside the container, so onComplete/onError fires only after the command has
                // actually completed. Without this (i.e. withDetach(true)), the call returns immediately while the process may still
                // be running in the container, causing race conditions where subsequent commands (e.g. the build script) start before
                // setup commands (mkdir, chmod, cp) have finished.
                dockerClient.execStartCmd(execId).withDetach(false).exec(new ResultCallback.Adapter<>() {

                    @Override
                    public void onNext(Frame item) {
                        String payload = new String(item.getPayload());
                        String[] logLines = splitBehindNewLines(payload);
                        ZonedDateTime now = ZonedDateTime.now();

                        if (buildJobId == null) {
                            return;
                        }
                        for (String line : logLines) {
                            if (line.isEmpty()) {
                                continue;
                            }
                            BuildLogDTO buildLogEntry = new BuildLogDTO(now, line);
                            buildLogsMap.appendBuildLogEntry(buildJobId, buildLogEntry);
                        }
                    }

                    @Override
                    public void onComplete() {
                        latch.countDown();
                    }

                    @Override
                    public void onError(Throwable throwable) {
                        log.error("Error while executing Docker command: {} on container {}", String.join(" ", command), containerId, throwable);
                        errorRef.set(throwable);
                        latch.countDown();
                    }
                });
            }
            catch (ConflictException e) {
                throw new LocalCIException("Could not execute Docker command: " + String.join(" ", command), e);
            }

            try {
                boolean completed = latch.await(timeoutMinutes, TimeUnit.MINUTES);
                if (!completed) {
                    throw new LocalCIException("Docker command timed out after " + timeoutMinutes + " minutes: " + String.join(" ", command));
                }
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new LocalCIException("Interrupted while executing Docker command: " + String.join(" ", command), e);
            }

            Throwable execError = errorRef.get();
            if (execError != null) {
                throw new LocalCIException("Docker command failed: " + String.join(" ", command), execError);
            }

            try (var inspectCmd = dockerClient.inspectExecCmd(execId)) {
                InspectExecResponse inspectResponse = inspectCmd.exec();
                Long exitCode = inspectResponse.getExitCodeLong();
                return (exitCode != null) ? exitCode.intValue() : -1;
            }
        }
    }

    /**
     * Validates a file path to prevent path traversal attacks and injection.
     * <p>
     * Rejects paths that:
     * <ul>
     * <li>Are null</li>
     * <li>Contain ".." (parent directory traversal)</li>
     * <li>Contain characters outside the allowed set (alphanumeric, underscore, asterisk, dot, slash, hyphen)</li>
     * </ul>
     *
     * @param path the path to validate
     * @throws LocalCIException if the path is invalid or potentially malicious
     */
    private void checkPath(String path) {
        if (path == null || path.contains("..") || !SAFE_CONTAINER_PATH.matcher(path).matches()) {
            throw new LocalCIException("Invalid path: " + path);
        }
    }

    /**
     * Finds a Docker container by its name.
     * <p>
     * Docker container names are prefixed with "/" internally, so this method handles that.
     * Returns null if the container is not found or if Docker is not available.
     *
     * @param containerName the container name (without the "/" prefix)
     * @return the Container object if found, null otherwise
     */
    private Container getContainerForName(String containerName) {
        // When Docker is temporarily unavailable, we skip the container lookup and return null.
        // Any containers left behind will be cleaned up by the scheduled cleanUpContainers() task
        // in BuildAgentDockerService once Docker becomes available again.
        if (!buildAgentConfiguration.isDockerAvailable()) {
            log.debug("Docker is not available. Cannot get container for name {}", containerName);
            return null;
        }
        try (final var listContainerCommand = buildAgentConfiguration.getDockerClient().listContainersCmd().withShowAll(true)) {
            List<Container> containers = listContainerCommand.exec();
            String expectedName = "/" + containerName;
            return containers.stream().filter(container -> container.getNames() != null && container.getNames().length > 0 && expectedName.equals(container.getNames()[0]))
                    .findFirst().orElse(null);
        }
        catch (Exception ex) {
            if (DockerUtil.isDockerNotAvailable(ex)) {
                log.debug("Docker is not available: {}", ex.getMessage());
            }
            else {
                log.error("Failed to get container for name {}: {}", containerName, ex.getMessage());
            }
            return null;
        }
    }

    /**
     * Splits a string by newlines while preserving the newline characters at the end of each segment.
     * <p>
     * Uses a look-behind regex pattern to split after (not before) newline characters.
     * This preserves the newlines in the output, which is useful for log formatting.
     *
     * @param input the string to split
     * @return an array of strings, each potentially ending with a newline character
     */
    private String[] splitBehindNewLines(String input) {
        String newlineLookBehindPattern = "(?<=\\R)";
        return input.split(newlineLookBehindPattern);
    }
}
