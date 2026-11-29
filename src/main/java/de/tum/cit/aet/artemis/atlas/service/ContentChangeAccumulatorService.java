package de.tum.cit.aet.artemis.atlas.service;

import java.io.Serial;
import java.io.Serializable;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.config.AtlasLLMEnabled;
import de.tum.cit.aet.artemis.atlas.config.AtlasOrchestratorProperties;
import de.tum.cit.aet.artemis.atlas.domain.competency.ContentChangeAccumulator;
import de.tum.cit.aet.artemis.atlas.dto.CourseAutoOrchestrationConfigDTO;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.course.repository.CourseConfigurationRepository;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;

/**
 * Distributed per-course accumulator for Atlas content-change events. Exercise version created
 * events call {@link #record(long, long)} to merge the exercise id into the course's bucket. After
 * the debounce window elapses the scheduler calls {@link #claimDueBatch(long)} to atomically drain
 * and reset the bucket, applying the per-day cap before returning a batch.
 * <p>
 * State lives in a cluster-shared map obtained through
 * the {@link DistributedDataProvider} abstraction. Every mutation runs inside a
 * per-key {@link DistributedMap#lock(Object) lock}/{@link DistributedMap#unlock(Object) unlock}
 * critical section so concurrent updates from different nodes linearise against the key owner — we
 * never lose events under contention.
 * <p>
 * Pending work survives debounce windows and scheduler outages of arbitrary duration. The scheduler
 * removes empty buckets once their daily quota is no longer needed.
 */
@Conditional(AtlasLLMEnabled.class)
@Lazy
@Service
public class ContentChangeAccumulatorService {

    public static final String MAP_NAME = "atlas-content-change-accumulator";

    private final Optional<DistributedDataProvider> distributedDataProvider;

    private final AtomicReference<DistributedMap<Long, ContentChangeAccumulator>> map = new AtomicReference<>();

    private final Clock clock;

    /** Global default debounce window; used whenever a course has no per-course override. */
    private final int defaultDebounceWindowSeconds;

    /** Global default daily cap; used whenever a course has no per-course override. */
    private final int defaultDailyCap;

    private final CourseConfigurationRepository courseConfigurationRepository;

    /** Source of persisted lecture-unit state for re-checking requeued ids; absent when the lecture module is disabled. */
    private final Optional<LectureUnitRepositoryApi> lectureUnitRepositoryApi;

    public ContentChangeAccumulatorService(Optional<DistributedDataProvider> distributedDataProvider, Clock clock, AtlasOrchestratorProperties properties,
            CourseConfigurationRepository courseConfigurationRepository, Optional<LectureUnitRepositoryApi> lectureUnitRepositoryApi) {
        this.distributedDataProvider = distributedDataProvider;
        this.clock = clock;
        this.defaultDebounceWindowSeconds = properties.debounceWindowSeconds();
        this.defaultDailyCap = properties.maxDailyOrchestrations();
        this.courseConfigurationRepository = courseConfigurationRepository;
        this.lectureUnitRepositoryApi = lectureUnitRepositoryApi;
    }

    /**
     * Resolve the effective debounce window for a course, preferring its per-course override and
     * falling back to the global default when no override is set. The config is read live from the
     * database (never duplicated into the distributed accumulator state) so an instructor toggle
     * takes effect on the next tick.
     *
     * @param courseId the course to resolve the debounce window for
     * @return the effective debounce window in seconds
     */
    private int resolveDebounceWindowSeconds(long courseId) {
        return resolveDebounceWindowSeconds(courseConfigurationRepository.findAutoOrchestrationConfigByCourseId(courseId).orElse(null));
    }

    /**
     * Resolve the effective debounce window from an already-loaded config, applying the same
     * fall-back-to-global-default semantics ({@code null} or non-positive override → global default).
     * Lets the scheduler hot path resolve the config once per course per tick and thread the result
     * through the claim path instead of re-querying.
     *
     * @param config the per-course config (may be {@code null} when no row exists)
     * @return the effective debounce window in seconds
     */
    int resolveDebounceWindowSeconds(@Nullable CourseAutoOrchestrationConfigDTO config) {
        Integer override = config == null ? null : config.debounceWindowSecondsOverride();
        return override != null && override > 0 ? override : defaultDebounceWindowSeconds;
    }

    /**
     * Resolve the effective daily run cap from an already-loaded config, applying the same
     * fall-back-to-global-default semantics ({@code null} or non-positive override → global default).
     *
     * @param config the per-course config (may be {@code null} when no row exists)
     * @return the effective daily run cap
     */
    int resolveDailyCap(@Nullable CourseAutoOrchestrationConfigDTO config) {
        Integer override = config == null ? null : config.maxDailyOrchestrationOverride();
        return override != null && override > 0 ? override : defaultDailyCap;
    }

    /** Lazily resolve the shared accumulator map (see {@link #resolveMap}). */
    private DistributedMap<Long, ContentChangeAccumulator> map() {
        DistributedMap<Long, ContentChangeAccumulator> resolved = map.get();
        if (resolved == null) {
            synchronized (this) {
                resolved = map.get();
                if (resolved == null) {
                    resolved = resolveMap();
                    map.set(resolved);
                }
            }
        }
        return resolved;
    }

    private DistributedMap<Long, ContentChangeAccumulator> resolveMap() {
        return distributedDataProvider.orElseThrow(() -> new IllegalStateException("Atlas auto-orchestration requires a DistributedDataProvider.")).getMap(MAP_NAME);
    }

    /**
     * Record an exercise change for a course. Caller must have already filtered exam exercises and
     * other ineligible content — this method does not revalidate.
     *
     * @param courseId   the course the exercise belongs to
     * @param exerciseId id of the exercise that changed
     */
    public void record(long courseId, long exerciseId) {
        Instant now = Instant.now(clock);
        LocalDate today = LocalDate.now(clock);
        DistributedMap<Long, ContentChangeAccumulator> currentMap = map();
        currentMap.lock(courseId);
        try {
            ContentChangeAccumulator current = currentMap.get(courseId);
            ContentChangeAccumulator next = current == null ? ContentChangeAccumulator.empty(now, today) : current;
            currentMap.put(courseId, next.with(exerciseId, now));
        }
        finally {
            currentMap.unlock(courseId);
        }
    }

    /**
     * Refresh a buffered lecture unit using its current persisted eligibility. Evaluate the lookup
     * inside the course lock so delayed asynchronous events cannot overwrite newer eligibility.
     * Ineligible units are removed without resetting quota or dropping other queued content.
     *
     * @param courseId      the owning course
     * @param lectureUnitId the changed lecture unit
     * @param isEligible    lookup of the current persisted state, evaluated under the course lock
     */
    public void refreshLectureUnit(long courseId, long lectureUnitId, BooleanSupplier isEligible) {
        Instant now = Instant.now(clock);
        LocalDate today = LocalDate.now(clock);
        DistributedMap<Long, ContentChangeAccumulator> currentMap = map();
        currentMap.lock(courseId);
        try {
            ContentChangeAccumulator current = currentMap.get(courseId);
            if (isEligible.getAsBoolean()) {
                ContentChangeAccumulator next = current == null ? ContentChangeAccumulator.empty(now, today) : current;
                currentMap.put(courseId, next.withLectureUnit(lectureUnitId, now));
            }
            else if (current != null && current.lectureUnitIds().contains(lectureUnitId)) {
                currentMap.put(courseId, current.withoutLectureUnit(lectureUnitId));
            }
        }
        finally {
            currentMap.unlock(courseId);
        }
    }

    /**
     * List every course id with an accumulator entry whose debounce window has elapsed and which
     * holds buffered content. Also retire empty buckets whose daily quota has expired.
     *
     * @return course ids ready for the scheduler to attempt a claim against
     */
    public Set<Long> listDueCourseIds() {
        Instant now = Instant.now(clock);
        LocalDate today = LocalDate.ofInstant(now, clock.getZone());
        Set<Long> due = new HashSet<>();
        var currentMap = map();
        for (var entry : currentMap.entrySet()) {
            ContentChangeAccumulator acc = entry.getValue();
            if (acc == null || !acc.hasContent()) {
                if (acc != null && quotaDayHasPassed(acc, today)) {
                    removeObsoleteBucket(currentMap, entry.getKey(), today);
                }
                continue;
            }
            // Resolve the debounce window per course so a per-course override is honoured here, not
            // only at claim time — otherwise a course with a longer window would be listed as due
            // before it should be.
            Instant cutoff = now.minus(Duration.ofSeconds(resolveDebounceWindowSeconds(entry.getKey())));
            if (!acc.lastEventTime().isAfter(cutoff)) {
                due.add(entry.getKey());
            }
        }
        return due;
    }

    private static boolean quotaDayHasPassed(ContentChangeAccumulator bucket, LocalDate today) {
        return bucket.dailyRunCountDate() == null || bucket.dailyRunCountDate().isBefore(today);
    }

    private static void removeObsoleteBucket(DistributedMap<Long, ContentChangeAccumulator> currentMap, long courseId, LocalDate today) {
        currentMap.lock(courseId);
        try {
            // The scan can see an empty bucket just before a writer adds content or claims today's quota.
            var latest = currentMap.get(courseId);
            if (latest != null && !latest.hasContent() && quotaDayHasPassed(latest, today)) {
                currentMap.remove(courseId);
            }
        }
        finally {
            currentMap.unlock(courseId);
        }
    }

    /**
     * Atomically claim the accumulated batch for a course. Returns {@link Optional#empty()} when:
     * <ul>
     * <li>no entry exists,</li>
     * <li>the debounce window has not yet elapsed,</li>
     * <li>the accumulator is empty, or</li>
     * <li>the per-day cap has been reached.</li>
     * </ul>
     * On success the map entry is reset (id sets cleared, daily counter bumped); the caller owns
     * the returned ids and must drive them through the orchestrator exactly once. The lock-guarded
     * drain guarantees that only one scheduler tick — on any node — claims a given course's batch.
     *
     * @param courseId the course whose accumulated ids should be drained
     * @return the drained batch, or {@link Optional#empty()} when no batch is eligible right now
     */
    public Optional<BatchClaim> claimDueBatch(long courseId) {
        CourseAutoOrchestrationConfigDTO config = courseConfigurationRepository.findAutoOrchestrationConfigByCourseId(courseId).orElse(null);
        return claim(courseId, resolveDebounceWindowSeconds(config), resolveDailyCap(config), true, false);
    }

    /**
     * Variant of {@link #claimDueBatch(long)} that takes the already-resolved debounce window and
     * daily cap, so the scheduler hot path can resolve the per-course config once per tick and avoid
     * re-querying it here. Behaviour is otherwise identical to {@link #claimDueBatch(long)}.
     *
     * @param courseId              the course whose accumulated ids should be drained
     * @param debounceWindowSeconds the effective debounce window in seconds (already resolved)
     * @param dailyCap              the effective daily run cap (already resolved)
     * @return the drained batch, or {@link Optional#empty()} when no batch is eligible right now
     */
    public Optional<BatchClaim> claimDueBatch(long courseId, int debounceWindowSeconds, int dailyCap) {
        return claim(courseId, debounceWindowSeconds, dailyCap, true, false);
    }

    /**
     * Force-drain the accumulated batch for a course, ignoring the debounce window and the per-day
     * cap. Used by the manual "suggest competencies" path so a user-initiated run flushes any
     * queued changes immediately and prevents the scheduler from re-processing the same ids after
     * the debounce window elapses. Returns {@link Optional#empty()} only when the accumulator has
     * nothing buffered for the course.
     *
     * @param courseId the course whose accumulated ids should be drained
     * @return the drained batch, or {@link Optional#empty()} when the accumulator is empty
     */
    public Optional<BatchClaim> claimBatchNow(long courseId) {
        // skipDebounce bypasses the window entirely, so the resolved window is irrelevant here.
        return claim(courseId, 0, Integer.MAX_VALUE, false, true);
    }

    /**
     * Atomically drain and reset a course's bucket under the per-key lock. {@code countQuota} bumps
     * the daily-run counter (scheduled claims) and enforces {@code cap}; {@code skipDebounce}
     * bypasses the debounce check (manual force-drain). The debounce window is passed in already
     * resolved so the scheduler hot path performs no config query here. Leaves the entry untouched
     * and returns empty when nothing is eligible.
     */
    private Optional<BatchClaim> claim(long courseId, int debounceWindowSeconds, int cap, boolean countQuota, boolean skipDebounce) {
        Instant now = Instant.now(clock);
        LocalDate today = LocalDate.now(clock);
        Duration debounceWindow = Duration.ofSeconds(debounceWindowSeconds);
        DistributedMap<Long, ContentChangeAccumulator> currentMap = map();
        currentMap.lock(courseId);
        try {
            ContentChangeAccumulator current = currentMap.get(courseId);
            if (current == null || !current.hasContent()) {
                return Optional.empty();
            }
            if (!skipDebounce && current.lastEventTime().plus(debounceWindow).isAfter(now)) {
                return Optional.empty();
            }
            int effectiveDailyCount = today.equals(current.dailyRunCountDate()) ? current.dailyRunCount() : 0;
            if (countQuota && effectiveDailyCount >= cap) {
                return Optional.empty();
            }
            BatchClaim claim = new BatchClaim(current.exerciseIds(), current.lectureUnitIds());
            currentMap.put(courseId, current.claim(today, countQuota));
            return Optional.of(claim);
        }
        finally {
            currentMap.unlock(courseId);
        }
    }

    /**
     * Requeue a batch that was claimed via {@link #claimDueBatch(long)} but could not actually run
     * because a concurrent orchestration held the per-course run lock. Re-merges the exercise ids
     * (restarting the debounce window) and releases the daily-run reservation taken by the claim in
     * a single atomic step, so retry-only ticks never consume automatic quota. A no-op for an empty
     * id set.
     *
     * @param courseId    the course whose batch is being requeued
     * @param exerciseIds the exercise ids to re-add to the accumulator
     */
    public void requeueAfterConcurrentRun(long courseId, Set<Long> exerciseIds) {
        requeue(courseId, exerciseIds, Set.of(), true);
    }

    /**
     * Lecture-unit-aware variant of {@link #requeueAfterConcurrentRun(long, Set)}: re-merges both the
     * exercise and lecture-unit ids of a claimed batch that could not run because a concurrent
     * orchestration held the per-course run lock, refunding the single daily-run reservation. Lecture
     * units that were deleted or became ineligible since the claim are dropped instead of restored.
     *
     * @param courseId       the course whose batch is being requeued
     * @param exerciseIds    the exercise ids to re-add to the accumulator
     * @param lectureUnitIds the lecture-unit ids to re-add to the accumulator
     */
    public void requeueAfterConcurrentRun(long courseId, Set<Long> exerciseIds, Set<Long> lectureUnitIds) {
        requeue(courseId, exerciseIds, lectureUnitIds, true);
    }

    /**
     * Requeue a batch that was claimed via {@link #claimDueBatch(long)} but failed to run (LLM
     * error, internal prep error, missing chat client, or an exception thrown before any competency
     * was mutated). Re-merges the exercise ids (restarting the debounce window) so the changes are
     * retried on a later tick rather than being silently discarded. Unlike
     * {@link #requeueAfterConcurrentRun}, the daily-run reservation is <em>kept</em>: the run was
     * actually attempted, so the per-day cap bounds how many failed retries a course can burn before
     * giving up for the day. A no-op for an empty id set.
     * <p>
     * Must only be called when no competency mutation was committed (status {@code FAILED}, never
     * {@code PARTIAL}) — re-running a partially applied batch would re-apply the committed changes.
     *
     * @param courseId    the course whose batch is being requeued
     * @param exerciseIds the exercise ids to re-add to the accumulator
     */
    public void requeueAfterFailedRun(long courseId, Set<Long> exerciseIds) {
        requeue(courseId, exerciseIds, Set.of(), false);
    }

    /**
     * Lecture-unit-aware variant of {@link #requeueAfterFailedRun(long, Set)}: re-merges both the
     * exercise and lecture-unit ids of a claimed batch that failed before committing any mutation,
     * keeping the daily-run reservation so failed retries stay bounded by the per-course cap. Lecture
     * units that were deleted or became ineligible since the claim are dropped instead of restored.
     *
     * @param courseId       the course whose batch is being requeued
     * @param exerciseIds    the exercise ids to re-add to the accumulator
     * @param lectureUnitIds the lecture-unit ids to re-add to the accumulator
     */
    public void requeueAfterFailedRun(long courseId, Set<Long> exerciseIds, Set<Long> lectureUnitIds) {
        requeue(courseId, exerciseIds, lectureUnitIds, false);
    }

    /**
     * Re-merge claimed ids atomically under the per-key lock. When {@code refundDailyRun} is set
     * (concurrent-run requeue) one daily-run reservation is released so a retry-only tick does not
     * burn automatic quota; when unset (failed-run requeue) the reservation is kept so the per-day
     * cap bounds how many failed retries a course can attempt. A no-op when both id sets are empty.
     * <p>
     * Exercise ids are restored unchanged. Lecture-unit ids are re-checked against their persisted
     * state first and only restored while they still exist, belong to the course, and are eligible:
     * the claim cleared the buffered ids, so an edit made while the run was in flight (e.g. blanking
     * a text unit) found nothing to remove in {@link #refreshLectureUnit}, and restoring the claimed
     * id blindly would let the next claim spend a daily slot on a unit that batch resolution drops.
     * The lookup runs under the course lock, like {@link #refreshLectureUnit}, so a later edit's
     * refresh serialises behind this requeue and always sees the restored id.
     */
    private void requeue(long courseId, Set<Long> exerciseIds, Set<Long> lectureUnitIds, boolean refundDailyRun) {
        if (exerciseIds.isEmpty() && lectureUnitIds.isEmpty()) {
            return;
        }
        Instant now = Instant.now(clock);
        LocalDate today = LocalDate.now(clock);
        Set<Long> exerciseIdsToRequeue = new HashSet<>(exerciseIds);
        DistributedMap<Long, ContentChangeAccumulator> currentMap = map();
        currentMap.lock(courseId);
        try {
            Set<Long> lectureUnitIdsToRequeue = findEligibleLectureUnitIds(courseId, lectureUnitIds);
            ContentChangeAccumulator current = currentMap.get(courseId);
            if (exerciseIdsToRequeue.isEmpty() && lectureUnitIdsToRequeue.isEmpty() && (!refundDailyRun || current == null)) {
                // Every claimed unit became ineligible: nothing to restore and no reservation to release.
                return;
            }
            ContentChangeAccumulator next = current == null ? ContentChangeAccumulator.empty(now, today) : current;
            for (Long exerciseId : exerciseIdsToRequeue) {
                next = next.with(exerciseId, now);
            }
            for (Long lectureUnitId : lectureUnitIdsToRequeue) {
                next = next.withLectureUnit(lectureUnitId, now);
            }
            currentMap.put(courseId, refundDailyRun ? next.refundDailyRun(today) : next);
        }
        finally {
            currentMap.unlock(courseId);
        }
    }

    /**
     * Load the given lecture units in one query and keep the ids whose persisted state still passes
     * {@link ContentExtractionService#isCourseLectureUnitEligibleForOrchestration}; deleted units are
     * absent from the result and therefore dropped, as is everything when the lecture module is disabled.
     */
    private Set<Long> findEligibleLectureUnitIds(long courseId, Set<Long> lectureUnitIds) {
        if (lectureUnitIds.isEmpty() || lectureUnitRepositoryApi.isEmpty()) {
            return Set.of();
        }
        Set<Long> eligible = new HashSet<>();
        for (LectureUnit lectureUnit : lectureUnitRepositoryApi.get().findAllByIdsWithLecture(lectureUnitIds)) {
            if (lectureUnitIds.contains(lectureUnit.getId()) && ContentExtractionService.isCourseLectureUnitEligibleForOrchestration(lectureUnit, courseId)) {
                eligible.add(lectureUnit.getId());
            }
        }
        return eligible;
    }

    /**
     * Drop a course's accumulator bucket entirely, discarding any buffered exercise ids and the
     * daily-run counter. Called when a course disables auto-orchestration so changes recorded while
     * it was enabled do not surface later (e.g. if the course is re-enabled or a scheduler tick
     * fires before the change propagates). Removing the whole entry — rather than draining it — is
     * correct here because a disabled course must never feed the orchestrator.
     *
     * @param courseId the course whose bucket should be removed
     */
    public void flush(long courseId) {
        DistributedMap<Long, ContentChangeAccumulator> currentMap = map();
        // Cheap unlocked presence check first: nearly every course is auto-orchestration-disabled and
        // record() is gated, so a disabled course almost never has a bucket. Only take the per-key
        // distributed lock + remove when one actually exists — disabling a course that never buffered
        // anything (the common path) costs a single map read and no lock. A bucket that appears between
        // this check and the lock is still flushed on the next disable event; the kill switch already
        // blocks it from firing in the meantime.
        if (currentMap.get(courseId) == null) {
            return;
        }
        currentMap.lock(courseId);
        try {
            currentMap.remove(courseId);
        }
        finally {
            currentMap.unlock(courseId);
        }
    }

    /** Package-private for tests that inject a mutable clock to fast-forward across day boundaries. */
    Clock clock() {
        return clock;
    }

    /**
     * The drained batch returned by {@link #claimDueBatch(long)}: the exercise ids and lecture-unit ids
     * buffered for the course. Both sets are guarded against {@code null} for rolling-upgrade safety.
     */
    public record BatchClaim(Set<Long> exerciseIds, Set<Long> lectureUnitIds) implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        public BatchClaim {
            exerciseIds = exerciseIds == null ? Set.of() : exerciseIds;
            lectureUnitIds = lectureUnitIds == null ? Set.of() : lectureUnitIds;
        }
    }

    /** Hook for integration test scenarios that must cross a day boundary. */
    LocalDate today() {
        return LocalDate.now(clock);
    }

}
