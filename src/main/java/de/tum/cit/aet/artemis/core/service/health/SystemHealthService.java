package de.tum.cit.aet.artemis.core.service.health;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import jakarta.annotation.PreDestroy;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.CompositeHealthContributor;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthContributor;
import org.springframework.boot.health.contributor.HealthContributors;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.dto.health.HealthGroupDTO;
import de.tum.cit.aet.artemis.core.dto.health.HealthMetricDTO;
import de.tum.cit.aet.artemis.core.dto.health.ServiceHealthDTO;
import de.tum.cit.aet.artemis.core.dto.health.SystemHealthOverviewDTO;
import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;

/**
 * Collects the health indicators of this node into the overview that the administrator sees on the health page, and keeps the short history behind it.
 * <p>
 * <b>Status.</b> A service is {@code UP}, {@code DEGRADED} (an optional external system is not available, the core is not affected), {@code DOWN} (a critical
 * component does not work) or {@code UNKNOWN}. The overall status is the worst of the services, where {@code UNKNOWN} does not count as a problem.
 * <p>
 * <b>History.</b> Every {@link #SAMPLE_INTERVAL} the {@link SystemHealthScheduleService} records the status of every service into a distributed map. The overview reads the last
 * {@link #HISTORY_SIZE} entries from it, so that every node shows the same history regardless of which node recorded it, and a restart of one node does not erase it.
 * The entries expire on their own, so nothing needs to be cleaned up.
 * <p>
 * <b>Snapshot.</b> Checking every service can take as long as {@link #CHECK_TIMEOUT} when an external system hangs. The sampler and every live check therefore also store the
 * complete result of the services of the cluster (status, version, metrics, details, response time) as one entry of a distributed map, and the health page is answered from
 * that entry. The services that describe only the node that answers are never taken from it, they are cheap and checked on every request. The age of the snapshot is part of
 * the response, so that the client can decide whether it is worth a live check.
 */
@Lazy
@Service
@Profile(PROFILE_CORE)
public class SystemHealthService {

    private static final Logger log = LoggerFactory.getLogger(SystemHealthService.class);

    /** The status of a service in a minute in which nothing was recorded. */
    public static final String NO_DATA = "NO_DATA";

    /** How often the status is recorded, which is also how much time one entry of the history covers. */
    public static final Duration SAMPLE_INTERVAL = Duration.ofMinutes(1);

    /** How many entries the history shows, 30 minutes with the interval above. */
    public static final int HISTORY_SIZE = 30;

    static final String STATUS_UP = "UP";

    static final String STATUS_DEGRADED = "DEGRADED";

    private static final String DISK_SPACE = "diskSpace";

    static final String STATUS_DOWN = "DOWN";

    static final String STATUS_UNKNOWN = "UNKNOWN";

    private static final Set<String> KNOWN_STATUSES = Set.of(STATUS_UP, STATUS_DEGRADED, STATUS_DOWN, STATUS_UNKNOWN);

    static final String HISTORY_MAP_NAME = "systemHealthHistory";

    static final String SNAPSHOT_MAP_NAME = "systemHealthSnapshot";

    static final String SNAPSHOT_KEY = "latest";

    /** How long a snapshot is served. A snapshot is replaced every {@link #SAMPLE_INTERVAL}, so one that expires means that nothing has been checking for a while. */
    static final Duration SNAPSHOT_TTL = Duration.ofMinutes(5);

    /** How far the clock of another node may be ahead of this one before its snapshot is not believed. A time further ahead can be neither fresh nor newer. */
    static final Duration CLOCK_TOLERANCE = Duration.ofSeconds(5);

    /** The share of a check's time that the lookup of the snapshot may take at most (one part in this many), so that the live check that follows it keeps its own time. */
    private static final int SNAPSHOT_READ_SHARE = 4;

    /** Entries outlive the shown history by a few intervals, so that a late sample or a clock that differs a little between the nodes does not leave a gap. */
    private static final Duration HISTORY_TTL = SAMPLE_INTERVAL.multipliedBy(HISTORY_SIZE + 5L);

    private static final String ENTRY_SEPARATOR = ";";

    private static final String KEY_VALUE_SEPARATOR = "=";

    private static final String DEFAULT_GROUP = "other";

    /** How long all checks may take together. An indicator that has not answered by then is reported as {@code DOWN}, so one hanging system cannot stall the page. */
    static final Duration CHECK_TIMEOUT = Duration.ofSeconds(10);

    /**
     * The services that describe the node that answers and not the cluster. Another node recorded the history, so it would show the state of that node next to the live
     * status of this one. These services therefore show no history.
     */
    /** The external systems that Artemis can work without. A failure of one of them degrades the system, it does not take it down. */
    private static final Set<String> OPTIONAL_SERVICES = Set.of("pyris", "athena", "logos", "weaviate", "hyperionGenerationCapacity", "hermes", "apollon", "plantuml", "examPdf",
            "sharing", "jplagWorker");

    private static final Set<String> NODE_LOCAL_SERVICES = Set.of(DISK_SPACE, "websocketBroker", "plantuml", "ssl", "ping", "livenessState", "readinessState");

    /**
     * The group of every known service, in the order that the services are shown in. A service that is not listed here (a new indicator that nobody has assigned yet)
     * is shown in the {@link #DEFAULT_GROUP} behind the others.
     */
    private static final Map<String, List<String>> GROUPS = Map.of("infrastructure",
            List.of("db", "redis", "websocketBroker", DISK_SPACE, "ping", "ssl", "livenessState", "readinessState"), "build", List.of("continuousIntegrationServer"),
            "intelligence", List.of("pyris", "athena", "logos", "weaviate", "hyperionGenerationCapacity"), "integrations",
            List.of("mail", "hermes", "apollon", "plantuml", "examPdf", "sharing", "jplagWorker"));

    /** The order in which the groups are shown. */
    private static final List<String> GROUP_ORDER = List.of("infrastructure", "build", "intelligence", "integrations", DEFAULT_GROUP);

    /** The order in which the services are shown: by group, then by the position in the group, then by name. */
    private static final Comparator<String> DISPLAY_ORDER = Comparator.comparingInt((String key) -> GROUP_ORDER.indexOf(groupOf(key)))
            .thenComparingInt(SystemHealthService::positionInGroup).thenComparing(Comparator.naturalOrder());

    private final HealthContributorRegistry healthContributorRegistry;

    private final DistributedMap<Long, String> history;

    private final DistributedMap<String, String> snapshots;

    private final JsonMapper jsonMapper;

    private final Duration checkTimeout;

    /** Runs the checks side by side, so that the time of a check is the time of the slowest indicator and not the sum of all. */
    private final ExecutorService checkExecutor = Executors.newVirtualThreadPerTaskExecutor();

    @Autowired
    public SystemHealthService(HealthContributorRegistry healthContributorRegistry, DistributedDataProvider distributedDataProvider, JsonMapper jsonMapper) {
        this(healthContributorRegistry, distributedDataProvider, jsonMapper, CHECK_TIMEOUT);
    }

    SystemHealthService(HealthContributorRegistry healthContributorRegistry, DistributedDataProvider distributedDataProvider, JsonMapper jsonMapper, Duration checkTimeout) {
        this.healthContributorRegistry = healthContributorRegistry;
        this.history = distributedDataProvider.getExpiringMap(HISTORY_MAP_NAME, HISTORY_TTL);
        this.snapshots = distributedDataProvider.getExpiringMap(SNAPSHOT_MAP_NAME, SNAPSHOT_TTL);
        this.jsonMapper = jsonMapper;
        this.checkTimeout = checkTimeout;
    }

    @PreDestroy
    void shutdown() {
        checkExecutor.shutdownNow();
    }

    /**
     * Returns the overview of all services together with the recorded history.
     *
     * @param live {@code true} to check every service now; {@code false} to answer from the latest stored check if there is one, which is checked live only for the services of
     *                 this node, and to check every service now if there is none
     * @return the overview for the health page
     */
    public SystemHealthOverviewDTO getOverview(boolean live) {
        return getOverview(Instant.now(), live);
    }

    SystemHealthOverviewDTO getOverview(Instant now, boolean live) {
        // Everything that waits for the distributed data shares this one deadline, so that a hanging distributed data cannot add one wait to the next
        long started = System.nanoTime();
        long deadline = started + checkTimeout.toNanos();
        long currentSlot = slotOf(now);
        // The current minute is read after the checks, because a sample may be recorded while they run
        Future<Map<Long, Map<String, String>>> readingHistory = startReading(() -> readHistory(currentSlot - HISTORY_SIZE + 1, currentSlot - 1));
        Optional<StoredSnapshot> snapshot = live ? Optional.empty()
                : awaitRead(startReading(this::readSnapshot), started + checkTimeout.toNanos() / SNAPSHOT_READ_SHARE, Optional.empty(), "health snapshot");
        // The services of a snapshot must be the ones of this node. If a service is missing, it would not show up, and if one is too many, it would show a service that is not
        // here.
        Set<String> clusterKeys = clusterServiceKeys();
        snapshot = snapshot.filter(stored -> isServable(stored, now) && clusterKeys.equals(clusterKeysOf(stored)));
        List<ServiceHealthDTO> clusterServices;
        List<ServiceHealthDTO> nodeServices;
        Instant checkedAt;
        Future<?> storing = null;
        if (snapshot.isPresent()) {
            // The snapshot may come from another node, whose own services are not the ones of this node
            clusterServices = snapshot.get().services().stream().filter(service -> !NODE_LOCAL_SERVICES.contains(service.key())).toList();
            nodeServices = checkAll(NODE_LOCAL_SERVICES::contains).stream().map(service -> toDto(service, List.of())).toList();
            checkedAt = Instant.ofEpochMilli(snapshot.get().checkedAtEpochMs());
        }
        else {
            List<CheckedIndicator> checked = checkAll();
            // The services are checked and shown even if the distributed data do not answer, so the write is waited for only as long as the deadline allows (see below).
            storing = startStoring(checked, now);
            clusterServices = checked.stream().filter(service -> !NODE_LOCAL_SERVICES.contains(service.key())).map(service -> toDto(service, List.of())).toList();
            nodeServices = checked.stream().filter(service -> NODE_LOCAL_SERVICES.contains(service.key())).map(service -> toDto(service, List.of())).toList();
            checkedAt = now;
        }
        // What is started after the checks shares one more deadline, and runs at the same time. A check that used all the time still leaves a short time for it, because a write
        // that is cancelled before it has started would leave no snapshot.
        Future<Map<Long, Map<String, String>>> readingCurrentMinute = startReading(() -> readHistory(currentSlot, currentSlot));
        long afterChecks = withGrace(deadline);
        if (storing != null) {
            awaitRead(storing, afterChecks, null, "health snapshot write");
        }
        Map<Long, Map<String, String>> recorded = awaitRead(readingHistory, deadline, new LinkedHashMap<>(), "health history");
        recorded.putAll(awaitRead(readingCurrentMinute, afterChecks, Map.of(), "health history of the current minute"));
        // The age is the one at the time of the answer, so it includes what this request spent waiting. It is not negative for a snapshot written by a node whose clock is ahead.
        // A live check was just made.
        Instant answeredAt = now.plusNanos(System.nanoTime() - started);
        int ageSeconds = snapshot.isPresent() ? (int) Math.max(0, Duration.between(checkedAt, answeredAt).toSeconds()) : 0;
        if (slotOf(checkedAt) == currentSlot) {
            // The current minute may be recorded already, from a check that is up to a minute old. The newest bar shows the worse of that and of what was just measured, so
            // that it never shows a better status than the one above it. It may still show an earlier failure of the same minute after the service has recovered.
            // The result of an older check says nothing about the current minute, so it is not merged into it.
            Map<String, String> measured = new LinkedHashMap<>();
            clusterServices.forEach(service -> measured.put(service.key(), service.status()));
            recorded.merge(currentSlot, measured, SystemHealthService::worseOfEach);
        }

        List<ServiceHealthDTO> services = new ArrayList<>();
        clusterServices.forEach(service -> services.add(service.withHistory(historyOf(service.key(), currentSlot, recorded))));
        services.addAll(nodeServices);
        services.sort(Comparator.comparing(ServiceHealthDTO::key, DISPLAY_ORDER));
        return buildOverview(services, checkedAt, ageSeconds);
    }

    /**
     * Checks every service and stores the result as the entry of the current minute, and as the snapshot. Called by the {@link SystemHealthScheduleService}.
     */
    void recordSample() {
        recordSample(Instant.now());
    }

    void recordSample(Instant now) {
        List<CheckedIndicator> checked = checkAll();
        history.put(slotOf(now), encode(statusByKey(checked)));
        awaitRead(startStoring(checked, now), System.nanoTime() + checkTimeout.toNanos(), null, "health snapshot write");
    }

    /** The deadline, or a short time from now if the deadline has passed or is about to. What is started after the checks still gets this time, and it is cancelled after it. */
    private long withGrace(long deadlineNanos) {
        return Math.max(deadlineNanos, System.nanoTime() + checkTimeout.toNanos() / 10);
    }

    private List<CheckedIndicator> checkAll() {
        return checkAll(name -> true);
    }

    private List<CheckedIndicator> checkAll(Predicate<String> include) {
        List<HealthContributors.Entry> entries = new ArrayList<>();
        healthContributorRegistry.forEach(entry -> {
            if (include.test(entry.name())) {
                entries.add(entry);
            }
        });
        Map<String, Future<CheckedIndicator>> running = new LinkedHashMap<>();
        for (HealthContributors.Entry entry : entries) {
            running.put(entry.name(), checkExecutor.submit(() -> check(entry.name(), entry.contributor())));
        }
        long deadline = System.nanoTime() + checkTimeout.toNanos();
        List<CheckedIndicator> result = new ArrayList<>();
        running.forEach((name, future) -> result.add(resultOf(name, future, deadline)));
        result.sort(Comparator.comparing(CheckedIndicator::key, DISPLAY_ORDER));
        return result;
    }

    private CheckedIndicator resultOf(String name, Future<CheckedIndicator> future, long deadline) {
        try {
            CheckedIndicator answer = future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            // All checks start together, so a check that took longer than the deadline finished too late, even if it was collected before this thread noticed
            return answer.responseTimeMs() > checkTimeout.toMillis() ? unanswered(name) : answer;
        }
        catch (TimeoutException _) {
            future.cancel(true);
            return unanswered(name);
        }
        catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            return new CheckedIndicator(name, Health.unknown().withDetail("error", "The check was interrupted").build(), 0);
        }
        catch (ExecutionException e) {
            // check() reports what an indicator throws, so this is something that it could not handle
            log.warn("Health check of {} failed unexpectedly", name, e);
            return new CheckedIndicator(name, Health.down(e.getCause() != null ? e.getCause() : e).build(), 0);
        }
    }

    private CheckedIndicator unanswered(String name) {
        log.warn("Health check of {} did not answer within {}", name, checkTimeout);
        // An optional system that does not answer is degraded, like it is on /management/health, where its own, longer timeout ends in DEGRADED as well
        Health.Builder health = OPTIONAL_SERVICES.contains(name) ? Health.status(ConnectorHealth.DEGRADED) : Health.down();
        return new CheckedIndicator(name, health.withDetail("error", "No answer within " + checkTimeout.toSeconds() + " seconds").build(), checkTimeout.toMillis());
    }

    private static CheckedIndicator check(String name, HealthContributor contributor) {
        long start = System.nanoTime();
        Health health;
        try {
            health = healthOf(contributor);
        }
        catch (RuntimeException | LinkageError e) {
            // An indicator that throws must not take the whole page down, it is reported as a service that does not work
            log.warn("Health check of {} failed: {}", name, e.getMessage());
            health = Health.down(e).build();
        }
        long millis = Duration.ofNanos(System.nanoTime() - start).toMillis();
        return new CheckedIndicator(name, health, millis);
    }

    private static Health healthOf(HealthContributor contributor) {
        return switch (contributor) {
            case HealthIndicator indicator -> indicator.health();
            case CompositeHealthContributor composite -> {
                // A composite has no status of its own, it is as good as its worst member and lists its members as details
                Map<String, Object> members = new LinkedHashMap<>();
                String worst = STATUS_UP;
                for (HealthContributors.Entry member : composite) {
                    Health memberHealth = healthOf(member.contributor());
                    String memberStatus = normalize(memberHealth.getStatus());
                    members.put(member.name(), memberStatus);
                    worst = worse(worst, memberStatus);
                }
                yield Health.status(worst).withDetails(members).build();
            }
        };
    }

    private static Map<String, String> statusByKey(List<CheckedIndicator> checked) {
        Map<String, String> result = new LinkedHashMap<>();
        checked.forEach(service -> result.put(service.key(), normalize(service.health().getStatus())));
        return result;
    }

    private SystemHealthOverviewDTO buildOverview(List<ServiceHealthDTO> services, Instant checkedAt, int ageSeconds) {
        Map<String, List<ServiceHealthDTO>> byGroup = new LinkedHashMap<>();
        services.forEach(service -> byGroup.computeIfAbsent(service.group(), group -> new ArrayList<>()).add(service));
        List<HealthGroupDTO> groups = new ArrayList<>();
        for (String groupId : GROUP_ORDER) {
            List<ServiceHealthDTO> groupServices = byGroup.get(groupId);
            if (groupServices != null) {
                groups.add(new HealthGroupDTO(groupId, worstOf(groupServices), groupServices));
            }
        }
        long degraded = services.stream().filter(service -> STATUS_DEGRADED.equals(service.status())).count();
        long down = services.stream().filter(service -> STATUS_DOWN.equals(service.status())).count();
        long unknown = services.stream().filter(service -> STATUS_UNKNOWN.equals(service.status())).count();
        String overall = STATUS_UP;
        if (down > 0) {
            overall = STATUS_DOWN;
        }
        else if (degraded > 0) {
            overall = STATUS_DEGRADED;
        }
        return new SystemHealthOverviewDTO(overall, services.size(), (int) degraded, (int) down, (int) unknown, checkedAt, (int) SAMPLE_INTERVAL.toSeconds(), groups, ageSeconds);
    }

    private static String worstOf(List<ServiceHealthDTO> services) {
        String worst = STATUS_UP;
        for (ServiceHealthDTO service : services) {
            worst = worse(worst, service.status());
        }
        return worst;
    }

    private ServiceHealthDTO toDto(CheckedIndicator service, List<String> serviceHistory) {
        Health health = service.health();
        Map<String, Object> details = new LinkedHashMap<>(health.getDetails());
        String product = stringDetail(details.remove(HealthDetails.PRODUCT));
        String version = HealthDetails.sanitizeVersion(stringDetail(details.remove(HealthDetails.VERSION))).orElse(null);
        String url = HealthDetails.displayUrl(stringDetail(details.remove(HealthDetails.URL)));
        List<HealthMetricDTO> metrics = new ArrayList<>();
        if (details.remove(HealthDetails.METRICS) instanceof Collection<?> reported) {
            reported.stream().filter(HealthMetricDTO.class::isInstance).map(HealthMetricDTO.class::cast).forEach(metrics::add);
        }
        // The indicators of Spring Boot do not know our conventions, so what they report is translated here
        switch (service.key()) {
            case DISK_SPACE -> diskSpaceMetric(details).ifPresent(metrics::add);
            case "mail" -> {
                product = product != null ? product : "SMTP";
                url = url != null ? url : HealthDetails.displayUrl(stringDetail(details.remove("location")));
            }
            case "db" -> product = product != null ? product : stringDetail(details.remove("database"));
            default -> {
                // nothing to translate
            }
        }
        Map<String, Object> shownDetails = new LinkedHashMap<>();
        details.forEach((name, value) -> shownDetails.put(name, sanitizeValue(value)));
        return new ServiceHealthDTO(service.key(), groupOf(service.key()), normalize(health.getStatus()), product, version, url, service.responseTimeMs(), List.copyOf(metrics),
                shownDetails, serviceHistory);
    }

    private static Optional<HealthMetricDTO> diskSpaceMetric(Map<String, Object> details) {
        if (details.get("total") instanceof Number total && details.get("free") instanceof Number free && total.longValue() > 0) {
            return Optional.of(HealthMetricDTO.bytes(DISK_SPACE, total.longValue() - free.longValue(), total.longValue()));
        }
        return Optional.empty();
    }

    // ---- history ----------------------------------------------------------------------------------------------------

    private static long slotOf(Instant instant) {
        return instant.toEpochMilli() / SAMPLE_INTERVAL.toMillis();
    }

    private <T> Future<T> startReading(Callable<T> reading) {
        return checkExecutor.submit(reading);
    }

    /**
     * Waits for a read of the distributed data, but not beyond the deadline. Connecting to the distributed data can take much longer than a failure that is reported at once, and
     * the live status, which is what an administrator needs during an outage, must not wait for it. What is not there in time is treated as not there.
     */
    private <T> T awaitRead(Future<T> running, long deadlineNanos, T unavailable, String what) {
        try {
            return running.get(Math.max(0, deadlineNanos - System.nanoTime()), TimeUnit.NANOSECONDS);
        }
        catch (TimeoutException _) {
            running.cancel(true);
            log.warn("The {} was not available within {}", what, checkTimeout);
        }
        catch (InterruptedException _) {
            Thread.currentThread().interrupt();
        }
        catch (ExecutionException e) {
            log.warn("The {} could not be read: {}", what, e.getMessage());
        }
        return unavailable;
    }

    private Optional<StoredSnapshot> readSnapshot() {
        try {
            String stored = snapshots.get(SNAPSHOT_KEY);
            return stored == null ? Optional.empty() : Optional.of(jsonMapper.readValue(stored, StoredSnapshot.class));
        }
        catch (RuntimeException e) {
            // The snapshot is a convenience. Without it the services are checked now.
            log.warn("The health snapshot could not be read: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Whether a stored snapshot can be shown. It is valid JSON, but another version of Artemis may have written it, or it may be damaged, so what the page relies on is
     * checked, and a time that is not within {@link #SNAPSHOT_TTL} of now is not believed. Without this, the answer would be an error and not the live check.
     */
    private static boolean isServable(StoredSnapshot snapshot, Instant now) {
        // A group that is not the one of the service would drop the service from the page
        // The status is one of the four of the page, which a live check reduces to as well, and no service of the cluster is there twice
        boolean complete = snapshot.services() != null && snapshot.services().stream().allMatch(service -> service != null && service.key() != null && service.group() != null
                && service.status() != null && service.group().equals(groupOf(service.key())) && KNOWN_STATUSES.contains(service.status()));
        if (complete) {
            List<String> clusterKeys = snapshot.services().stream().map(ServiceHealthDTO::key).filter(key -> !NODE_LOCAL_SERVICES.contains(key)).toList();
            complete = new HashSet<>(clusterKeys).size() == clusterKeys.size();
        }
        // not negative, so that the difference to now cannot overflow. A time that is ahead of this node by more than the tolerance is not believed, it would look fresh for longer
        // than it is, and would suppress the results of the checks that are made after it.
        boolean plausibleTime = snapshot.checkedAtEpochMs() >= 0 && snapshot.checkedAtEpochMs() - now.toEpochMilli() <= CLOCK_TOLERANCE.toMillis()
                && now.toEpochMilli() - snapshot.checkedAtEpochMs() <= SNAPSHOT_TTL.toMillis();
        return complete && plausibleTime;
    }

    private Future<?> startStoring(List<CheckedIndicator> checked, Instant now) {
        return checkExecutor.submit(() -> storeSnapshot(checked, now));
    }

    private Set<String> clusterServiceKeys() {
        Set<String> keys = new HashSet<>();
        healthContributorRegistry.forEach(entry -> {
            if (!NODE_LOCAL_SERVICES.contains(entry.name())) {
                keys.add(entry.name());
            }
        });
        return keys;
    }

    private static Set<String> clusterKeysOf(StoredSnapshot snapshot) {
        return snapshot.services().stream().map(ServiceHealthDTO::key).filter(key -> !NODE_LOCAL_SERVICES.contains(key)).collect(Collectors.toSet());
    }

    private void storeSnapshot(List<CheckedIndicator> checked, Instant now) {
        try {
            // A check that was made earlier but finished later, for example because an indicator was slow, must not replace the result of a check that was made after it. The
            // comparison is not atomic, but the checks that can overtake each other are seconds apart and not within the time of one read.
            // A time that is ahead of the start of this check by more than the tolerance is not newer, it comes from a node whose clock differs. It is compared with the start
            // and not with the end, because the longer the check took, the nearer such a time would come, and it would hide the result of a check that was slow.
            if (readSnapshot().filter(stored -> isServable(stored, now) && stored.checkedAtEpochMs() > now.toEpochMilli()).isPresent()) {
                return;
            }
            List<ServiceHealthDTO> services = checked.stream().filter(service -> !NODE_LOCAL_SERVICES.contains(service.key())).map(service -> toDto(service, List.of())).toList();
            snapshots.put(SNAPSHOT_KEY, jsonMapper.writeValueAsString(new StoredSnapshot(now.toEpochMilli(), services)));
        }
        catch (RuntimeException e) {
            // Without a snapshot the next request checks the services itself
            log.warn("The health snapshot could not be stored: {}", e.getMessage());
        }
    }

    private Map<Long, Map<String, String>> readHistory(long firstSlot, long lastSlot) {
        Set<Long> slots = LongStream.rangeClosed(firstSlot, lastSlot).boxed().collect(Collectors.toCollection(HashSet::new));
        Map<Long, Map<String, String>> result = new LinkedHashMap<>();
        try {
            Map<Long, String> stored = history.getAll(slots);
            stored.forEach((slot, encoded) -> {
                if (encoded != null) {
                    result.put(slot, decode(encoded));
                }
            });
        }
        catch (RuntimeException e) {
            // The history is a convenience. If the distributed data are not reachable, the page still shows the current status.
            log.warn("The health history could not be read: {}", e.getMessage());
        }
        return result;
    }

    private static List<String> historyOf(String key, long currentSlot, Map<Long, Map<String, String>> recorded) {
        List<String> result = new ArrayList<>(HISTORY_SIZE);
        for (long slot = currentSlot - HISTORY_SIZE + 1; slot <= currentSlot; slot++) {
            Map<String, String> statuses = recorded.get(slot);
            result.add(statuses == null ? NO_DATA : statuses.getOrDefault(key, NO_DATA));
        }
        return result;
    }

    static String encode(Map<String, String> statuses) {
        return statuses.entrySet().stream().map(entry -> entry.getKey() + KEY_VALUE_SEPARATOR + entry.getValue()).collect(Collectors.joining(ENTRY_SEPARATOR));
    }

    static Map<String, String> decode(String encoded) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String entry : encoded.split(ENTRY_SEPARATOR)) {
            int separator = entry.lastIndexOf(KEY_VALUE_SEPARATOR);
            if (separator > 0) {
                result.put(entry.substring(0, separator), entry.substring(separator + 1));
            }
        }
        return result;
    }

    // ---- status and grouping ----------------------------------------------------------------------------------------

    /**
     * Reduces the statuses of the indicators to the four that the health page distinguishes.
     *
     * @param status the status of an indicator
     * @return {@code UP}, {@code DEGRADED}, {@code DOWN} or {@code UNKNOWN}
     */
    static String normalize(Status status) {
        return switch (status.getCode().toUpperCase(Locale.ROOT)) {
            case "UP" -> STATUS_UP;
            case STATUS_DEGRADED -> STATUS_DEGRADED;
            case "DOWN", "OUT_OF_SERVICE" -> STATUS_DOWN;
            default -> STATUS_UNKNOWN;
        };
    }

    private static int severity(String status) {
        return switch (status) {
            case STATUS_DOWN -> 3;
            case STATUS_DEGRADED -> 2;
            case STATUS_UNKNOWN -> 1;
            default -> 0;
        };
    }

    private static String worse(String first, String second) {
        return severity(second) > severity(first) ? second : first;
    }

    private static Map<String, String> worseOfEach(Map<String, String> recorded, Map<String, String> measured) {
        Map<String, String> result = new LinkedHashMap<>(recorded);
        measured.forEach((key, status) -> result.merge(key, status, SystemHealthService::worse));
        return result;
    }

    static String groupOf(String key) {
        return GROUPS.entrySet().stream().filter(group -> group.getValue().contains(key)).map(Map.Entry::getKey).findFirst().orElse(DEFAULT_GROUP);
    }

    private static int positionInGroup(String key) {
        List<String> members = GROUPS.get(groupOf(key));
        return members == null ? Integer.MAX_VALUE : members.indexOf(key);
    }

    // ---- values -----------------------------------------------------------------------------------------------------

    private static @Nullable String stringDetail(@Nullable Object value) {
        return value == null ? null : value.toString();
    }

    /**
     * Reduces a detail of an indicator to a value that can be sent as JSON without surprises: numbers, booleans and text stay, collections are cleaned element by
     * element, and everything else is shown as text.
     */
    private static @Nullable Object sanitizeValue(@Nullable Object value) {
        return switch (value) {
            case null -> null;
            case Number number -> number;
            case Boolean bool -> bool;
            case CharSequence text -> HealthDetails.redactSecrets(text.toString());
            case Collection<?> collection -> collection.stream().map(SystemHealthService::sanitizeValue).toList();
            case Map<?, ?> map -> {
                Map<String, Object> result = new LinkedHashMap<>();
                map.forEach((name, entry) -> result.put(String.valueOf(name), sanitizeValue(entry)));
                yield result;
            }
            default -> HealthDetails.redactSecrets(value.toString());
        };
    }

    private record CheckedIndicator(String key, Health health, long responseTimeMs) {
    }

    /**
     * The result of a check of the services of the cluster as it is stored for the health page, without the history, which is read fresh on every request.
     *
     * @param checkedAtEpochMs when the services were checked, in milliseconds since the epoch
     * @param services         the services without the ones that describe only one node
     */
    record StoredSnapshot(long checkedAtEpochMs, List<ServiceHealthDTO> services) {
    }
}
