package de.tum.cit.aet.artemis.hyperion.service;

import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolSections.rangeName;

import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolBuild;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolBuildTrigger;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPlanDTO;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolBuildRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolGenerationService.Batch;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolGenerationService.SectionOfUnit;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolPreparationService.AfterEachCall;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolPreparationService.Materials;

/**
 * Builds a course's quiz question pool: one cell per combination of lecture unit linked to a competency, language, question type and
 * difficulty, sized by the unit's slides and the course's questions per 10 slides and filled with questions that are generated from the unit's material and checked by the
 * filter, up to ten questions of a unit per call, which accepts, repairs or rejects each of them. A unit is cut, per question type, into
 * consecutive sections of whole pages with about the same number of testable lines, one per {@code generation-batch-size} questions of its
 * target, and every section is to hold its share of the target. The build works through the course in its order, the lecture units by their
 * lecture and their place in it and each unit's sections from the first page to the last, and sends every call to the first section that holds
 * fewer questions than its share; a question counts for the section that holds most of the lines it tests. One call asks for the missing
 * questions of that section at the unit's missing difficulties, shows the whole unit with line IDs and the section once more, and has the model
 * name the lines each question tests. The call lists every competency linked to the unit, and the model names the ones each question
 * assesses. A question the filter rejects, or whose repair fails the checks of a generated question, is generated again, on the first section
 * that falls short, while the item has attempts left, and an answer without text is asked for once more before it counts as an attempt.
 * Multiple-choice items ask for every number of correct options in the course's range in turn, so a unit's multiple-choice questions
 * vary in how many options are correct, and source code a question carries as plain text is set in Markdown code before the question
 * is stored. Before a unit's material first goes into a prompt, {@link HyperionQuizQuestionPoolPreparationService} prepares it once per
 * build: the pool's judge model screens it for lines that hold nothing to test,
 * such as a title page or an outline (see {@link HyperionQuizQuestionPoolScreeningService}); the prompts leave such lines out.
 * For a course with visual analysis on, the pool's generator model also describes the figure on every slide page once per version of the
 * material (see {@link HyperionQuizQuestionPoolFigureService}), and the descriptions become lines of their pages. A build that is asked to
 * stop ends after its current unit of work and drops the items it has not generated yet.
 * <p>
 * {@link #enqueue} reconciles every lecture unit with the material it was last built from, replacing the questions of a unit whose
 * material changed, then tops every cell up to its target; it is idempotent. {@link #build}
 * works the pool to completion in a loop of conditional claims, so a build can be resumed after an interruption and several nodes
 * can share one pool. One build per course runs at a time across the cluster, guarded by an expiring lease that the running build
 * refreshes after every unit of work. Every generation call goes to the pool's own endpoint with its generator model, both provided by
 * {@link HyperionQuizQuestionPoolModelService}. Each unit of work, the generation of one batch or the check of one, is done by
 * {@link HyperionQuizQuestionPoolGenerationService} or {@link HyperionQuizQuestionPoolFilterStepService}, which claim the items of the batch and store the results.
 */
@Service
@Lazy
@Conditional(HyperionEnabled.class)
public class HyperionQuizQuestionPoolBuildService {

    private static final Logger log = LoggerFactory.getLogger(HyperionQuizQuestionPoolBuildService.class);

    /** Attempts an item gets per stage before it is marked as failed, and questions it may use up before a rejected one is kept. */
    static final int MAX_ATTEMPTS = 3;

    /**
     * Different batches in a row whose generation call failed before the build stops. A generator that cannot be reached fails every call, and without this limit the build tried
     * every pending item of the pool in turn, hundreds of failed calls within seconds with a stack trace each, and used up the attempts of the items. The attempts of one batch
     * count once: a batch that the generator rejects every time, for example because of its content, uses up its own attempts and the build goes on with the next batch.
     */
    static final int MAX_CONSECUTIVE_FAILED_BATCHES = 3;

    /**
     * The builds an item may end without a usable question: it failed for good or the filter rejected its last question. The next build gives
     * it fresh attempts until it reaches this number; then it is given up ({@link QuizQuestionPoolItemState#ABANDONED}).
     */
    static final int MAX_FAILED_BUILDS = 2;

    /** The generation call itself failed; the item is revived at the next build. */
    static final String FAILURE_CALL_FAILED = "CALL_FAILED";

    /**
     * The model answered, but produced no question that passed the structural checks for this item. A generation failure carries the
     * defect behind it as {@code NO_VALID_QUESTION:<defect>}, for example {@code NO_VALID_QUESTION:CONSPICUOUS_LENGTH}.
     */
    static final String FAILURE_NO_VALID_QUESTION = "NO_VALID_QUESTION";

    /** The filter returned no usable verdict; the item is revived at the next build. */
    static final String FAILURE_FILTER_UNUSABLE = "FILTER_UNUSABLE";

    /** The item's lecture unit is no longer linked to any competency of the course. */
    static final String FAILURE_COMPETENCY_MISSING = "COMPETENCY_MISSING";

    /** The item's lecture unit no longer exists. */
    static final String FAILURE_LECTURE_UNIT_MISSING = "LECTURE_UNIT_MISSING";

    /** The item's lecture unit carries no text to ground questions in, or none of its lines holds something to test. */
    static final String FAILURE_NO_MATERIAL = "NO_MATERIAL";

    /** The pages the item's question names exceed the filter prompt's character budget on their own, so the filter cannot be shown them. */
    static final String FAILURE_PAGES_TOO_LONG = "PAGES_TOO_LONG";

    /**
     * Name of the expiring distributed map that holds the build lease of every course that is being built: the build's token, stored for
     * {@code build-lease-minutes} and given that lifetime again at every renewal. The store removes a lease that nobody renewed in time, so a
     * crashed node frees the course without the nodes comparing their clocks.
     */
    static final String BUILD_LEASES = "hyperion-quiz-pool-build-leases";

    /**
     * Name of the expiring distributed map that holds, under the lease token of every running build, the settings the build planned its cells
     * with. An entry has the lifetime of the build's lease and is renewed with it, so the settings of a crashed build expire with its lease, and
     * a build that lost its lease removes only its own settings, never those of the build that took the course over.
     */
    static final String BUILD_SETTINGS = "hyperion-quiz-pool-build-plan-settings";

    /** Name of the distributed map that marks, by lease token, the builds that were asked to stop. */
    static final String BUILD_CANCELLATIONS = "hyperion-quiz-pool-build-cancellations";

    /** How long a cancel request is kept for a build that never released its lease to clear it. */
    private static final Duration CANCEL_REQUEST_LIFETIME = Duration.ofDays(1);

    static final String STOPPED_AT_DEADLINE = "The overnight window ended; the next scheduled build continues";

    /** The failure a build records when its turn in the overnight run ended; the run continues the course after the other courses' turns. */
    static final String STOPPED_AFTER_TURN = "Paused after its turn in the overnight run so that other courses get questions too; the run continues it later";

    /** The failure a build records when an instructor cancelled it. */
    static final String STOPPED_BY_CANCEL = "Cancelled; the next build plans the questions that were not generated anew";

    /** The failure a build records when its lease expired and another build took over the course. */
    static final String STOPPED_LEASE_LOST = "Stopped: another build took over the course";

    /** The failure a build records when the generator did not answer repeatedly; the items that were not generated yet wait for the next build. */
    static final String STOPPED_GENERATION_UNAVAILABLE = "Stopped: the question generator did not answer; the next build generates the remaining questions";

    /** The failure a build records when it failed; the exception itself is only logged, since the record is shown to course staff. */
    static final String BUILD_FAILED = "The build failed; the server log has the details";

    /**
     * The states of items a build still has to generate or judge, as the progress counts them; items that failed for good are done, while items
     * that failed on a transient failure wait for the next build, see {@link #hasWorkLeft}.
     */
    private static final Set<QuizQuestionPoolItemState> UNFINISHED_STATES = Set.of(QuizQuestionPoolItemState.PENDING, QuizQuestionPoolItemState.GENERATING,
            QuizQuestionPoolItemState.GENERATED, QuizQuestionPoolItemState.FILTERING);

    /** The failure a build records when it could not be handed to the executor. */
    static final String DISPATCH_FAILED = "The build could not be started; the server log has the details";

    private final HyperionQuizQuestionPoolModelService modelService;

    private final HyperionQuizQuestionPoolPlanService planService;

    private final HyperionQuizQuestionPoolPreparationService preparationService;

    private final HyperionQuizQuestionPoolGenerationService generationService;

    private final HyperionQuizQuestionPoolFilterStepService filterStepService;

    private final QuizQuestionPoolItemRepository itemRepository;

    private final HyperionCourseSettingsService settingsService;

    private final CourseRepository courseRepository;

    private final QuizQuestionPoolBuildRepository buildRepository;

    private final DistributedDataProvider distributedDataProvider;

    private final DistributedMap<Long, String> buildLeases;

    private final DistributedMap<String, HyperionCourseSettings> buildSettings;

    private final DistributedMap<String, Boolean> cancelRequests;

    private final Duration leaseDuration;

    private final int generationBatchSize;

    private final Duration staleClaimAge;

    public HyperionQuizQuestionPoolBuildService(HyperionQuizQuestionPoolModelService modelService, HyperionQuizQuestionPoolPlanService planService,
            HyperionQuizQuestionPoolPreparationService preparationService, HyperionQuizQuestionPoolGenerationService generationService,
            HyperionQuizQuestionPoolFilterStepService filterStepService, QuizQuestionPoolItemRepository itemRepository, HyperionCourseSettingsService settingsService,
            CourseRepository courseRepository, QuizQuestionPoolBuildRepository buildRepository, DistributedDataProvider distributedDataProvider,
            @Value("${artemis.hyperion.quiz-pool.generation-batch-size:10}") int generationBatchSize,
            @Value("${artemis.hyperion.quiz-pool.stale-claim-minutes:30}") int staleClaimMinutes,
            @Value("${artemis.hyperion.quiz-pool.build-lease-minutes:20}") int buildLeaseMinutes) {
        this.modelService = modelService;
        this.planService = planService;
        this.preparationService = preparationService;
        this.generationService = generationService;
        this.filterStepService = filterStepService;
        this.itemRepository = itemRepository;
        this.settingsService = settingsService;
        this.courseRepository = courseRepository;
        this.buildRepository = buildRepository;
        this.distributedDataProvider = distributedDataProvider;
        if (generationBatchSize < 1) {
            throw new IllegalArgumentException("artemis.hyperion.quiz-pool.generation-batch-size must be at least 1, got " + generationBatchSize);
        }
        if (staleClaimMinutes < 1) {
            throw new IllegalArgumentException("artemis.hyperion.quiz-pool.stale-claim-minutes must be at least 1, got " + staleClaimMinutes);
        }
        if (buildLeaseMinutes < 1) {
            throw new IllegalArgumentException("artemis.hyperion.quiz-pool.build-lease-minutes must be at least 1, got " + buildLeaseMinutes);
        }
        this.generationBatchSize = generationBatchSize;
        this.staleClaimAge = Duration.ofMinutes(staleClaimMinutes);
        this.leaseDuration = Duration.ofMinutes(buildLeaseMinutes);
        this.buildLeases = distributedDataProvider.getExpiringMap(BUILD_LEASES, leaseDuration);
        this.buildSettings = distributedDataProvider.getExpiringMap(BUILD_SETTINGS, leaseDuration);
        this.cancelRequests = distributedDataProvider.getExpiringMap(BUILD_CANCELLATIONS, CANCEL_REQUEST_LIFETIME);
    }

    /**
     * What one build did, counted over its own work.
     *
     * @param generated  items that received a question
     * @param judged     items that received a verdict
     * @param accepted   judged items the filter accepted
     * @param rejected   judged items the filter rejected
     * @param failed     items that ended in a failed state
     * @param stopReason why the build stopped
     */
    public record BuildOutcome(int generated, int judged, int accepted, int rejected, int failed, StopReason stopReason) {

        static BuildOutcome none() {
            return new BuildOutcome(0, 0, 0, 0, 0, StopReason.COMPLETED);
        }

        /**
         * Returns whether the build stopped at its deadline with work left.
         *
         * @return whether the deadline stopped the build
         */
        public boolean stoppedAtDeadline() {
            return stopReason == StopReason.DEADLINE;
        }
    }

    /**
     * Why a build stopped.
     */
    public enum StopReason {

        /** Nothing was left to generate or judge. */
        COMPLETED,
        /** The build reached its deadline with work left. */
        DEADLINE,
        /** The build generated as many questions as one turn of the overnight run allows, and questions are left to generate. */
        TURN_ENDED,
        /** An instructor cancelled the build. */
        CANCELLED,
        /** The build's lease expired and another build took over the course. */
        LEASE_LOST,
        /** The generation calls of {@link #MAX_CONSECUTIVE_FAILED_BATCHES} different batches in a row failed. */
        GENERATION_UNAVAILABLE,
        /** The build failed with an error before it ended. */
        FAILED;

        /** The failure the build record shows for this reason, {@code null} for a completed build. */
        @Nullable
        String failure() {
            return switch (this) {
                case COMPLETED -> null;
                case DEADLINE -> STOPPED_AT_DEADLINE;
                case TURN_ENDED -> STOPPED_AFTER_TURN;
                case CANCELLED -> STOPPED_BY_CANCEL;
                case LEASE_LOST -> STOPPED_LEASE_LOST;
                case GENERATION_UNAVAILABLE -> STOPPED_GENERATION_UNAVAILABLE;
                case FAILED -> BUILD_FAILED;
            };
        }
    }

    /**
     * Mutable counters of a running build over the results it saved; {@link #toOutcome()} freezes them for the build record, and
     * {@link #toString()} describes them, with the failure reasons and the rejected questions generated again, for the server log.
     */
    static final class Counters {

        int generated;

        int judged;

        int accepted;

        int rejected;

        int regenerated;

        int repaired;

        int lengthRepaired;

        private int consecutiveFailedBatches;

        private int answeredGenerationCalls;

        private int failedGenerationCalls;

        private Set<Long> lastFailedBatchItemIds = Set.of();

        private final Map<String, Integer> failures = new TreeMap<>();

        /**
         * Notes that the generation call of a batch failed. A failed batch goes back to the pool and is claimed again first, so its attempts follow one another and count as one
         * batch; the generator counts as unavailable after {@link #MAX_CONSECUTIVE_FAILED_BATCHES} different batches in a row. Every failed call adds an attempt to each item, so
         * the
         * items whose attempts are used up leave the batch one by one: a retry is the same batch when all its items belong to the batch that failed, whichever of them it starts
         * with.
         *
         * @param itemIds the ids of the items of the batch whose call failed
         */
        void callFailed(List<Long> itemIds) {
            failedGenerationCalls++;
            if (consecutiveFailedBatches == 0 || !lastFailedBatchItemIds.containsAll(itemIds)) {
                consecutiveFailedBatches++;
                lastFailedBatchItemIds = Set.copyOf(itemIds);
            }
        }

        /** Notes that the generator answered, whatever the answer was. */
        void callAnswered() {
            answeredGenerationCalls++;
            consecutiveFailedBatches = 0;
            lastFailedBatchItemIds = Set.of();
        }

        private boolean generatorUnavailable() {
            return consecutiveFailedBatches >= MAX_CONSECUTIVE_FAILED_BATCHES;
        }

        /** Whether the build made generation calls and every one of them failed, which says that the generator is down rather than that the material is hard to ask about. */
        private boolean everyGenerationCallFailed() {
            return failedGenerationCalls > 0 && answeredGenerationCalls == 0;
        }

        void failed(@Nullable String reason) {
            failures.merge(reason == null ? "UNKNOWN" : reason, 1, Integer::sum);
        }

        private int failedCount() {
            return failures.values().stream().mapToInt(Integer::intValue).sum();
        }

        private BuildOutcome toOutcome(StopReason stopReason) {
            return new BuildOutcome(generated, judged, accepted, rejected, failedCount(), stopReason);
        }

        @Override
        public String toString() {
            return "generated " + generated + ", length cues repaired " + lengthRepaired + ", accepted " + accepted + " (repaired " + repaired + "), rejected " + rejected
                    + ", rejected and regenerated " + regenerated + ", failed " + failedCount() + (failures.isEmpty() ? "" : " " + failures);
        }
    }

    /**
     * Takes the course's build lease under a token unique to this build. The store expires the lease after {@code build-lease-minutes}
     * unless the build renews it after each unit of work, so one build per course runs at a time across all nodes as long as no unit of
     * work outlasts the lease.
     *
     * @param courseId the course
     * @return the token of the new lease, or {@code null} when another build holds a live lease for this course
     */
    @Nullable
    public String tryStart(long courseId) {
        String leaseToken = nodeName() + "/" + UUID.randomUUID();
        return acquireLease(courseId, leaseToken) ? leaseToken : null;
    }

    /**
     * Frees the course's build slot when the lease still belongs to the build that took it. The build's settings and cancel request are
     * cleared before the lease, so a later build of the course never loses state of its own.
     *
     * @param courseId   the course
     * @param leaseToken the token {@link #tryStart} returned
     */
    public void release(long courseId, String leaseToken) {
        if (leaseToken.equals(buildLeases.get(courseId))) {
            buildSettings.remove(leaseToken);
            cancelRequests.remove(leaseToken);
            buildLeases.remove(courseId, leaseToken);
        }
    }

    /**
     * Returns whether any node holds a live build lease for the course.
     *
     * @param courseId the course
     * @return whether a build is running
     */
    public boolean isRunning(long courseId) {
        return buildLeases.containsKey(courseId);
    }

    /**
     * Returns the settings the course's running build planned its cells with.
     *
     * @param courseId the course
     * @return the settings, or {@code null} while no build is running or the running build has not planned its cells yet
     */
    @Nullable
    public HyperionCourseSettings settingsOfRunningBuild(long courseId) {
        String leaseToken = buildLeases.get(courseId);
        return leaseToken == null ? null : buildSettings.get(leaseToken);
    }

    /**
     * Asks the course's running build to stop after the unit of work it is on. The build then drops the items it has not generated yet.
     * The request is stored under the build's lease, so a request that arrives as that build ends neither stops nor replaces the request of
     * a later build of the course.
     *
     * @param courseId the course
     * @return whether a build was running and stops
     */
    public boolean requestCancel(long courseId) {
        String leaseToken = buildLeases.get(courseId);
        if (leaseToken == null) {
            return false;
        }
        cancelRequests.put(leaseToken, Boolean.TRUE);
        return true;
    }

    /** Whether the build holding the given lease was asked to stop; a request for another build of the course does not count. */
    private boolean isCancelRequested(String leaseToken) {
        return Boolean.TRUE.equals(cancelRequests.get(leaseToken));
    }

    /**
     * Stores the token as the course's lease for the lease duration when the course has none. An expired lease is gone from the store, so
     * the single put-if-absent also takes over the course of a crashed build, and two builds racing for a course see exactly one winner.
     */
    private boolean acquireLease(long courseId, String leaseToken) {
        return buildLeases.putIfAbsent(courseId, leaseToken, leaseDuration) == null;
    }

    /**
     * Renews the course's lease, and the lifetime of the settings its build planned with, when the lease still belongs to this build. The
     * conditional replace confirms the token without touching the lease; the lifetime is renewed afterwards, and the token is read once more
     * so that a lease that expired in between and was taken by another build does not count as renewed.
     *
     * @return {@code false} when the lease expired or another build holds the course
     */
    boolean renewLease(long courseId, String leaseToken) {
        boolean renewed = buildLeases.replace(courseId, leaseToken, leaseToken) && buildLeases.refreshTimeToLive(courseId, leaseDuration)
                && leaseToken.equals(buildLeases.get(courseId));
        if (renewed) {
            buildSettings.refreshTimeToLive(leaseToken, leaseDuration);
        }
        return renewed;
    }

    private String nodeName() {
        String address = distributedDataProvider.getLocalMemberAddress();
        return address == null ? "local" : address;
    }

    /**
     * Records that a build starts.
     *
     * @param course   the course
     * @param trigger  what started the build
     * @param enqueued how many items {@link #enqueue} added
     * @return the stored build record
     */
    public QuizQuestionPoolBuild recordStart(Course course, QuizQuestionPoolBuildTrigger trigger, int enqueued) {
        QuizQuestionPoolBuild build = new QuizQuestionPoolBuild();
        build.setCourse(course);
        build.setTrigger(trigger);
        build.setEnqueued(enqueued);
        return buildRepository.save(build);
    }

    /**
     * Closes a build record whose build never ran because the dispatch to the executor failed.
     *
     * @param buildId the build record
     */
    public void recordDispatchFailure(long buildId) {
        recordFinish(buildId, BuildOutcome.none(), DISPATCH_FAILED);
    }

    private void recordFinish(long buildId, BuildOutcome outcome, @Nullable String failure) {
        buildRepository.findById(buildId).ifPresent(build -> {
            build.setFinishedAt(ZonedDateTime.now());
            build.setGenerated(outcome.generated());
            build.setJudged(outcome.judged());
            build.setAccepted(outcome.accepted());
            build.setRejected(outcome.rejected());
            build.setFailed(outcome.failed());
            build.setFailure(failure);
            buildRepository.save(build);
        });
    }

    /**
     * Reconciles the course's lecture units and tops every cell of its pool up to its target with the course's stored settings, which are
     * kept under the build's lease while the build runs; see {@link HyperionQuizQuestionPoolPlanService#enqueue}.
     *
     * @param course     the course
     * @param leaseToken the lease of the build that plans the pool, see {@link #tryStart}
     * @return the number of items created
     */
    public int enqueue(Course course, String leaseToken) {
        HyperionCourseSettings settings = settingsService.getSettings(course.getId());
        buildSettings.put(leaseToken, settings);
        return planService.enqueue(course, settings, generationBatchSize);
    }

    /**
     * Computes the pool a build would plan with the course's stored settings, without creating items; see
     * {@link HyperionQuizQuestionPoolPlanService#plan}.
     *
     * @param course the course
     * @return how many questions the pool holds once such a build is complete, and how many that build would add
     */
    public QuizQuestionPoolPlanDTO plan(Course course) {
        return planService.plan(course, generationBatchSize);
    }

    /**
     * Runs {@link #build} under the given lease, stores its outcome on the build record and frees the course's build slot afterwards,
     * whatever the outcome. A build whose lease expired while it waited for the executor takes the lease again when the course is free,
     * and does nothing when another build holds the course in the meantime.
     *
     * @param courseId   the course whose pool to build
     * @param userId     the user the token usage is attributed to; may be {@code null}
     * @param buildId    the build record that receives the outcome
     * @param leaseToken the token {@link #tryStart} returned
     */
    public void buildAndRelease(long courseId, @Nullable Long userId, long buildId, String leaseToken) {
        buildAndRelease(courseId, userId, buildId, leaseToken, null, Integer.MAX_VALUE);
    }

    /**
     * Runs {@link #buildAndRelease(long, Long, long, String)} with a deadline and a limit on the questions it generates. A build that reaches
     * the deadline or the limit with work left stops after its current unit of work, keeps its remaining items for the next build and records
     * why it stopped as its failure.
     *
     * @param courseId        the course whose pool to build
     * @param userId          the user the token usage is attributed to; may be {@code null}
     * @param buildId         the build record that receives the outcome
     * @param leaseToken      the token {@link #tryStart} returned
     * @param deadline        the time after which the build starts no further unit of work; {@code null} for none
     * @param generationLimit the most items the build generates a question for, see {@link #build(long, Long, String, ZonedDateTime, int)};
     *                            {@link Integer#MAX_VALUE} for no limit
     * @return what the build did; a build that was dropped reports nothing done, one that failed with an error {@link StopReason#FAILED}
     */
    public BuildOutcome buildAndRelease(long courseId, @Nullable Long userId, long buildId, String leaseToken, @Nullable ZonedDateTime deadline, int generationLimit) {
        if (!renewLease(courseId, leaseToken) && !acquireLease(courseId, leaseToken)) {
            log.warn("Quiz question pool build of course [{}] is dropped: its lease expired while it waited and another build holds the course", courseId);
            recordFinish(buildId, BuildOutcome.none(), "Dropped: the lease expired while the build waited and another build holds the course");
            return BuildOutcome.none();
        }
        BuildOutcome outcome = BuildOutcome.none();
        String failure = null;
        try {
            outcome = build(courseId, userId, leaseToken, deadline, generationLimit);
            failure = outcome.stopReason().failure();
            // A build that lost its lease leaves the items of the course, and counting their failed builds, to the build that holds the course now.
            if (outcome.stopReason() != StopReason.LEASE_LOST && renewLease(courseId, leaseToken)) {
                countBuildsWithoutAUsableQuestion(courseId);
            }
        }
        catch (Exception e) {
            log.error("Quiz question pool build of course [{}] failed", courseId, e);
            outcome = new BuildOutcome(0, 0, 0, 0, 0, StopReason.FAILED);
            failure = BUILD_FAILED;
        }
        try {
            recordFinish(buildId, outcome, failure);
            // A build that lost its lease leaves opening practice to the build that holds the course now; a build that did not complete, such as a
            // cancelled one whose pending items were dropped, leaves it to a build that completes the pool.
            if (outcome.stopReason() == StopReason.COMPLETED && renewLease(courseId, leaseToken)) {
                openStudentPracticeIfRequestedAndComplete(courseId);
            }
        }
        finally {
            release(courseId, leaseToken);
        }
        return outcome;
    }

    /**
     * Counts the build that just ended for every item that ended it without a usable question (see
     * {@link QuizQuestionPoolItemRepository#FAILED_FOR_GOOD}). An item that reaches {@link #MAX_FAILED_BUILDS} is given up: it keeps its place,
     * so the planner does not create it again, and no build revives it. Each item is saved with the version this build read, so an item another
     * build changed meanwhile is left as that build left it.
     *
     * @param courseId the course whose build ended
     */
    private void countBuildsWithoutAUsableQuestion(long courseId) {
        List<QuizQuestionPoolItem> failed = itemRepository.findFailedForGood(courseId, FAILURE_CALL_FAILED, FAILURE_FILTER_UNUSABLE);
        if (failed.isEmpty()) {
            return;
        }
        ZonedDateTime now = ZonedDateTime.now(ZoneId.systemDefault());
        for (QuizQuestionPoolItem item : failed) {
            item.setFailedBuilds(item.getFailedBuilds() + 1);
            if (item.getFailedBuilds() >= MAX_FAILED_BUILDS) {
                item.setState(QuizQuestionPoolItemState.ABANDONED);
                item.setUpdatedAt(now);
            }
            if (generationService.saveIfStillOwned(item) && item.getState() == QuizQuestionPoolItemState.ABANDONED && log.isInfoEnabled()) {
                log.info("Quiz question pool of course [{}]: gave up lecture unit [{}], {}, section {} after two builds without a usable question", courseId,
                        item.getLectureUnitId(), item.getQuestionType(), sectionLabel(item));
            }
        }
    }

    /** The section of an item as the log names it: its first and last page, or "unknown" before a question named one. */
    private static String sectionLabel(QuizQuestionPoolItem item) {
        return item.getSectionFirstPage() == null ? "unknown" : item.getSectionFirstPage() + "-" + item.getSectionLastPage();
    }

    /**
     * Opens student practice once, when setup asked to open it with the first complete pool, the build that just ended leaves nothing in the
     * course's pool to generate or judge and the pool holds a question students can practice; items that failed for good do not count, while items
     * that failed on a transient failure, which the next build revives, do. Without such a question practice keeps waiting. Practice stays open
     * when later material adds gaps. While the course gives students only reviewed questions, practice opens only when an instructor turns it on
     * by hand, so the request stays stored without effect until the course uses every question again.
     *
     * @param courseId the course whose build ended
     */
    private void openStudentPracticeIfRequestedAndComplete(long courseId) {
        try {
            if (settingsService.opensStudentPracticeWhenComplete(courseId) && !settingsService.usesOnlyReviewedQuestions(courseId) && !hasWorkLeft(courseId)
                    && itemRepository.hasPracticeEligibleQuestions(courseId) && settingsService.openStudentPracticeRequestedWhenComplete(courseId)) {
                log.info("Quiz question pool of course [{}]: the first pool is complete; student practice opened", courseId);
            }
        }
        catch (Exception e) {
            log.error("Quiz question pool of course [{}]: could not open student practice after the first pool was complete", courseId, e);
        }
    }

    /**
     * Whether the course's pool holds items to generate or to judge, counted as the progress counts them, or items that failed on a transient
     * failure, such as a generation call the generator did not answer, which the next build revives.
     *
     * @param courseId the course
     * @return whether a build has work left
     */
    private boolean hasWorkLeft(long courseId) {
        return itemRepository.countByStateForCourse(courseId).stream().anyMatch(count -> count.count() > 0 && UNFINISHED_STATES.contains(count.state()))
                || itemRepository.hasTransientFailures(courseId, FAILURE_CALL_FAILED, FAILURE_FILTER_UNUSABLE);
    }

    /**
     * Works the course's pool to completion: generates every pending item and judges every generated one. Stale claims are released
     * and items that failed on a transient failure are revived first. A build that is asked to stop ends after its current unit of work
     * and deletes the course's pending items.
     *
     * @param courseId   the course whose pool to build
     * @param userId     the user the token usage is attributed to; may be {@code null}
     * @param leaseToken the lease the build runs under; the build stops after the unit of work during which the lease was lost
     * @return what the build did
     */
    public BuildOutcome build(long courseId, @Nullable Long userId, String leaseToken) {
        return build(courseId, userId, leaseToken, null, Integer.MAX_VALUE);
    }

    /**
     * Runs {@link #build(long, Long, String)} until the pool is complete, the deadline has passed or the build has generated questions for
     * {@code generationLimit} items. A build that reaches the deadline ends after its current unit of work and keeps the items it has not
     * worked on. A build that reaches the limit while items are left to generate ends after judging the questions it generated and keeps the
     * remaining items, so the overnight run can give the other courses a turn before it continues this one. A generation call never asks for
     * more questions than the limit leaves, and only the items of calls the generator answered count towards it: a generator that stops
     * answering ends the build as {@link StopReason#GENERATION_UNAVAILABLE}, not as a turn that ended.
     *
     * @param courseId        the course whose pool to build
     * @param userId          the user the token usage is attributed to; may be {@code null}
     * @param leaseToken      the lease the build runs under
     * @param deadline        the time after which the build starts no further unit of work; {@code null} for none
     * @param generationLimit the most items the build generates a question for; {@link Integer#MAX_VALUE} for no limit
     * @return what the build did
     */
    public BuildOutcome build(long courseId, @Nullable Long userId, String leaseToken, @Nullable ZonedDateTime deadline, int generationLimit) {
        modelService.checkConfigured();
        long startedAt = System.nanoTime();
        Course course = courseRepository.findByIdElseThrow(courseId);
        ZonedDateTime now = ZonedDateTime.now();
        int released = itemRepository.releaseStaleClaims(courseId, QuizQuestionPoolItemState.GENERATING, QuizQuestionPoolItemState.PENDING, now.minus(staleClaimAge), now)
                + itemRepository.releaseStaleClaims(courseId, QuizQuestionPoolItemState.FILTERING, QuizQuestionPoolItemState.GENERATED, now.minus(staleClaimAge), now);
        int revived = itemRepository.reviveTransientFailures(courseId, QuizQuestionPoolItemState.FAILED_GENERATION, QuizQuestionPoolItemState.PENDING, FAILURE_CALL_FAILED, now)
                + itemRepository.reviveTransientFailures(courseId, QuizQuestionPoolItemState.FAILED_FILTER, QuizQuestionPoolItemState.GENERATED, FAILURE_FILTER_UNUSABLE, now);
        // An item that ended a build without a usable question gets fresh attempts once more.
        int retried = itemRepository.reviveFailedForGoodToGenerate(courseId, FAILURE_CALL_FAILED, FAILURE_FILTER_UNUSABLE, MAX_FAILED_BUILDS, now)
                + itemRepository.reviveFailedForGoodToJudge(courseId, FAILURE_FILTER_UNUSABLE, MAX_FAILED_BUILDS, now);
        if (released > 0 || revived > 0 || retried > 0) {
            log.info("Quiz question pool of course [{}]: released {} stale claims, revived {} transiently failed items, retried {} items that ended a build without a "
                    + "usable question", courseId, released, revived, retried);
        }

        HyperionCourseSettings settings = Objects.requireNonNullElseGet(buildSettings.get(leaseToken), () -> settingsService.getSettings(courseId));
        // A unit of work can make several model calls: the screening and the figure descriptions that prepare a unit's material, a repeated
        // generation call, a length repair and the repair of an unreadable answer. The build renews its lease after each of them. Once a renewal
        // fails, another build may hold the course: no further model call starts, and the build writes nothing more to the course's items, so the
        // items it claimed wait until a later build releases its stale claims.
        AfterEachCall leaseKept = new AfterEachCall(() -> renewLease(courseId, leaseToken));
        // The preparation of material, which can take a call per slide, also stops as soon as the build was asked to stop or reached its deadline;
        // a generation or a judgement finishes once its call returned, and the loop checks after it whether the build goes on.
        AfterEachCall afterEachCall = new AfterEachCall(
                () -> leaseKept.getAsBoolean() && !isCancelRequested(leaseToken) && (deadline == null || ZonedDateTime.now(ZoneId.systemDefault()).isBefore(deadline)));
        Materials materials = preparationService.materialsOf(course, userId, settings, afterEachCall);
        BuildRun run = new BuildRun(courseId, course, userId, leaseToken, settings, materials, leaseKept);
        StopReason loopEnd = workThrough(run, deadline, generationLimit, afterEachCall);
        long seconds = Duration.ofNanos(System.nanoTime() - startedAt).toSeconds();
        return run.counters.toOutcome(loggedStopReason(run, loopEnd, seconds));
    }

    /**
     * What the units of work of one build need, see {@link #build(long, Long, String, ZonedDateTime, int)}, and how far the build got.
     */
    static final class BuildRun {

        final long courseId;

        private final Course course;

        @Nullable
        private final Long userId;

        private final String leaseToken;

        final HyperionCourseSettings settings;

        final Materials materials;

        /** Renews the build's lease after every model call and stops further calls once a renewal failed. */
        private final AfterEachCall leaseKept;

        private final Counters counters = new Counters();

        /** The items whose generation call the generator answered; the items of a failed call go back to the pool and do not count towards the limit. */
        private int generationsAnswered;

        /**
         * The sections whose batch failed for good as a whole; the build leaves them to the next build, as it would otherwise spend the items of
         * the whole unit on a section whose calls the generator keeps rejecting.
         */
        final Set<SectionOfUnit> givenUp = new HashSet<>();

        private BuildRun(long courseId, Course course, @Nullable Long userId, String leaseToken, HyperionCourseSettings settings, Materials materials, AfterEachCall leaseKept) {
            this.courseId = courseId;
            this.course = course;
            this.userId = userId;
            this.leaseToken = leaseToken;
            this.settings = settings;
            this.materials = materials;
            this.leaseKept = leaseKept;
        }
    }

    /**
     * Works the units of work of a build one after the other, renewing the lease after each, until the build may not go on or nothing is left
     * to work on.
     *
     * @param afterEachCall tells whether the build may go on after a model call that prepared a unit's material
     * @return why the work ended; {@link StopReason#COMPLETED} when nothing is left to work on
     */
    private StopReason workThrough(BuildRun run, @Nullable ZonedDateTime deadline, int generationLimit, AfterEachCall afterEachCall) {
        do {
            StopReason stopReason = nextUnitOfWork(run, deadline, generationLimit, afterEachCall);
            if (stopReason != null) {
                return stopReason;
            }
        }
        while (run.leaseKept.getAsBoolean());
        return StopReason.LEASE_LOST;
    }

    /**
     * Does the next unit of work of a build: judges the next batch of generated items or, while the turn allows, generates the next batch.
     *
     * @return why the build ends instead of or after this unit of work, or {@code null} when it goes on once it renewed its lease
     */
    @Nullable
    private StopReason nextUnitOfWork(BuildRun run, @Nullable ZonedDateTime deadline, int generationLimit, AfterEachCall afterEachCall) {
        if (isCancelRequested(run.leaseToken)) {
            return StopReason.CANCELLED;
        }
        if (deadline != null && !ZonedDateTime.now(ZoneId.systemDefault()).isBefore(deadline)) {
            return StopReason.DEADLINE;
        }
        List<QuizQuestionPoolItem> toJudge = filterStepService.claimJudgeBatch(run.courseId);
        if (!toJudge.isEmpty()) {
            filterStepService.judge(run.course, run.userId, toJudge, run.materials, run.settings, run.counters, run.leaseKept);
            return null;
        }
        if (run.generationsAnswered >= generationLimit) {
            // The questions of this turn are judged; the items left to generate, including those whose question the filter rejected, wait for the next turn.
            boolean pendingLeft = !itemRepository.findAllByCourseIdAndState(run.courseId, QuizQuestionPoolItemState.PENDING, PageRequest.of(0, 1)).isEmpty();
            return pendingLeft ? StopReason.TURN_ENDED : StopReason.COMPLETED;
        }
        return generateNextBatch(run, generationLimit, afterEachCall);
    }

    /**
     * Generates the next batch of a build with at most as many items as its turn leaves, see {@link HyperionQuizQuestionPoolGenerationService#claimBatch}.
     *
     * @return why the build ends after the call, or {@code null} when it goes on once it renewed its lease
     */
    @Nullable
    private StopReason generateNextBatch(BuildRun run, int generationLimit, AfterEachCall afterEachCall) {
        Batch batch = generationService.claimBatch(run, Math.min(generationBatchSize, generationLimit - run.generationsAnswered));
        if (afterEachCall.stopped()) {
            // A model call that prepared a unit's material found that the build may not go on; the loop ends for the reason it found.
            return null;
        }
        if (batch.items().isEmpty()) {
            return StopReason.COMPLETED;
        }
        if (generationService.generate(run.course, run.userId, batch, run.materials, run.settings, run.counters, run.leaseKept)) {
            run.generationsAnswered += batch.items().size();
        }
        giveUpSectionIfFailed(run, batch);
        if (!run.counters.generatorUnavailable()) {
            return null;
        }
        // The loop renews the lease and checks for a cancellation before its next unit of work, which this exit skips. The lease comes first: a build that lost it must not
        // drop the pending items of the course, which belong to the build that took the course over. An accepted cancellation still drops them.
        if (!run.leaseKept.getAsBoolean()) {
            return StopReason.LEASE_LOST;
        }
        return isCancelRequested(run.leaseToken) ? StopReason.CANCELLED : StopReason.GENERATION_UNAVAILABLE;
    }

    /** Leaves the section of a generated batch to the next build when every item of the batch failed for good, see {@link HyperionQuizQuestionPoolGenerationService#claimBatch}. */
    private void giveUpSectionIfFailed(BuildRun run, Batch batch) {
        QuizQuestionPoolItem first = batch.items().getFirst();
        if (!batch.section().isEmpty() && batch.items().stream().allMatch(item -> item.getState() == QuizQuestionPoolItemState.FAILED_GENERATION)) {
            run.givenUp.add(new SectionOfUnit(first.getLectureUnitId(), first.getLanguage(), first.getQuestionType(), batch.section().getFirst().page()));
            if (log.isInfoEnabled()) {
                log.info("Quiz question pool of course [{}]: the batch of lecture unit [{}] on {} failed for good; the build leaves that section to the next build", run.courseId,
                        first.getLectureUnitId(), rangeName(batch.section()));
            }
        }
    }

    /**
     * Logs how a build ended and returns why it stopped. A build that found nothing left to work on but whose every generation call failed stops as
     * {@link StopReason#GENERATION_UNAVAILABLE}; a build that was cancelled drops the items it did not generate yet.
     *
     * @param loopEnd why the work of the build ended, see {@link #workThrough}
     * @param seconds how long the build took
     * @return why the build stopped
     */
    private StopReason loggedStopReason(BuildRun run, StopReason loopEnd, long seconds) {
        long courseId = run.courseId;
        Counters counters = run.counters;
        switch (loopEnd) {
            case CANCELLED -> {
                int dropped = itemRepository.deleteAllByCourseIdAndState(courseId, QuizQuestionPoolItemState.PENDING);
                log.info("Quiz question pool build of course [{}] was cancelled after {} s; {} items that were not generated yet are dropped; {}", courseId, seconds, dropped,
                        counters);
            }
            case DEADLINE ->
                log.info("Quiz question pool build of course [{}] stops at its deadline after {} s; the remaining items wait for the next build; {}", courseId, seconds, counters);
            case TURN_ENDED -> log.info("Quiz question pool build of course [{}] ends its turn after {} s and {} generated items; the remaining items wait for its next turn; {}",
                    courseId, seconds, run.generationsAnswered, counters);
            case GENERATION_UNAVAILABLE -> log.warn(
                    "Quiz question pool build of course [{}] stops after {} s: the generation calls of {} different batches in a row failed; the remaining items wait for the next build; {}",
                    courseId, seconds, MAX_CONSECUTIVE_FAILED_BATCHES, counters);
            case LEASE_LOST ->
                log.warn("Quiz question pool build of course [{}] stops after {} s: its lease expired and another build took over the course; {}", courseId, seconds, counters);
            default -> {
                // nothing was left to work on
                if (counters.everyGenerationCallFailed()) {
                    // Fewer batches than the limit of failed batches in a row can be left, and their items fail with their attempts spent; ending as unavailable lets the
                    // overnight run pause and try the course again, and the next build revives those items.
                    log.warn("Quiz question pool build of course [{}] stops after {} s: every generation call of the build failed; the remaining items wait for the next build; {}",
                            courseId, seconds, counters);
                    return StopReason.GENERATION_UNAVAILABLE;
                }
                log.info("Quiz question pool build of course [{}] finished after {} s; {}", courseId, seconds, counters);
            }
        }
        return loopEnd;
    }

    /**
     * Describes settings in one line for the server log.
     *
     * @param settings the settings
     * @return the description
     */
    static String describe(HyperionCourseSettings settings) {
        return settings.singleChoiceQuestionsPerTenSlides() + " single-choice, "
                + (settings.multipleChoiceEnabled()
                        ? settings.multipleChoiceQuestionsPerTenSlides() + " multiple-choice (" + settings.multipleChoiceMinCorrectOptions() + "-"
                                + settings.multipleChoiceMaxCorrectOptions() + " correct)"
                        : "no multiple-choice")
                + " per 10 slides, difficulty " + settings.easyPercent() + "/" + settings.mediumPercent() + "/" + settings.hardPercent() + " %";
    }
}
