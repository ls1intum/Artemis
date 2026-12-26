package de.tum.cit.aet.artemis.buildagent.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_BUILDAGENT;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.buildagent.BuildAgentConfiguration;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;

/** Keeps single-use Gradle containers on this Docker agent. Only the background worker waits for a warm-up. */
@Lazy(false)
@Service
@Profile(PROFILE_BUILDAGENT)
@ConditionalOnExpression("${artemis.continuous-integration.gradle-prewarm.pool-size:0} > 0")
@ConditionalOnProperty(prefix = "artemis.continuous-integration", name = "build-runner", havingValue = "docker", matchIfMissing = true)
public class GradleContainerPoolService {

    private static final Logger log = LoggerFactory.getLogger(GradleContainerPoolService.class);

    // Rotate spares before the Gradle daemon's three-hour default inactivity timeout.
    private static final Duration MAX_IDLE = Duration.ofHours(2);

    private final BuildAgentConfiguration agent;

    private final BuildJobContainerService containers;

    private final ObjectFactory<BuildJobManagementService> jobs;

    private final ObjectFactory<SharedQueueProcessingService> queue;

    private final int size;

    private final String image;

    private final String buildPrefix;

    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("gradle-container-prewarm").factory());

    // A stalled Docker stop must not occupy the preparation worker after the agent resumes.
    private final ExecutorService disposal = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("gradle-container-disposal").factory());

    private final LinkedHashMap<String, Instant> ready = new LinkedHashMap<>();

    /** A registered job may still be cloning or pulling its image. Keep a ready container for it until it reaches claim. */
    private final Set<String> jobsPastClaim = new HashSet<>();

    private final Map<String, Instant> adopted = new HashMap<>();

    private String preparingName;

    private Thread preparingThread;

    private boolean discardPreparation;

    private boolean closed;

    private Instant retryAfter = Instant.MIN;

    public GradleContainerPoolService(BuildAgentConfiguration agent, BuildJobContainerService containers, ObjectFactory<BuildJobManagementService> jobs,
            ObjectFactory<SharedQueueProcessingService> queue, @Value("${artemis.continuous-integration.gradle-prewarm.pool-size:0}") int size,
            @Value("${artemis.continuous-integration.gradle-prewarm.image:}") String image,
            @Value("${artemis.continuous-integration.build-container-prefix:local-ci-}") String buildPrefix) {
        this.agent = agent;
        this.containers = containers;
        this.jobs = jobs;
        this.queue = queue;
        this.image = image.trim();
        this.buildPrefix = buildPrefix;
        // A registry port is not a tag. An untagged name would silently opt the agent into :latest.
        int tag = this.image.lastIndexOf(':');
        boolean hasVersion = tag > this.image.lastIndexOf('/') && tag > 0 && tag < this.image.length() - 1;
        this.size = hasVersion ? Math.max(0, size) : 0;
        if (size > 0 && !hasVersion) {
            log.warn("Set gradle-prewarm.image to an image with an explicit tag or digest to enable Gradle prewarming.");
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    synchronized void start() {
        if (size > 0 && !closed) {
            worker.scheduleWithFixedDelay(() -> maintain(Instant.now()), 0, 5, TimeUnit.SECONDS);
        }
    }

    /** Warms at most one container per pass. The next pass retries a failed preparation. */
    void maintain(Instant now) {
        try {
            String name;
            synchronized (this) {
                if (size == 0 || closed || now.isBefore(retryAfter) || !agent.isDockerAvailable() || queue.getObject().isPaused() || preparingName != null) {
                    return;
                }
                Set<String> running = jobs.getObject().getRunningBuildJobIds();
                jobsPastClaim.retainAll(running);
                if (retireExpired(now) || !running.isEmpty() || ready.size() >= Math.min(size, agent.getThreadPoolSize())) {
                    return;
                }
                name = buildPrefix + "gradle-prewarm-" + UUID.randomUUID();
                preparingName = name;
                preparingThread = Thread.currentThread();
                discardPreparation = false;
            }
            prepare(name);
        }
        catch (RuntimeException e) {
            if (!Thread.currentThread().isInterrupted()) {
                synchronized (this) {
                    retryAfter = now.plusSeconds(60);
                }
                log.warn("Gradle container prewarming failed, retrying in one minute: {}", e.getMessage());
            }
        }
    }

    private void prepare(String name) {
        String id = null;
        try {
            id = containers.prepareGradleContainer(name, image, this::discardIdle);
            synchronized (this) {
                if (!discardPreparation && !closed && !queue.getObject().isPaused() && ready.size() < agent.getThreadPoolSize() - jobs.getObject().getRunningBuildJobIds().size()) {
                    ready.put(id, Instant.now().plus(MAX_IDLE));
                    id = null;
                }
            }
        }
        finally {
            synchronized (this) {
                preparingThread = null;
                preparingName = null;
            }
            if (id != null) {
                discardIdle(id);
            }
        }
    }

    /**
     * Transfers ownership of one ready container to a matching build. All Docker builds call this so a cold build can displace an unused spare.
     *
     * @param config         the job's build configuration
     * @param executionName  the Docker container name of the job
     * @param testRepository the checked-out test repository, or null when its wrapper cannot be verified
     * @return the adopted container ID, or null to use the normal cold path
     */
    public @Nullable String claim(BuildConfig config, String executionName, @Nullable Path testRepository) {
        if (size == 0) {
            return null;
        }
        // Checking the repository can read Git objects from disk. Other builds can claim or bypass a spare during that read.
        boolean compatible = testRepository != null && hasReadyContainer() && matches(config, testRepository);
        String spare;
        synchronized (this) {
            if (closed || !agent.isDockerAvailable() || queue.getObject().isPaused()) {
                return null;
            }
            Set<String> running = jobs.getObject().getRunningBuildJobIds();
            jobsPastClaim.retainAll(running);
            jobsPastClaim.add(executionName.substring(buildPrefix.length()));
            retireExpired(Instant.now());
            spare = !ready.isEmpty() && compatible ? ready.pollFirstEntry().getKey() : null;
            if (spare != null) {
                adopted.put(spare, Instant.now());
            }
            int capacity = agent.getThreadPoolSize();
            while (!ready.isEmpty() && ready.size() > capacity - jobsPastClaim.size()) {
                String id = ready.pollLastEntry().getKey();
                discardIdle(id);
            }
            if (ready.size() >= capacity - running.size()) {
                interruptPreparation();
            }
        }
        if (spare == null) {
            checkCancellation();
            return null;
        }
        try {
            checkCancellation();
            containers.adoptGradleContainer(spare, executionName);
            checkCancellation();
            return spare;
        }
        catch (RuntimeException e) {
            discard(spare);
            release(spare);
            if (e instanceof CancellationException) {
                throw e;
            }
            checkCancellation();
            log.warn("Could not adopt Gradle container {} for {}, using a cold container: {}", spare, executionName, e.getMessage());
            return null;
        }
    }

    private boolean retireExpired(Instant now) {
        boolean expired = false;
        while (!ready.isEmpty() && !ready.firstEntry().getValue().isAfter(now)) {
            String id = ready.pollFirstEntry().getKey();
            discardIdle(id);
            expired = true;
        }
        return expired;
    }

    private synchronized boolean hasReadyContainer() {
        return !closed && !ready.isEmpty();
    }

    private boolean matches(BuildConfig config, Path testRepository) {
        if (!config.gradlePrewarmEligible() || config.programmingLanguage() != ProgrammingLanguage.JAVA || config.projectType() == null || !config.projectType().isGradle()
                || !image.equals(config.dockerImage())) {
            return false;
        }
        try {
            return containers.matchesGradleContainerConfig(config.dockerRunConfig()) && containers.matchesGradleWrapper(testRepository);
        }
        catch (RuntimeException e) {
            log.warn("Could not compare the Gradle container configuration, using a cold container: {}", e.getMessage());
            return false;
        }
    }

    private static void checkCancellation() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException("Docker build interrupted during Gradle container claim");
        }
    }

    /** A Docker listing may predate the rename. The ID carries ownership across the handoff and resets the orphan age to the start of the actual build. */
    synchronized boolean protectsFromCleanup(String id, String dockerName, Instant staleBefore) {
        Instant jobStart = adopted.get(id);
        if (jobStart != null) {
            return !jobStart.isBefore(staleBefore);
        }
        String name = dockerName.startsWith("/") ? dockerName.substring(1) : dockerName;
        return name.equals(preparingName) || ready.containsKey(id);
    }

    /**
     * Forgets a job's adoption after normal cleanup or cancellation.
     *
     * @param id the adopted container ID
     */
    public synchronized void release(String id) {
        adopted.remove(id);
    }

    private void interruptPreparation() {
        if (preparingThread != null && !discardPreparation) {
            discardPreparation = true;
            preparingThread.interrupt();
        }
    }

    private void discardIdle(String id) {
        disposal.execute(() -> discard(id));
    }

    private void discard(String id) {
        try {
            containers.stopUnresponsiveContainer(id);
        }
        catch (RuntimeException e) {
            log.warn("Could not discard Gradle container {}, leaving it for orphan cleanup: {}", id, e.getMessage());
        }
    }

    /** Called with the queue paused and the Docker client still open. Allow up to 30 seconds for queued Docker cleanup before completing the pause. */
    public void drain() {
        drain(Duration.ofSeconds(30));
    }

    void drain(Duration timeout) {
        CompletableFuture<Boolean> drained = new CompletableFuture<>();
        synchronized (this) {
            if (size == 0 || worker.isShutdown()) {
                return;
            }
            interruptPreparation();
            while (!ready.isEmpty()) {
                String id = ready.pollFirstEntry().getKey();
                discardIdle(id);
            }
            // A preparation interrupted above may still return a container. Queue the completion marker after its disposal.
            worker.execute(() -> disposal.execute(() -> drained.complete(true)));
        }
        if (!drained.completeOnTimeout(false, timeout.toMillis(), TimeUnit.MILLISECONDS).join()) {
            log.warn("Timed out draining idle Gradle containers. Pending disposals may finish later and remaining containers are eligible for orphan cleanup.");
        }
    }

    @PreDestroy
    void shutdown() {
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
        }
        drain();
        synchronized (this) {
            // Even after a drain timeout, let the last preparation submit cleanup before closing the disposal queue.
            worker.execute(disposal::shutdown);
            worker.shutdown();
        }
    }
}
