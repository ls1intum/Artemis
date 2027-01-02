package de.tum.cit.aet.artemis.buildagent.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_BUILDAGENT;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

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
import de.tum.cit.aet.artemis.localci.service.DistributedDataAccessService;
import de.tum.cit.aet.artemis.localci.service.GradlePoolSnapshot;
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

    private static final Pattern IMAGE_TAG = Pattern.compile("[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,127}");

    private static final Pattern IMAGE_DIGEST = Pattern.compile("@sha256:[a-f0-9]{64}");

    private record UsageHour(GradleWarmup profile, Instant hour) {
    }

    private record Demand(int count, Instant last) {

        private static final Comparator<Demand> ORDER = Comparator.comparingInt(Demand::count).thenComparing(Demand::last);

        private Demand plus(Demand other) {
            return new Demand(count + other.count, last.isAfter(other.last) ? last : other.last);
        }
    }

    private record Spare(GradleWarmup profile, Instant expires) {
    }

    private final BuildAgentConfiguration agent;

    private final BuildJobContainerService containers;

    private final ObjectFactory<BuildJobManagementService> jobs;

    private final ObjectFactory<SharedQueueProcessingService> queue;

    private final DistributedDataAccessService distributedData;

    private UUID rankingListener;

    @Value("${artemis.continuous-integration.build-agent.short-name}")
    private String agentName = "";

    @Value("${artemis.checked-out-repos-path}")
    private Path checkoutPath = Path.of(".");

    @Value("${artemis.continuous-integration.image-cleanup.disk-space-threshold-mb:2000}")
    private int diskReserveMiB;

    private List<String> ranking = List.of();

    private boolean assigned;

    private final Set<String> assignedElsewhere = new HashSet<>();

    private final Map<String, GradlePoolSnapshot> peers = new HashMap<>();

    private Instant rankingExpires = Instant.MIN;

    private final int size;

    private final List<String> images;

    // One shared pool. Remember only approved settings, never job identifiers or workspace contents.
    private final Map<UsageHour, Demand> recent = new HashMap<>();

    private final String buildPrefix;

    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("gradle-container-prewarm").factory());

    // A slow Docker warmup must not let the agent's capacity expire on the scheduling core.
    private final ScheduledExecutorService announcements = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("gradle-pool-reports").factory());

    // A stalled Docker stop must not occupy the preparation worker after the agent resumes.
    private final ExecutorService disposal = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("gradle-container-disposal").factory());

    // The disposal executor is serial. Finishing the last displaced spare means all earlier replacements have stopped too.
    private CompletableFuture<Void> replacementCleanup = CompletableFuture.completedFuture(null);

    private final LinkedHashMap<String, Spare> ready = new LinkedHashMap<>();

    /** A registered job may still be cloning or pulling its image. Keep a ready container for it until it reaches claim. */
    private final Set<String> jobsPastClaim = new HashSet<>();

    private final Map<String, Instant> adopted = new HashMap<>();

    private String preparingName;

    private Thread preparingThread;

    private boolean discardPreparation;

    private boolean closed;

    private Instant retryAfter = Instant.MIN;

    public GradleContainerPoolService(BuildAgentConfiguration agent, BuildJobContainerService containers, ObjectFactory<BuildJobManagementService> jobs,
            ObjectFactory<SharedQueueProcessingService> queue, DistributedDataAccessService distributedData,
            @Value("${artemis.continuous-integration.gradle-prewarm.pool-size:0}") int size, @Value("${artemis.continuous-integration.gradle-prewarm.image:}") String image,
            @Value("${artemis.continuous-integration.build-container-prefix:local-ci-}") String buildPrefix) {
        this.agent = agent;
        this.containers = containers;
        this.jobs = jobs;
        this.queue = queue;
        this.distributedData = distributedData;
        this.images = Arrays.stream(image.split(",", -1)).map(String::trim).distinct().toList();
        this.buildPrefix = buildPrefix;
        this.size = images.stream().allMatch(GradleContainerPoolService::hasVersion) ? Math.max(0, size) : 0;
        if (size > 0 && this.size == 0) {
            log.warn("Set gradle-prewarm.image to a comma-separated list of images with explicit tags or digests to enable Gradle prewarming.");
        }
    }

    private static boolean hasVersion(String image) {
        // A registry port is not a tag. An untagged name would silently opt the agent into :latest.
        int separator = image.lastIndexOf(':');
        if (separator <= image.lastIndexOf('/') + 1 || image.chars().anyMatch(Character::isWhitespace)) {
            return false;
        }
        if (image.contains("@")) {
            return image.indexOf('@') > 0 && IMAGE_DIGEST.matcher(image.substring(image.indexOf('@'))).matches();
        }
        return IMAGE_TAG.matcher(image.substring(separator + 1)).matches();
    }

    private void expireHistory(Instant now) {
        Instant cutoff = now.minus(Duration.ofHours(24));
        recent.keySet().removeIf(bucket -> !bucket.hour().isAfter(cutoff));
    }

    synchronized void updateRanking(String message, Instant now) {
        if (message.startsWith("pool ")) {
            peers.values().removeIf(pool -> !pool.expires().isAfter(now));
            var pool = GradlePoolSnapshot.parse(message, now);
            if (pool != null && !pool.agent().equals(GradlePoolSnapshot.encodedName(agentName))) {
                peers.put(pool.agent(), pool);
            }
            return;
        }
        String[] fields = message.split(",", 4);
        assignedElsewhere.clear();
        assigned = fields.length == 4 && (fields[3].equals("v1") || fields[3].startsWith("v1 "));
        if (assigned) {
            var local = new ArrayList<String>();
            String name = GradlePoolSnapshot.encodedName(agentName);
            for (String token : fields[3].split(" ")) {
                if (token.length() < 3 || token.charAt(1) != ':' || token.charAt(0) < '0' || token.charAt(0) > '2') {
                    continue;
                }
                String image = fields[token.charAt(0) - '0'];
                if (!images.contains(image)) {
                    continue;
                }
                if (!token.substring(2).equals(name)) {
                    assignedElsewhere.add(image);
                }
                else if (local.size() < size) {
                    local.add(image);
                }
            }
            ranking = local;
        }
        else {
            ranking = Arrays.stream(fields).limit(3).filter(images::contains).distinct().toList();
        }
        rankingExpires = now.plus(Duration.ofMinutes(10));
    }

    /**
     * The claim still verifies the checkout, wrapper, image and Docker configuration.
     *
     * @param config the build settings of the job at the head of the queue
     * @return whether a peer recently reported a compatible spare and this agent has none
     */
    public synchronized boolean yieldToWarmAgent(BuildConfig config) {
        Instant now = Instant.now();
        if (!now.isBefore(rankingExpires) || !config.gradlePrewarmEligible() || !assignedElsewhere.contains(config.dockerImage())) {
            return false;
        }
        // The wrapper is only known after checkout. Match the image and script profile here.
        var expected = GradleWarmup.forJob(config, GradleWarmup.initial(config.dockerImage()).wrapper());
        if (expected == null
                || peers.values().stream().noneMatch(peer -> peer.expires().isAfter(now) && peer.ready().contains((expected.tuned() ? "+" : "-") + expected.image()))) {
            return false;
        }
        return ready.values().stream()
                .noneMatch(spare -> spare.expires().isAfter(now) && spare.profile().image().equals(expected.image()) && spare.profile().tuned() == expected.tuned());
    }

    /** Rank approved images by demand, then select the most common compatible profile on each. */
    private List<GradleWarmup> targets(Instant now, int capacity) {
        expireHistory(now);
        Map<GradleWarmup, Demand> profiles = new HashMap<>();
        Map<String, Demand> totals = new HashMap<>();
        recent.forEach((bucket, demand) -> {
            profiles.merge(bucket.profile(), demand, Demand::plus);
            totals.merge(bucket.profile().image(), demand, Demand::plus);
        });
        Map<String, GradleWarmup> best = new HashMap<>();
        profiles.forEach((profile, demand) -> best.merge(profile.image(), profile, (previous, next) -> Demand.ORDER.compare(profiles.get(previous), demand) > 0 ? previous : next));
        // The core can select an image before this agent has seen it. Only local observations supply wrapper and JVM settings.
        if (assigned && now.isBefore(rankingExpires)) {
            return new ArrayList<>(ranking.stream().limit(capacity).map(image -> best.getOrDefault(image, GradleWarmup.initial(image))).toList());
        }
        var candidates = now.isBefore(rankingExpires) && !ranking.isEmpty() ? ranking.stream().map(image -> best.getOrDefault(image, GradleWarmup.initial(image)))
                : best.values().stream()
                        .sorted(Comparator.comparing((GradleWarmup profile) -> totals.get(profile.image()), Demand.ORDER.reversed()).thenComparing(GradleWarmup::image));
        var selected = new ArrayList<>(candidates.limit(Math.min(3, capacity)).toList());
        if (selected.isEmpty() && capacity > 0) {
            selected.add(GradleWarmup.initial(images.getFirst()));
        }
        while (selected.size() < capacity) {
            selected.add(selected.getFirst());
        }
        return selected;
    }

    @EventListener(ApplicationReadyEvent.class)
    synchronized void start() {
        if (size > 0 && !closed) {
            try {
                rankingListener = distributedData.getGradleImageRankingTopic().addMessageListener(message -> updateRanking(message, Instant.now()));
            }
            catch (RuntimeException e) {
                log.warn("Cannot subscribe to Gradle image rankings, using local demand: {}", e.getMessage());
            }
            worker.scheduleWithFixedDelay(() -> maintain(Instant.now()), 0, 5, TimeUnit.SECONDS);
            announcements.scheduleWithFixedDelay(this::announcePool, 0, 5, TimeUnit.SECONDS);
        }
    }

    private void announcePool() {
        try {
            String message;
            synchronized (this) {
                if (closed || queue.getObject().isPaused() || !agent.isDockerAvailable()) {
                    return;
                }
                Instant now = Instant.now();
                var profiles = ready.values().stream().filter(spare -> spare.expires().isAfter(now)).map(Spare::profile)
                        .map(profile -> (profile.tuned() ? "+" : "-") + profile.image()).toList();
                message = GradlePoolSnapshot.announcement(agentName, Math.min(size, agent.getThreadPoolSize()), images, profiles);
            }
            distributedData.getGradleImageRankingTopic().publish(message);
        }
        catch (RuntimeException e) {
            log.debug("Cannot advertise Gradle capacity", e);
        }
    }

    // A daemon used about 330 MiB in the template benchmark. Budget 512 MiB per additional spare and leave 512 MiB free.
    static int additionalSpares(long availableKiB) {
        return (int) (availableKiB / (512 * 1024)) - 1;
    }

    private int resourceHeadroom() {
        try {
            Path directory = checkoutPath.toAbsolutePath();
            while (directory != null && !Files.exists(directory)) {
                directory = directory.getParent();
            }
            if (directory == null || Files.getFileStore(directory).getUsableSpace() < diskReserveMiB * 1024L * 1024L) {
                return -1;
            }
            Path memory = Path.of("/proc/meminfo");
            if (Files.exists(memory)) {
                try (var lines = Files.lines(memory)) {
                    return lines.filter(line -> line.startsWith("MemAvailable:")).mapToInt(line -> additionalSpares(Long.parseLong(line.split("\\s+")[1]))).findFirst().orElse(-1);
                }
            }
            return size;
        }
        catch (IOException e) {
            log.debug("Cannot check Gradle warmup capacity", e);
            return -1;
        }
    }

    /** Start replacing a consumed spare as soon as the last job finishes. The worker checks capacity and idleness again. */
    public synchronized void replenish() {
        if (size > 0 && !closed && preparingName == null) {
            worker.execute(() -> maintain(Instant.now()));
        }
    }

    /** Warms at most one container per pass. The next pass retries a failed preparation. */
    void maintain(Instant now) {
        try {
            String name;
            GradleWarmup target;
            int headroom = resourceHeadroom();
            synchronized (this) {
                if (size == 0 || closed || now.isBefore(retryAfter) || !agent.isDockerAvailable() || queue.getObject().isPaused() || preparingName != null) {
                    return;
                }
                Set<String> running = jobs.getObject().getRunningBuildJobIds();
                jobsPastClaim.retainAll(running);
                if (retireExpired(now) || !running.isEmpty()) {
                    return;
                }
                int capacity = headroom < 0 ? 0 : Math.min(size, Math.min(agent.getThreadPoolSize(), ready.size() + headroom));
                var missing = targets(now, capacity);
                ready.entrySet().removeIf(entry -> {
                    if (missing.remove(entry.getValue().profile())) {
                        return false;
                    }
                    replacementCleanup = CompletableFuture.runAsync(() -> discard(entry.getKey()), disposal);
                    return true;
                });
                if (missing.isEmpty() || !replacementCleanup.isDone()) {
                    return;
                }
                target = missing.getFirst();
                name = buildPrefix + "gradle-prewarm-" + UUID.randomUUID();
                preparingName = name;
                preparingThread = Thread.currentThread();
                discardPreparation = false;
            }
            prepare(name, target);
        }
        catch (RuntimeException e) {
            if (!Thread.currentThread().isInterrupted()) {
                synchronized (this) {
                    discardIdleContainers();
                    retryAfter = now.plusSeconds(60);
                }
                log.warn("Gradle container prewarming failed, retrying in one minute: {}", e.getMessage());
            }
        }
    }

    private void prepare(String name, GradleWarmup target) {
        String id = null;
        try {
            id = containers.prepareGradleContainer(name, target, this::discardIdle);
            synchronized (this) {
                if (!discardPreparation && !closed && !queue.getObject().isPaused() && ready.size() < agent.getThreadPoolSize() - jobs.getObject().getRunningBuildJobIds().size()) {
                    ready.put(id, new Spare(target, Instant.now().plus(MAX_IDLE)));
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
        GradleWarmup requested = testRepository == null ? null : profile(config, testRepository);
        String spare;
        synchronized (this) {
            if (closed || !agent.isDockerAvailable() || queue.getObject().isPaused()) {
                return null;
            }
            Set<String> running = jobs.getObject().getRunningBuildJobIds();
            jobsPastClaim.retainAll(running);
            jobsPastClaim.add(executionName.substring(buildPrefix.length()));
            Instant now = Instant.now();
            retireExpired(now);
            if (requested != null) {
                var hour = new UsageHour(requested, now.truncatedTo(ChronoUnit.HOURS));
                if (!recent.containsKey(hour)) {
                    expireHistory(now);
                }
                recent.merge(hour, new Demand(1, now), Demand::plus);
            }
            spare = ready.entrySet().stream().filter(entry -> entry.getValue().profile().equals(requested)).map(Map.Entry::getKey).findFirst().orElse(null);
            if (spare != null) {
                ready.remove(spare);
                adopted.put(spare, now);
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
        while (!ready.isEmpty() && !ready.firstEntry().getValue().expires().isAfter(now)) {
            String id = ready.pollFirstEntry().getKey();
            discardIdle(id);
            expired = true;
        }
        return expired;
    }

    private @Nullable GradleWarmup profile(BuildConfig config, Path testRepository) {
        if (!config.gradlePrewarmEligible() || config.programmingLanguage() != ProgrammingLanguage.JAVA || config.projectType() == null || !config.projectType().isGradle()
                || config.sequentialTestRunsEnabled() || !images.contains(config.dockerImage())) {
            return null;
        }
        try {
            if (!containers.matchesGradleContainerConfig(config.dockerRunConfig())) {
                return null;
            }
            var wrapper = containers.gradleWrapper(testRepository);
            return wrapper == null ? null : GradleWarmup.forJob(config, wrapper);
        }
        catch (RuntimeException e) {
            log.warn("Could not compare the Gradle container configuration, using a cold container: {}", e.getMessage());
            return null;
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

    /** Disk cleanup can release all unclaimed containers without interrupting an actual build. */
    synchronized void discardIdleContainers() {
        interruptPreparation();
        while (!ready.isEmpty()) {
            discardIdle(ready.pollFirstEntry().getKey());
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
            discardIdleContainers();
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
        announcements.shutdownNow();
        if (rankingListener != null) {
            try {
                distributedData.getGradleImageRankingTopic().removeMessageListener(rankingListener);
            }
            catch (RuntimeException e) {
                log.warn("Cannot unsubscribe from Gradle image rankings: {}", e.getMessage());
            }
        }
        drain();
        synchronized (this) {
            // Even after a drain timeout, let the last preparation submit cleanup before closing the disposal queue.
            worker.execute(disposal::shutdown);
            worker.shutdown();
        }
    }
}
