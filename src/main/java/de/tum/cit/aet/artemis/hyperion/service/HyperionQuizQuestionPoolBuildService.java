package de.tum.cit.aet.artemis.hyperion.service;

import static de.tum.cit.aet.artemis.hyperion.service.HyperionUtils.getSanitizedCourseDescription;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionUtils.getSanitizedCourseTitle;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionUtils.sanitizeExerciseContent;

import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolBuild;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolBuildTrigger;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionFilterDecisionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationLanguage;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPendingUnitDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPlanDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolQuestionSectionDTO;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolBuildRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolModelService.Model;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolPreparationService.AfterEachCall;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolPreparationService.ItemMaterial;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolPreparationService.Materials;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.MappedQuestion;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.PoolQuestionsOutput;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Answer;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Reading;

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
 * such as a title page or an outline (see {@link HyperionQuizQuestionPoolScreeningService}); the prompts show such lines as marker lines.
 * For a course with visual analysis on, the pool's generator model also describes the figure on every slide page once per version of the
 * material (see {@link HyperionQuizQuestionPoolFigureService}), and the descriptions become lines of their pages. A build that is asked to
 * stop ends after its current unit of work and drops the items it has not generated yet.
 * <p>
 * {@link #enqueue} reconciles every lecture unit with the material it was last built from, replacing the questions of a unit whose
 * material changed, then tops every cell up to its target; it is idempotent. {@link #build}
 * works the pool to completion in a loop of conditional claims, so a build can be resumed after an interruption and several nodes
 * can share one pool. One build per course runs at a time across the cluster, guarded by an expiring lease that the running build
 * refreshes after every unit of work. Every generation call goes to the pool's own endpoint with its generator model, both provided by
 * {@link HyperionQuizQuestionPoolModelService}.
 */
@Service
@Lazy
@Conditional(HyperionEnabled.class)
public class HyperionQuizQuestionPoolBuildService {

    private static final Logger log = LoggerFactory.getLogger(HyperionQuizQuestionPoolBuildService.class);

    /** The quiz editor's system prompt; the pool's user prompt adds the page range, the line IDs and the competencies of the unit. */
    private static final String PROMPT_GENERATE_POOL_SYSTEM = "/prompts/hyperion/generate_quiz_questions_system.st";

    private static final String PROMPT_GENERATE_POOL_USER = "/prompts/hyperion/generate_quiz_question_pool_user.st";

    private static final String GENERATION_PIPELINE_ID = "HYPERION_QUIZ_POOL_GENERATION";

    /**
     * How the generator builds the wrong options of single- and multiple-choice questions, so that they need the lecture to rule out: a wrong
     * option that the question refutes or nobody would choose, a question that describes the answer and an option set in which only the correct
     * option differs in form let students answer without knowing the material.
     */
    private static final String WRONG_OPTION_INSTRUCTIONS = " Build each wrong option from one specific mistake that a student who knows the lecture only partly would "
            + "make, such as confusing the concept with a related one from the lecture, a true statement that does not answer the question, or a misreading of code, "
            + "a formula, a figure or a definition; "
            + "in a question that involves a calculation, a wrong option can be the result of a plausible miscalculation or of a logical flaw in the calculation "
            + "that a student could reasonably make. A wrong option must not be refuted by the question itself and must not be a choice that a student would rule "
            + "out without knowing the lecture. The question must not describe or name what a correct option says, and no correct option may reuse the wording "
            + "of the question. Write all options in the same form and formatting. When a question asks for advantages, causes, symptoms or remedies, make each "
            + "wrong option something of the same kind that belongs elsewhere, such as an advantage of another concept or a remedy for another problem, never the "
            + "opposite, such as a drawback or a harmful measure. Describe a situation in a question through its circumstances, not through the term, the defining "
            + "phrase or the emphasis that the lecture uses for the answer, and do not let the title hint at the answer. Before you output a question, check each "
            + "wrong option against the question text and replace it if the question itself rules it out or if it stands apart in form from the other options, such "
            + "as the only option without a reason or a set of \"only A\", \"only B\" and \"both\" options.";

    /**
     * How long the options of single- and multiple-choice questions are: about equally long, so that the length of an option gives the answer
     * away in neither direction. An instruction that wants the wrong options longer turns the cue around, and students then pick the shortest.
     */
    private static final String EQUAL_LENGTH_INSTRUCTION = " Write all options with about the same length and level of detail, so that the length of an option gives "
            + "nothing away: no option, correct or wrong, may stand out as clearly longer or shorter than the others.";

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

    /** The fewest testable lines a section of a lecture unit holds, so that a call's questions find enough different lines to test. */
    static final int MIN_RANGE_LINES = 25;

    /** A competency label of the generation prompt, {@code C} and the competency's position counted from 1. */
    private static final Pattern COMPETENCY_LABEL = Pattern.compile("[Cc](\\d{1,3})");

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

    private final HyperionPromptTemplateService templateService;

    private final HyperionQuizQuestionPoolMaterialService materialService;

    private final HyperionQuizQuestionPoolPreparationService preparationService;

    private final HyperionQuizQuestionFilterService filterService;

    private final LLMTokenUsageService llmTokenUsageService;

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
            HyperionPromptTemplateService templateService, HyperionQuizQuestionPoolMaterialService materialService, HyperionQuizQuestionPoolPreparationService preparationService,
            HyperionQuizQuestionFilterService filterService, LLMTokenUsageService llmTokenUsageService, QuizQuestionPoolItemRepository itemRepository,
            HyperionCourseSettingsService settingsService, CourseRepository courseRepository, QuizQuestionPoolBuildRepository buildRepository,
            DistributedDataProvider distributedDataProvider, @Value("${artemis.hyperion.quiz-pool.generation-batch-size:10}") int generationBatchSize,
            @Value("${artemis.hyperion.quiz-pool.stale-claim-minutes:30}") int staleClaimMinutes,
            @Value("${artemis.hyperion.quiz-pool.build-lease-minutes:20}") int buildLeaseMinutes) {
        this.modelService = modelService;
        this.planService = planService;
        this.templateService = templateService;
        this.materialService = materialService;
        this.preparationService = preparationService;
        this.filterService = filterService;
        this.llmTokenUsageService = llmTokenUsageService;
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
    private static final class Counters {

        private int generated;

        private int judged;

        private int accepted;

        private int rejected;

        private int regenerated;

        private int repaired;

        private int lengthRepaired;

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
        private void callFailed(List<Long> itemIds) {
            failedGenerationCalls++;
            if (consecutiveFailedBatches == 0 || !lastFailedBatchItemIds.containsAll(itemIds)) {
                consecutiveFailedBatches++;
                lastFailedBatchItemIds = Set.copyOf(itemIds);
            }
        }

        /** Notes that the generator answered, whatever the answer was. */
        private void callAnswered() {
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

        private void failed(@Nullable String reason) {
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
            if (saveIfStillOwned(item) && item.getState() == QuizQuestionPoolItemState.ABANDONED && log.isInfoEnabled()) {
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
        return new BuildRun(courseId, course, userId, leaseToken, settings, materials, leaseKept).run(startedAt, deadline, generationLimit, afterEachCall);
    }

    /**
     * One run of {@link #build(long, Long, String, ZonedDateTime, int)}: what its units of work need, how far it got, and the loop that works
     * through them.
     */
    private final class BuildRun {

        private final long courseId;

        private final Course course;

        @Nullable
        private final Long userId;

        private final String leaseToken;

        private final HyperionCourseSettings settings;

        private final Materials materials;

        /** Renews the build's lease after every model call and stops further calls once a renewal failed. */
        private final AfterEachCall leaseKept;

        private final Counters counters = new Counters();

        /** The items whose generation call the generator answered; the items of a failed call go back to the pool and do not count towards the limit. */
        private int generationsAnswered;

        /**
         * The sections whose batch failed for good as a whole; the build leaves them to the next build, as it would otherwise spend the items of
         * the whole unit on a section whose calls the generator keeps rejecting.
         */
        private final Set<SectionOfUnit> givenUp = new HashSet<>();

        private BuildRun(long courseId, Course course, @Nullable Long userId, String leaseToken, HyperionCourseSettings settings, Materials materials, AfterEachCall leaseKept) {
            this.courseId = courseId;
            this.course = course;
            this.userId = userId;
            this.leaseToken = leaseToken;
            this.settings = settings;
            this.materials = materials;
            this.leaseKept = leaseKept;
        }

        /**
         * Works through the build, see {@link #workThrough}, and logs how it ended.
         *
         * @param startedAt       when the build started, as {@link System#nanoTime()} gave it
         * @param deadline        the time after which the build starts no further unit of work; {@code null} for none
         * @param generationLimit the most items the build generates a question for; {@link Integer#MAX_VALUE} for no limit
         * @param afterEachCall   tells whether the build may go on after a model call that prepared a unit's material
         * @return what the build did
         */
        private BuildOutcome run(long startedAt, @Nullable ZonedDateTime deadline, int generationLimit, AfterEachCall afterEachCall) {
            StopReason loopEnd = workThrough(deadline, generationLimit, afterEachCall);
            long seconds = Duration.ofNanos(System.nanoTime() - startedAt).toSeconds();
            return counters.toOutcome(loggedStopReason(loopEnd, seconds));
        }

        /**
         * Works the units of work of a build one after the other, renewing the lease after each, until the build may not go on or nothing is left
         * to work on.
         *
         * @param afterEachCall tells whether the build may go on after a model call that prepared a unit's material
         * @return why the work ended; {@link StopReason#COMPLETED} when nothing is left to work on
         */
        private StopReason workThrough(@Nullable ZonedDateTime deadline, int generationLimit, AfterEachCall afterEachCall) {
            do {
                StopReason stopReason = nextUnitOfWork(deadline, generationLimit, afterEachCall);
                if (stopReason != null) {
                    return stopReason;
                }
            }
            while (leaseKept.getAsBoolean());
            return StopReason.LEASE_LOST;
        }

        /**
         * Does the next unit of work of a build: judges the next batch of generated items or, while the turn allows, generates the next batch.
         *
         * @return why the build ends instead of or after this unit of work, or {@code null} when it goes on once it renewed its lease
         */
        @Nullable
        private StopReason nextUnitOfWork(@Nullable ZonedDateTime deadline, int generationLimit, AfterEachCall afterEachCall) {
            if (isCancelRequested(leaseToken)) {
                return StopReason.CANCELLED;
            }
            if (deadline != null && !ZonedDateTime.now(ZoneId.systemDefault()).isBefore(deadline)) {
                return StopReason.DEADLINE;
            }
            List<QuizQuestionPoolItem> toJudge = claimJudgeBatch(courseId);
            if (!toJudge.isEmpty()) {
                judge(course, userId, toJudge, materials, settings, counters, leaseKept);
                return null;
            }
            if (generationsAnswered >= generationLimit) {
                // The questions of this turn are judged; the items left to generate, including those whose question the filter rejected, wait for the next turn.
                boolean pendingLeft = !itemRepository.findAllByCourseIdAndState(courseId, QuizQuestionPoolItemState.PENDING, PageRequest.of(0, 1)).isEmpty();
                return pendingLeft ? StopReason.TURN_ENDED : StopReason.COMPLETED;
            }
            return generateNextBatch(generationLimit, afterEachCall);
        }

        /**
         * Generates the next batch of a build with at most as many items as its turn leaves, see {@link #claimBatch}.
         *
         * @return why the build ends after the call, or {@code null} when it goes on once it renewed its lease
         */
        @Nullable
        private StopReason generateNextBatch(int generationLimit, AfterEachCall afterEachCall) {
            Batch batch = claimBatch(courseId, materials, settings, Math.min(generationBatchSize, generationLimit - generationsAnswered), givenUp);
            if (afterEachCall.stopped()) {
                // A model call that prepared a unit's material found that the build may not go on; the loop ends for the reason it found.
                return null;
            }
            if (batch.items().isEmpty()) {
                return StopReason.COMPLETED;
            }
            if (generate(course, userId, batch, materials, settings, counters, leaseKept)) {
                generationsAnswered += batch.items().size();
            }
            giveUpSectionIfFailed(batch);
            if (!counters.generatorUnavailable()) {
                return null;
            }
            // The loop renews the lease and checks for a cancellation before its next unit of work, which this exit skips. The lease comes first: a build that lost it must not
            // drop the pending items of the course, which belong to the build that took the course over. An accepted cancellation still drops them.
            if (!leaseKept.getAsBoolean()) {
                return StopReason.LEASE_LOST;
            }
            return isCancelRequested(leaseToken) ? StopReason.CANCELLED : StopReason.GENERATION_UNAVAILABLE;
        }

        /** Leaves the section of a generated batch to the next build when every item of the batch failed for good, see {@link #claimBatch}. */
        private void giveUpSectionIfFailed(Batch batch) {
            QuizQuestionPoolItem first = batch.items().getFirst();
            if (!batch.section().isEmpty() && batch.items().stream().allMatch(item -> item.getState() == QuizQuestionPoolItemState.FAILED_GENERATION)) {
                givenUp.add(new SectionOfUnit(first.getLectureUnitId(), first.getLanguage(), first.getQuestionType(), batch.section().getFirst().page()));
                if (log.isInfoEnabled()) {
                    log.info("Quiz question pool of course [{}]: the batch of lecture unit [{}] on {} failed for good; the build leaves that section to the next build", courseId,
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
        private StopReason loggedStopReason(StopReason loopEnd, long seconds) {
            switch (loopEnd) {
                case CANCELLED -> {
                    int dropped = itemRepository.deleteAllByCourseIdAndState(courseId, QuizQuestionPoolItemState.PENDING);
                    log.info("Quiz question pool build of course [{}] was cancelled after {} s; {} items that were not generated yet are dropped; {}", courseId, seconds, dropped,
                            counters);
                }
                case DEADLINE -> log.info("Quiz question pool build of course [{}] stops at its deadline after {} s; the remaining items wait for the next build; {}", courseId,
                        seconds, counters);
                case TURN_ENDED ->
                    log.info("Quiz question pool build of course [{}] ends its turn after {} s and {} generated items; the remaining items wait for its next turn; {}", courseId,
                            seconds, generationsAnswered, counters);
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
                        log.warn(
                                "Quiz question pool build of course [{}] stops after {} s: every generation call of the build failed; the remaining items wait for the next build; {}",
                                courseId, seconds, counters);
                        return StopReason.GENERATION_UNAVAILABLE;
                    }
                    log.info("Quiz question pool build of course [{}] finished after {} s; {}", courseId, seconds, counters);
                }
            }
            return loopEnd;
        }
    }

    /**
     * Claims up to {@link HyperionQuizQuestionFilterService#QUESTIONS_PER_CALL} generated items of the lecture unit, language and question type
     * the oldest generated item belongs to, so one filter call checks them all; the oldest comes first.
     */
    private List<QuizQuestionPoolItem> claimJudgeBatch(long courseId) {
        List<QuizQuestionPoolItem> generated = itemRepository.findAllByCourseIdAndState(courseId, QuizQuestionPoolItemState.GENERATED, PageRequest.of(0, 1));
        if (generated.isEmpty()) {
            return List.of();
        }
        QuizQuestionPoolItem first = generated.getFirst();
        List<QuizQuestionPoolItem> candidates = itemRepository
                .findAllOfUnitWithState(courseId, first.getLectureUnitId(), first.getLanguage(), first.getQuestionType(), QuizQuestionPoolItemState.GENERATED).stream()
                .sorted(Comparator.comparing((QuizQuestionPoolItem item) -> !item.getId().equals(first.getId())).thenComparing(QuizQuestionPoolItem::getId))
                .limit(HyperionQuizQuestionFilterService.QUESTIONS_PER_CALL).toList();
        List<QuizQuestionPoolItem> claimed = new ArrayList<>();
        for (QuizQuestionPoolItem candidate : candidates) {
            if (claim(candidate, QuizQuestionPoolItemState.GENERATED, QuizQuestionPoolItemState.FILTERING)) {
                claimed.add(candidate);
            }
        }
        return claimed;
    }

    /**
     * The items one generation call serves and the section of their lecture unit it asks about.
     *
     * @param items   the claimed items, in the order the call lists their difficulties
     * @param section the lines of the section; empty when the unit's material cannot be read
     */
    private record Batch(List<QuizQuestionPoolItem> items, List<MaterialLine> section) {
    }

    /**
     * A section of a lecture unit for the questions of one language and type, named by its first page, which stays the same while the settings
     * of a build do.
     *
     * @param lectureUnitId the lecture unit
     * @param language      the language of the questions
     * @param questionType  the question type
     * @param firstPage     the first page (or paragraph) of the section
     */
    private record SectionOfUnit(long lectureUnitId, QuizQuestionGenerationLanguage language, QuizQuestionGenerationType questionType, int firstPage) {
    }

    /**
     * Claims the items of the next generation call. The build works through the course in its order (see {@link #inCourseOrder}) and serves the
     * first lecture unit and question type with pending items. Of the unit's sections (see {@link #sectionsOf}), the call goes to the first that
     * holds fewer questions than its share of the unit's target (see {@link #nextSection}) and asks for the missing ones, at most
     * {@link #generationBatchSize} and no more than {@code maxItems}, so that a build never generates more items than its limit allows. The
     * questions are counted by the lines they test (see {@link #questionsPerSection}), so a section that the questions of an earlier layout
     * already cover, as after the course raised its questions per 10 slides, receives only what it still lacks. The call takes pending items of the
     * unit and type whose difficulties follow the unit's missing questions (see {@link #byMissingDifficulty}). The choice depends only on the
     * stored items, so a call that failed is repeated with the same items. A section whose batch failed for good as a whole, such as one whose
     * calls the generator kept rejecting, is left to the next build, and so is a unit and type whose only short sections are such sections. When the unit's material cannot be
     * read, pending items
     * are claimed without a section and {@link #generate} records why they fail.
     *
     * @param givenUp the sections this build left to the next build
     */
    private Batch claimBatch(long courseId, Materials materials, HyperionCourseSettings settings, int maxItems, Set<SectionOfUnit> givenUp) {
        int limit = Math.min(generationBatchSize, maxItems);
        for (QuizQuestionPoolPendingUnitDTO unit : inCourseOrder(itemRepository.findPendingUnits(courseId))) {
            Batch batch = claimBatchOf(courseId, unit, materials, settings, limit, givenUp);
            if (batch != null) {
                return batch;
            }
        }
        return new Batch(List.of(), List.of());
    }

    /**
     * Claims the items of the next generation call of one lecture unit and question type, see {@link #claimBatch}.
     *
     * @param limit the most items the call may take
     * @return the batch, or {@code null} when the unit and type have no pending items or no section to go to
     */
    @Nullable
    private Batch claimBatchOf(long courseId, QuizQuestionPoolPendingUnitDTO unit, Materials materials, HyperionCourseSettings settings, int limit, Set<SectionOfUnit> givenUp) {
        List<QuizQuestionPoolItem> pending = itemRepository.findAllOfUnitWithState(courseId, unit.lectureUnitId(), unit.language(), unit.questionType(),
                QuizQuestionPoolItemState.PENDING);
        if (pending.isEmpty()) {
            return null;
        }
        ItemMaterial material = materials.materialFor(unit.lectureUnitId());
        if (material.stopped()) {
            return new Batch(List.of(), List.of());
        }
        if (material.failure() != null) {
            return new Batch(claimAll(byMissingDifficulty(pending, limit)), List.of());
        }
        List<List<MaterialLine>> sections = sectionsOf(material, unit.questionType(), settings);
        int target = targetOf(material, unit.questionType(), settings);
        int[] questions = questionsPerSection(itemRepository.findQuestionSections(courseId, unit.lectureUnitId(), unit.language(), unit.questionType()), sections,
                pageOf(material));
        Set<Integer> givenUpHere = IntStream.range(0, sections.size())
                .filter(index -> givenUp.contains(new SectionOfUnit(unit.lectureUnitId(), unit.language(), unit.questionType(), sections.get(index).getFirst().page()))).boxed()
                .collect(Collectors.toSet());
        int section = nextSection(questions, target, givenUpHere);
        if (section < 0) {
            return null;
        }
        int missing = shareOf(section, sections.size(), target) - questions[section];
        if (log.isDebugEnabled()) {
            log.debug("Quiz question pool of course [{}]: lecture unit [{}], {}, section {} of {} ({}) holds {} of its {} questions", courseId, unit.lectureUnitId(),
                    unit.questionType(), section + 1, sections.size(), rangeName(sections.get(section)), questions[section], questions[section] + missing);
        }
        return new Batch(claimAll(byMissingDifficulty(pending, missing > 0 ? Math.min(missing, limit) : limit)), sections.get(section));
    }

    /** Claims the given pending items for generation, in their order; an item that changed since it was read is left out. */
    private List<QuizQuestionPoolItem> claimAll(List<QuizQuestionPoolItem> items) {
        List<QuizQuestionPoolItem> claimed = new ArrayList<>();
        for (QuizQuestionPoolItem item : items) {
            if (claim(item, QuizQuestionPoolItemState.PENDING, QuizQuestionPoolItemState.GENERATING)) {
                claimed.add(item);
            }
        }
        return claimed;
    }

    /**
     * Orders the lecture units and question types with pending items as a build works through them: the units by the start date of their
     * lecture, lectures without a start date last, then by lecture, by their place in the lecture and by id, and the question types of a unit in
     * the order of {@link QuizQuestionGenerationType}.
     *
     * @param units the lecture units, languages and question types with pending items
     * @return them in the order of the course
     */
    static List<QuizQuestionPoolPendingUnitDTO> inCourseOrder(Collection<QuizQuestionPoolPendingUnitDTO> units) {
        return units.stream()
                .sorted(Comparator.comparing(QuizQuestionPoolPendingUnitDTO::lectureStartDate, Comparator.nullsLast(Comparator.comparing(ZonedDateTime::toInstant)))
                        .thenComparingLong(QuizQuestionPoolPendingUnitDTO::lectureId).thenComparingInt(QuizQuestionPoolPendingUnitDTO::lectureUnitOrder)
                        .thenComparingLong(QuizQuestionPoolPendingUnitDTO::lectureUnitId).thenComparing(QuizQuestionPoolPendingUnitDTO::questionType)
                        .thenComparing(QuizQuestionPoolPendingUnitDTO::language))
                .toList();
    }

    /**
     * The sections a unit's material is cut into for the questions of one type, one per call of the type's target (see {@link #rangeCount}), each
     * with at least {@link #MIN_RANGE_LINES} testable lines; fewer when the testable lines do not allow that many.
     */
    private List<List<MaterialLine>> sectionsOf(ItemMaterial material, QuizQuestionGenerationType questionType, HyperionCourseSettings settings) {
        return HyperionQuizQuestionPoolMaterial.pageRanges(material.lines(), material.notAssessable(),
                rangeCount(targetOf(material, questionType, settings), testableLines(material), generationBatchSize), MIN_RANGE_LINES);
    }

    /**
     * The number of questions of one type the plan gave the item's lecture unit, from the slides the plan counted, see
     * {@link HyperionQuizQuestionPoolPlanService#targetOf}.
     */
    private int targetOf(ItemMaterial material, QuizQuestionGenerationType questionType, HyperionCourseSettings settings) {
        return HyperionQuizQuestionPoolPlanService.targetOf(material.slides(), questionType, settings, generationBatchSize);
    }

    /**
     * The unit's lines that hold something to test, not counting speech attached to a page or the description of a figure on a page with lines
     * to test of its own, so that a unit's sections do not depend on its transcript or visual analysis (see
     * {@link HyperionQuizQuestionPoolMaterial#countedLines}).
     */
    private static int testableLines(ItemMaterial material) {
        return HyperionQuizQuestionPoolMaterial.countedLines(material.lines(), material.notAssessable()).size();
    }

    /** The page (or paragraph) of every line of a unit's material, by line ID. */
    private static Map<String, Integer> pageOf(ItemMaterial material) {
        return material.lines().stream().collect(Collectors.toMap(MaterialLine::id, MaterialLine::page, (first, second) -> first));
    }

    /**
     * Returns into how many sections a lecture unit is cut for the questions of one type: one per call of {@code questionsPerCall}
     * questions, but no more than leave every section {@link #MIN_RANGE_LINES} testable lines, and at least one. A unit too small for its
     * questions thus gets fewer sections, each with a larger share.
     *
     * @param questions        the questions of the type the plan gives the unit, a multiple of {@code questionsPerCall}
     * @param testableLines    the unit's lines that hold something to test
     * @param questionsPerCall the questions one generation call asks for at most
     * @return the number of sections
     */
    static int rangeCount(int questions, int testableLines, int questionsPerCall) {
        return Math.clamp(Math.ceilDiv(questions, questionsPerCall), 1, Math.max(1, testableLines / MIN_RANGE_LINES));
    }

    /**
     * Returns the share of one section of a unit's target: the target split as evenly as possible over the sections, later sections taking
     * the remainder.
     *
     * @param section  the index of the section, from 0
     * @param sections the number of sections
     * @param target   the questions of the type the plan gives the unit
     * @return the questions the section is to hold
     */
    static int shareOf(int section, int sections, int target) {
        return (int) ((long) (section + 1) * target / sections - (long) section * target / sections);
    }

    /**
     * Returns the section the next call of a lecture unit and question type goes to: the first that holds fewer questions than its share,
     * leaving out the sections the build gave up on. When every section holds its share while items are pending, as when the course lowered its
     * questions per 10 slides with items left to generate, the call goes to the section with the fewest questions for its share, the earlier one on
     * a tie. When only sections the build gave up on fall short, the pending items wait for the next build rather than overfill another section.
     *
     * @param questions the questions of every section, see {@link #questionsPerSection}
     * @param target    the questions of the type the plan gives the unit
     * @param givenUp   the indices of the sections the build gave up on
     * @return the index of the section, from 0, or -1 when the call has no section to go to
     */
    static int nextSection(int[] questions, int target, Set<Integer> givenUp) {
        int fewest = -1;
        boolean shortButGivenUp = false;
        for (int section = 0; section < questions.length; section++) {
            int missing = shareOf(section, questions.length, target) - questions[section];
            if (givenUp.contains(section)) {
                shortButGivenUp |= missing > 0;
            }
            else if (missing > 0) {
                return section;
            }
            else if (fewest < 0 || missing > shareOf(fewest, questions.length, target) - questions[fewest]) {
                fewest = section;
            }
        }
        return shortButGivenUp ? -1 : fewest;
    }

    /**
     * Counts the questions of one lecture unit and question type per section, each for the section {@link #sectionOf} names.
     *
     * @param questions where the questions lie, see {@link QuizQuestionPoolItemRepository#findQuestionSections}
     * @param sections  the unit's current sections, in order
     * @param pageOf    the page of every line of the unit's material, by line ID
     * @return the questions of every section, in the order of the sections
     */
    static int[] questionsPerSection(List<QuizQuestionPoolQuestionSectionDTO> questions, List<List<MaterialLine>> sections, Map<String, Integer> pageOf) {
        List<Integer> firstPages = firstPagesOf(sections);
        int[] counts = new int[sections.size()];
        for (QuizQuestionPoolQuestionSectionDTO question : questions) {
            counts[sectionOf(question.testedLines(), question.sectionFirstPage(), question.sectionLastPage(), firstPages, pageOf)]++;
        }
        return counts;
    }

    /**
     * Returns the section a question counts for: the section that holds most of the lines it tests, the earlier one on a tie; for a question
     * that tests no line of the material, the section that holds the middle of the section it was generated on; and for a question without
     * either, the first section. Only the current sections matter, so the questions are counted correctly after the sections changed, as when
     * the course raised its questions per 10 slides.
     *
     * @param testedLines      the IDs of the lines the question tests, or {@code null}
     * @param sectionFirstPage the first page of the section the question was generated on, or {@code null}
     * @param sectionLastPage  the last page of that section, or {@code null}
     * @param firstPages       the first page of every current section, in ascending order
     * @param pageOf           the page of every line of the material, by line ID
     * @return the index of the section, from 0
     */
    static int sectionOf(@Nullable List<String> testedLines, @Nullable Integer sectionFirstPage, @Nullable Integer sectionLastPage, List<Integer> firstPages,
            Map<String, Integer> pageOf) {
        int[] lines = new int[firstPages.size()];
        if (testedLines != null) {
            testedLines.stream().map(pageOf::get).filter(Objects::nonNull).forEach(page -> lines[sectionOfPage(page, firstPages)]++);
        }
        int most = 0;
        for (int section = 1; section < lines.length; section++) {
            if (lines[section] > lines[most]) {
                most = section;
            }
        }
        if (lines[most] > 0) {
            return most;
        }
        if (sectionFirstPage != null && sectionLastPage != null) {
            return sectionOfPage((sectionFirstPage + sectionLastPage) / 2, firstPages);
        }
        return 0;
    }

    /** The section a page lies in: the last section that starts at or before it, or the first section. */
    private static int sectionOfPage(int page, List<Integer> firstPages) {
        int section = 0;
        while (section + 1 < firstPages.size() && firstPages.get(section + 1) <= page) {
            section++;
        }
        return section;
    }

    /** The first page of every section, in order. */
    private static List<Integer> firstPagesOf(List<List<MaterialLine>> sections) {
        return sections.stream().map(section -> section.getFirst().page()).toList();
    }

    /**
     * Picks the pending items of one lecture unit and question type that a call generates, so that their difficulties follow the unit's missing
     * questions: the call's questions are split over the difficulties in proportion to the pending items of each (see
     * {@link HyperionQuizQuestionPoolPlanService#splitByWeights}) and listed round-robin, the easier first, so that one call mixes the
     * difficulties. Of each difficulty, the items with the lowest index come first.
     *
     * @param pending the pending items of the unit and question type
     * @param count   how many items to pick; no more than are pending
     * @return the picked items, in the order the call lists them
     */
    static List<QuizQuestionPoolItem> byMissingDifficulty(List<QuizQuestionPoolItem> pending, int count) {
        QuizQuestionDifficulty[] difficulties = QuizQuestionDifficulty.values();
        List<Deque<QuizQuestionPoolItem>> queues = new ArrayList<>();
        int[] weights = new int[difficulties.length];
        for (QuizQuestionDifficulty difficulty : difficulties) {
            Deque<QuizQuestionPoolItem> queue = pending.stream().filter(item -> item.getDifficulty() == difficulty)
                    .sorted(Comparator.comparingInt(QuizQuestionPoolItem::getItemIndex).thenComparing(QuizQuestionPoolItem::getId))
                    .collect(Collectors.toCollection(ArrayDeque::new));
            queues.add(queue);
            weights[difficulty.ordinal()] = queue.size();
        }
        int[] quotas = HyperionQuizQuestionPoolPlanService.splitByWeights(Math.min(count, pending.size()), weights);
        List<QuizQuestionPoolItem> picked = new ArrayList<>();
        boolean picking = true;
        while (picking) {
            picking = false;
            for (int index = 0; index < difficulties.length; index++) {
                if (quotas[index] > 0) {
                    picked.add(queues.get(index).removeFirst());
                    quotas[index]--;
                    picking = true;
                }
            }
        }
        return picked;
    }

    private boolean claim(QuizQuestionPoolItem item, QuizQuestionPoolItemState from, QuizQuestionPoolItemState to) {
        ZonedDateTime now = ZonedDateTime.now();
        if (itemRepository.claim(item.getId(), from, to, now, item.getVersion()) != 1) {
            return false;
        }
        item.setState(to);
        item.setClaimedAt(now);
        item.setUpdatedAt(now);
        item.setVersion(item.getVersion() + 1);
        return true;
    }

    /**
     * Generates the questions of a batch with one call and stores every usable one; an item without one goes back to the pool while it has attempts left.
     * A question tests the lines it names of the requested section; one that names lines but none of the section, such as lines of another section
     * or IDs the material does not have, is no usable question, since it would count for another section. A question that names no line counts
     * for the section it was generated on. When the build lost its lease during the call, nothing is stored and
     * the items keep their claims.
     *
     * @param leaseKept renews the build's lease after every model call and stops further calls once a renewal failed
     * @return whether the generator answered the call; {@code false} when the call failed, the build lost its lease or the unit's material could not be read
     */
    private boolean generate(Course course, @Nullable Long userId, Batch claimed, Materials materials, HyperionCourseSettings settings, Counters counters,
            AfterEachCall leaseKept) {
        List<QuizQuestionPoolItem> batch = claimed.items();
        QuizQuestionPoolItem first = batch.getFirst();
        ItemMaterial material = materials.materialFor(first.getLectureUnitId());
        if (material.failure() != null) {
            log.warn("Quiz question pool of course [{}]: {} items of lecture unit [{}] cannot be generated: {}", course.getId(), batch.size(), first.getLectureUnitId(),
                    material.failure());
            batch.forEach(item -> recordGenerationFailure(item, material.failure(), false, counters));
            return false;
        }

        String systemPrompt = templateService.render(PROMPT_GENERATE_POOL_SYSTEM, Map.of());
        String userPrompt = templateService.renderObject(PROMPT_GENERATE_POOL_USER, Map.ofEntries(Map.entry("courseTitle", getSanitizedCourseTitle(course)),
                Map.entry("courseDescription", getSanitizedCourseDescription(course)), Map.entry("groundingBlock", material.groundingBlock()),
                Map.entry("competencies", material.competencyBlock()), Map.entry("rangeName", rangeName(claimed.section())),
                Map.entry("firstLine", claimed.section().getFirst().id()), Map.entry("lastLine", claimed.section().getLast().id()),
                Map.entry("range",
                        sanitizeExerciseContent(HyperionQuizQuestionPoolMaterial.render(claimed.section(), materialService.maxMaterialCharacters(), material.notAssessable()))),
                Map.entry("language", first.getLanguage().getValue()), Map.entry("questionType", first.getQuestionType().getValue()), Map.entry("numberOfQuestions", batch.size()),
                Map.entry("optionCount", HyperionQuizQuestionChecks.optionCountFor(first.getQuestionType())),
                Map.entry("correctOptionCounts", correctOptionCounts(batch, settings)), Map.entry("optionInstructions", optionInstructions(first.getQuestionType())),
                Map.entry("difficulties", batch.stream().map(item -> String.valueOf(item.getDifficulty().getPromptValue())).collect(Collectors.joining(", "))),
                Map.entry("format", HyperionQuizQuestionPoolQuestionMapper.OUTPUT.format())));

        Answer<PoolQuestionsOutput> answer;
        try {
            answer = askGenerator(course, userId, systemPrompt, userPrompt, leaseKept);
            if (answer.reading() == Reading.EMPTY || answer.reading() == Reading.CUT_OFF) {
                // The generator answered, so a failure of the call asked once more does not say that it is unavailable.
                counters.callAnswered();
                // A reasoning model sometimes spends its whole answer on reasoning and returns no text; the same prompt usually succeeds when asked once more.
                log.info("Quiz question pool of course [{}]: the generation answer for lecture unit [{}] was {}; asking once more", course.getId(), first.getLectureUnitId(),
                        answer.reading());
                answer = askGenerator(course, userId, systemPrompt, userPrompt, leaseKept);
            }
        }
        catch (Exception e) {
            log.warn("Generation of {} pool questions for lecture unit [{}] in course [{}] failed", batch.size(), first.getLectureUnitId(), course.getId(), e);
            counters.callFailed(batch.stream().map(QuizQuestionPoolItem::getId).toList());
            batch.forEach(item -> recordGenerationFailure(item, FAILURE_CALL_FAILED, true, counters));
            return false;
        }
        if (answer.reading() == Reading.STOPPED) {
            log.warn("Quiz question pool of course [{}]: the build lost its lease during the generation call for lecture unit [{}]; its {} questions are discarded", course.getId(),
                    first.getLectureUnitId(), batch.size());
            return false;
        }
        counters.callAnswered();
        if (answer.reading() != Reading.STRICT) {
            log.info("Quiz question pool of course [{}]: the generation answer for lecture unit [{}] was read as {}", course.getId(), first.getLectureUnitId(), answer.reading());
        }

        List<MappedQuestion> questions = HyperionQuizQuestionPoolQuestionMapper.mapQuestions(answer, first.getQuestionType(), course.getId(),
                batch.stream().map(item -> correctOptionCountFor(item, settings)).toList(), settings.multipleChoiceMaxCorrectOptions());
        // A question counts for the section of the lines it tests (see sectionOf), so it tests only the lines of the requested section.
        Set<String> sectionLineIds = claimed.section().stream().map(MaterialLine::id).collect(Collectors.toSet());
        int usable = 0;
        int otherDifficulty = 0;
        for (int index = 0; index < batch.size(); index++) {
            QuizQuestionPoolItem item = batch.get(index);
            MappedQuestion mapped = questions.get(index);
            if (storeGenerated(item, mapped, claimed.section(), sectionLineIds, material, course.getId(), counters)) {
                usable++;
                if (namesOtherDifficulty(mapped, item)) {
                    otherDifficulty++;
                }
            }
        }
        if (usable < batch.size()) {
            log.warn("Generation for lecture unit [{}] in course [{}] yielded {} usable questions for {} items", first.getLectureUnitId(), course.getId(), usable, batch.size());
        }
        if (otherDifficulty > 0) {
            log.info("Quiz question pool of course [{}]: {} of {} questions for lecture unit [{}] name another difficulty than their position asked for", course.getId(),
                    otherDifficulty, usable, first.getLectureUnitId());
        }
        return true;
    }

    /** Whether a generated question names another difficulty than the position of its item asked for; one that names none does not. */
    private static boolean namesOtherDifficulty(MappedQuestion mapped, QuizQuestionPoolItem item) {
        return mapped.difficulty() != null && mapped.difficulty() != item.getDifficulty().getPromptValue();
    }

    /**
     * Stores the question a generation call returned for an item when it is usable, see {@link #generate}: a question that names lines, but
     * none of the requested section, is no usable question; its item records why.
     *
     * @param section        the lines of the section the call asked about
     * @param sectionLineIds the IDs of those lines
     * @return whether the question was usable and stored
     */
    private boolean storeGenerated(QuizQuestionPoolItem item, MappedQuestion mapped, List<MaterialLine> section, Set<String> sectionLineIds, ItemMaterial material, long courseId,
            Counters counters) {
        if (mapped.question() == null) {
            recordGenerationFailure(item, noValidQuestion(mapped.defect()), true, counters);
            return false;
        }
        List<String> testedLines = mapped.lines().stream().filter(sectionLineIds::contains).distinct().toList();
        if (!mapped.lines().isEmpty() && testedLines.isEmpty()) {
            recordGenerationFailure(item, noValidQuestion(HyperionQuizQuestionChecks.Defect.OUTSIDE_SECTION), true, counters);
            return false;
        }
        int attempt = item.getGenerationAttempts() + 1;
        item.setQuestion(withShuffledOptions(mapped.question(), optionOrderSeed(item.getId(), attempt)));
        item.setCompetencyIds(competencyIdsOf(mapped.competencyLabels(), material.competencies(), courseId, item.getLectureUnitId()));
        item.setTestedLines(testedLines);
        item.setSectionFirstPage(section.getFirst().page());
        item.setSectionLastPage(section.getLast().page());
        item.setGeneratorModel(modelService.generatorModel());
        item.setGenerationAttempts(attempt);
        item.setFailure(null);
        item.setState(QuizQuestionPoolItemState.GENERATED);
        item.setClaimedAt(null);
        item.setUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()));
        if (saveIfStillOwned(item)) {
            counters.generated++;
        }
        return true;
    }

    private Answer<PoolQuestionsOutput> askGenerator(Course course, @Nullable Long userId, String systemPrompt, String userPrompt, BooleanSupplier afterEachCall) {
        return modelService.ask(Model.GENERATOR, systemPrompt, userPrompt, HyperionQuizQuestionPoolQuestionMapper.OUTPUT,
                HyperionQuizQuestionPoolModelService.usageTracker(llmTokenUsageService, GENERATION_PIPELINE_ID, course.getId(), userId), afterEachCall);
    }

    /**
     * Names a page range as the prompt refers to it, such as {@code pages 3 to 17} of slides or {@code paragraphs 2 to 5} of a text.
     *
     * @param range the lines of the range, not empty
     * @return the name
     */
    static String rangeName(List<MaterialLine> range) {
        boolean slides = range.getFirst().part() == HyperionQuizQuestionPoolMaterial.Part.SLIDES;
        int from = range.getFirst().page();
        int to = range.getLast().page();
        if (from == to) {
            return (slides ? "page " : "paragraph ") + from;
        }
        return (slides ? "pages " : "paragraphs ") + from + " to " + to;
    }

    /**
     * Resolves the competency labels the model gave a question to the competencies linked to the question's lecture unit; the call listed
     * them as {@code C1}, {@code C2}, … in this order. Labels that name none of them are ignored, and a question left without a competency
     * assesses all of them.
     *
     * @param labels        the labels the model gave the question
     * @param competencies  the competencies linked to the unit, in the order the call listed them
     * @param courseId      the course, for logging
     * @param lectureUnitId the unit, for logging
     * @return the ids of the competencies the question assesses
     */
    static Set<Long> competencyIdsOf(List<String> labels, List<CourseCompetency> competencies, long courseId, long lectureUnitId) {
        Set<Long> ids = new TreeSet<>();
        for (String label : labels) {
            int index = competencyIndexOf(label);
            if (index >= 0 && index < competencies.size()) {
                ids.add(competencies.get(index).getId());
            }
        }
        if (ids.isEmpty()) {
            log.info("Quiz question pool of course [{}]: a question of lecture unit [{}] named none of the unit's competencies ({}); it assesses all of them", courseId,
                    lectureUnitId, labels);
            competencies.forEach(competency -> ids.add(competency.getId()));
        }
        return ids;
    }

    /** The zero-based position a label such as {@code C2} or {@code c2} names, or -1 for anything else. */
    private static int competencyIndexOf(@Nullable String label) {
        if (label == null) {
            return -1;
        }
        Matcher matcher = COMPETENCY_LABEL.matcher(label.strip());
        return matcher.matches() ? Integer.parseInt(matcher.group(1)) - 1 : -1;
    }

    /**
     * Returns how many answer options a question generated for the item must mark correct: one for single-choice and true-false
     * items, and for multiple-choice items every count of the course's range in turn over the pool's items, so that a unit's
     * multiple-choice questions vary in their number of correct options.
     *
     * @param item     a persisted item
     * @param settings the course's settings, whose correct-option range applies to multiple-choice items
     * @return the number of correct options
     */
    static int correctOptionCountFor(QuizQuestionPoolItem item, HyperionCourseSettings settings) {
        if (item.getQuestionType() != QuizQuestionGenerationType.MULTIPLE_CHOICE) {
            return 1;
        }
        int range = settings.multipleChoiceMaxCorrectOptions() - settings.multipleChoiceMinCorrectOptions() + 1;
        return settings.multipleChoiceMinCorrectOptions() + (int) (item.getId() % range);
    }

    /**
     * Returns the failure of an item for which the model wrote no usable question, naming the defect.
     *
     * @param defect why the item's question was discarded
     * @return {@code NO_VALID_QUESTION:<defect>}
     */
    static String noValidQuestion(HyperionQuizQuestionChecks.Defect defect) {
        return FAILURE_NO_VALID_QUESTION + ":" + defect.name();
    }

    /**
     * Returns the seed of the option order of an item's question: the same item and generation attempt give the same order, and every
     * new attempt gives a new one.
     *
     * @param itemId  the item
     * @param attempt the generation attempt that wrote the question, counted from 1
     * @return the seed
     */
    static long optionOrderSeed(long itemId, int attempt) {
        return 31 * itemId + attempt;
    }

    /**
     * Returns the question with its answer options in random order; every option keeps its text, its correctness and its explanation. Models
     * tend to write the correct options first, so a question is shuffled once after it passes the structural checks, and the filter,
     * reviewers and quizzes see this order.
     *
     * @param question a question that passed the structural checks
     * @param seed     the seed of the order, see {@link #optionOrderSeed(long, int)}
     * @return the question with shuffled options
     */
    static GeneratedQuizQuestionDTO withShuffledOptions(GeneratedQuizQuestionDTO question, long seed) {
        List<GeneratedQuizAnswerOptionDTO> options = new ArrayList<>(question.options());
        Collections.shuffle(options, new SplittableRandom(seed));
        return new GeneratedQuizQuestionDTO(question.type(), question.title(), question.questionText(), List.copyOf(options), question.hint(), question.explanation());
    }

    /**
     * Returns the sentences of the generation prompt about the answer options, each with a leading space: every wrong option stems from a
     * mistake a student who knows the lecture only partly would make, neither the question nor the form of the options gives the answer away,
     * all options are about equally long, so that length hints at the answer in neither direction, and a multiple-choice question must not say
     * how many of its options are correct,
     * which the prompt lists per question. True-false questions, whose options are "True" and "False", get none.
     *
     * @param questionType the question type of the batch
     * @return the sentences
     */
    static String optionInstructions(QuizQuestionGenerationType questionType) {
        return switch (questionType) {
            case SINGLE_CHOICE -> WRONG_OPTION_INSTRUCTIONS + EQUAL_LENGTH_INSTRUCTION;
            case MULTIPLE_CHOICE -> WRONG_OPTION_INSTRUCTIONS + EQUAL_LENGTH_INSTRUCTION + " Never say in a question how many of its options are correct (not \"Which two "
                    + "statements ...\", not \"(2 answers)\", and no singular such as \"Which statement ...\" or \"the single best ...\"): students must judge every option "
                    + "on its own.";
            case TRUE_FALSE -> "";
        };
    }

    /** The number of correct options of every question of the batch, as the prompt states it: one line per question. */
    static String correctOptionCounts(List<QuizQuestionPoolItem> batch, HyperionCourseSettings settings) {
        if (batch.getFirst().getQuestionType() != QuizQuestionGenerationType.MULTIPLE_CHOICE) {
            return "- every question: exactly 1 correct option";
        }
        int optionCount = HyperionQuizQuestionChecks.optionCountFor(QuizQuestionGenerationType.MULTIPLE_CHOICE);
        List<String> lines = new ArrayList<>();
        for (int index = 0; index < batch.size(); index++) {
            int correct = correctOptionCountFor(batch.get(index), settings);
            lines.add("- question " + (index + 1) + ": exactly " + correct + " of its " + optionCount + " options correct, " + (optionCount - correct) + " wrong");
        }
        return String.join("\n", lines);
    }

    /**
     * Saves an item this worker claimed. The version check in the save detects that another node released the claim as stale and took the
     * item over in the meantime; this worker's result is then discarded and the stored row stays as the other node left it.
     *
     * @param item the claimed item with this worker's result
     * @return {@code true} when the item was saved, {@code false} when the claim was lost
     */
    boolean saveIfStillOwned(QuizQuestionPoolItem item) {
        try {
            itemRepository.save(item);
            return true;
        }
        catch (OptimisticLockingFailureException e) {
            log.warn("Quiz question pool item [{}] was taken over by another node while this node worked on it; discarding this node's result", item.getId());
            return false;
        }
    }

    /**
     * Returns a claimed item to the state it was claimed from, without counting an attempt, when the build stops before it works on the item; the
     * version check of the save leaves an item alone that another build took over meanwhile.
     */
    private void giveBack(QuizQuestionPoolItem item, QuizQuestionPoolItemState state) {
        item.setState(state);
        item.setClaimedAt(null);
        item.setUpdatedAt(ZonedDateTime.now());
        saveIfStillOwned(item);
    }

    private void recordGenerationFailure(QuizQuestionPoolItem item, String failure, boolean retryable, Counters counters) {
        item.setGenerationAttempts(item.getGenerationAttempts() + 1);
        recordFailedQuestion(item, failure, retryable, counters);
    }

    /** Removes a question that is generated again from its item, with everything a build or the filter recorded about it. */
    private static void discardQuestion(QuizQuestionPoolItem item) {
        item.setQuestion(null);
        item.setCompetencyIds(Set.of());
        item.setTestedLines(null);
        item.setSectionFirstPage(null);
        item.setSectionLastPage(null);
        item.setDecision(null);
        item.setAccepted(null);
        item.setGeneratorModel(null);
        item.setFilterAttempts(0);
    }

    /** Records that the item's question failed, with the generation attempt that wrote it counted already. */
    private void recordFailedQuestion(QuizQuestionPoolItem item, String failure, boolean retryable, Counters counters) {
        item.setFailure(failure);
        item.setState(retryable && item.getGenerationAttempts() < MAX_ATTEMPTS ? QuizQuestionPoolItemState.PENDING : QuizQuestionPoolItemState.FAILED_GENERATION);
        item.setClaimedAt(null);
        item.setUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()));
        if (saveIfStillOwned(item) && item.getState() == QuizQuestionPoolItemState.FAILED_GENERATION) {
            counters.failed(failure);
        }
    }

    /**
     * Checks a batch of generated items of one lecture unit with one filter call. The call shows the pages the questions are about: for each
     * question the two pages most of its named lines lie on, each with its neighbours, or the pages of its section when it names no line. When
     * the pages of all questions do not fit into the prompt's character budget, the questions whose pages no longer fit go back to wait for the
     * next filter call. An
     * accepted question is stored as it is and a repaired one in its repaired form, once it passes the checks of a generated question; a
     * rejected question, or one whose repair fails those checks, is generated again while its item has generation attempts left. Before the
     * filter call, the questions whose correct option is longer than every wrong option get their wrong options lengthened in one call; the
     * filter then checks the rewritten questions. When the build lost its lease, nothing more is stored and the items keep their claims.
     *
     * @param leaseKept renews the build's lease after every model call and stops further calls once a renewal failed
     */
    private void judge(Course course, @Nullable Long userId, List<QuizQuestionPoolItem> batch, Materials materials, HyperionCourseSettings settings, Counters counters,
            AfterEachCall leaseKept) {
        ItemMaterial material = materials.materialFor(batch.getFirst().getLectureUnitId());
        if (material.stopped()) {
            if (!leaseKept.stopped()) {
                batch.forEach(item -> giveBack(item, QuizQuestionPoolItemState.GENERATED));
            }
            return;
        }
        List<QuizQuestionPoolItem> toCheck = checkable(batch, material, counters);
        if (toCheck.isEmpty()) {
            return;
        }
        boolean slides = material.lines().getFirst().part() == HyperionQuizQuestionPoolMaterial.Part.SLIDES;
        Map<Long, SortedSet<Integer>> pagesOfItem = pagesShown(toCheck, material, settings, counters);
        List<QuizQuestionPoolItem> shownItems = toCheck.stream().filter(item -> pagesOfItem.containsKey(item.getId())).toList();
        SortedSet<Integer> shownPages = new TreeSet<>();
        pagesOfItem.values().forEach(shownPages::addAll);
        List<MaterialLine> shownLines = material.lines().stream().filter(line -> shownPages.contains(line.page())).toList();
        String pagesBlock = HyperionQuizQuestionPoolMaterial.groundingBlock(material.unit(),
                HyperionQuizQuestionPoolMaterial.render(shownLines, materialService.maxMaterialCharacters(), material.notAssessable()));
        List<QuizQuestionPoolItem> toJudge = withoutLengthCues(course, userId, shownItems, pagesBlock, settings, counters, leaseKept);
        if (toJudge.isEmpty() || leaseKept.stopped()) {
            return;
        }
        List<HyperionQuizQuestionFilterService.Candidate> candidates = toJudge.stream()
                .map(item -> new HyperionQuizQuestionFilterService.Candidate(item.getQuestion(), item.getDifficulty(), pagesName(pagesOfItem.get(item.getId()), slides))).toList();
        List<HyperionQuizQuestionFilterService.@Nullable Verdict> verdicts = filterService.judge(course, userId, material.competencyBlock(), pagesBlock, candidates, leaseKept);
        if (leaseKept.stopped()) {
            log.warn("Quiz question pool of course [{}]: the build lost its lease during the filter call for {} questions; their verdicts are discarded", course.getId(),
                    toJudge.size());
            return;
        }
        for (int index = 0; index < toJudge.size(); index++) {
            applyVerdict(toJudge.get(index), verdicts.get(index), settings, counters);
        }
    }

    /**
     * The items of a batch the filter can check: an item whose unit's material cannot be read, or that holds no question, fails without another
     * attempt.
     */
    private List<QuizQuestionPoolItem> checkable(List<QuizQuestionPoolItem> batch, ItemMaterial material, Counters counters) {
        List<QuizQuestionPoolItem> toCheck = new ArrayList<>();
        for (QuizQuestionPoolItem item : batch) {
            if (material.failure() != null) {
                recordFilterFailure(item, material.failure(), counters);
            }
            else if (item.getQuestion() == null) {
                recordFilterFailure(item, FAILURE_NO_VALID_QUESTION, counters);
            }
            else {
                toCheck.add(item);
            }
        }
        return toCheck;
    }

    /**
     * Picks the pages one filter call shows for the items to check, see {@link #judge}: the questions are taken in order as long as their pages fit
     * into the prompt's character budget together with those of the questions before them. A question whose pages with their neighbours do not fit
     * is shown its named pages only. A question that names no line is judged alone on as much of its section as fits; one whose named pages alone
     * do not fit fails, and the others wait for the next filter call.
     *
     * @return the pages shown for each item the call judges, by item id; the items whose pages do not fit have no entry
     */
    private Map<Long, SortedSet<Integer>> pagesShown(List<QuizQuestionPoolItem> toCheck, ItemMaterial material, HyperionCourseSettings settings, Counters counters) {
        QuizQuestionGenerationType questionType = toCheck.getFirst().getQuestionType();
        List<List<MaterialLine>> sections = sectionsOf(material, questionType, settings);
        List<Integer> firstPages = firstPagesOf(sections);
        Map<String, Integer> pageOf = pageOf(material);
        Map<Long, SortedSet<Integer>> pagesOfItem = new HashMap<>();
        SortedSet<Integer> shownPages = new TreeSet<>();
        for (QuizQuestionPoolItem item : toCheck) {
            List<MaterialLine> section = sections.get(sectionOf(item.getTestedLines(), item.getSectionFirstPage(), item.getSectionLastPage(), firstPages, pageOf));
            SortedSet<Integer> pages = contextPages(item.getTestedLines(), pageOf, section);
            SortedSet<Integer> together = new TreeSet<>(shownPages);
            together.addAll(pages);
            if (!fitsTheBudget(material, together)) {
                // the neighbours of the pages a question names are a help, its named pages are required
                pages = citedPages(item.getTestedLines(), pageOf, section);
                together = new TreeSet<>(shownPages);
                together.addAll(pages);
            }
            // a question that names no line, from before questions named them, is judged alone on as much of its section as fits
            if (fitsTheBudget(material, together) || (pagesOfItem.isEmpty() && (item.getTestedLines() == null || item.getTestedLines().isEmpty()))) {
                shownPages.addAll(pages);
                pagesOfItem.put(item.getId(), pages);
            }
            else if (pagesOfItem.isEmpty()) {
                // not even the pages this question names fit into a prompt, so the filter cannot judge it against them
                recordFilterFailure(item, FAILURE_PAGES_TOO_LONG, counters);
            }
            else {
                // The pages of the questions so far and of this one do not fit into one prompt together; this question waits for the next filter
                // call, which shows its pages, so that no question is checked without the material it is about.
                giveBack(item, QuizQuestionPoolItemState.GENERATED);
            }
        }
        return pagesOfItem;
    }

    /** Whether the given pages of a unit's material fit into a prompt's character budget as a whole, see {@link HyperionQuizQuestionPoolMaterial#render}. */
    private boolean fitsTheBudget(ItemMaterial material, SortedSet<Integer> pages) {
        List<MaterialLine> lines = material.lines().stream().filter(line -> pages.contains(line.page())).toList();
        return HyperionQuizQuestionPoolMaterial.render(lines, Integer.MAX_VALUE, material.notAssessable()).length() < materialService.maxMaterialCharacters();
    }

    /**
     * Rewrites, in one call, the questions whose option lengths separate the correct from the wrong options, so that the length of an option
     * no longer gives the answer away in either direction. The options of a rewritten question replace those of the stored one when it is the
     * same question, passes the checks of a generated question, keeps which options are correct and no longer has that cue (see
     * {@link #usableLengthRepair}); otherwise its item is generated again while it has generation attempts left. A call that fails, or whose answer
     * cannot be read, says nothing about the questions: like a filter call that failed, it leaves each item its question for another attempt (see
     * {@link #applyVerdict}).
     *
     * @return the items to judge: those without the length cue and those whose rewritten question replaced the stored one; none when the build lost
     *         its lease during the call, which then stores nothing
     */
    private List<QuizQuestionPoolItem> withoutLengthCues(Course course, @Nullable Long userId, List<QuizQuestionPoolItem> items, String pagesBlock, HyperionCourseSettings settings,
            Counters counters, AfterEachCall leaseKept) {
        List<QuizQuestionPoolItem> cued = items.stream().filter(item -> HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(item.getQuestion())).toList();
        if (cued.isEmpty()) {
            return items;
        }
        List<@Nullable PoolQuestionOutput> rewritten = filterService.repairLength(course, userId, pagesBlock, cued.stream().map(QuizQuestionPoolItem::getQuestion).toList(),
                leaseKept);
        if (leaseKept.stopped()) {
            return List.of();
        }
        if (rewritten == null) {
            cued.forEach(item -> applyVerdict(item, null, settings, counters));
            log.info("Quiz question pool of course [{}]: the length repair call for {} questions failed; they keep their questions for another attempt", course.getId(),
                    cued.size());
            return items.stream().filter(item -> !cued.contains(item)).toList();
        }
        Set<Long> failed = new HashSet<>();
        for (int index = 0; index < cued.size(); index++) {
            QuizQuestionPoolItem item = cued.get(index);
            if (rewritten.get(index) == null) {
                // an answer without this question says nothing about it: as after a failed call, it keeps its question for another attempt
                failed.add(item.getId());
                applyVerdict(item, null, settings, counters);
                continue;
            }
            GeneratedQuizQuestionDTO repaired = usableLengthRepair(item.getQuestion(), rewritten.get(index), settings);
            if (repaired == null) {
                failed.add(item.getId());
                if (item.getGenerationAttempts() < MAX_ATTEMPTS) {
                    // the question is generated again, so the filter attempts of the discarded one do not count against the next
                    discardQuestion(item);
                }
                recordFailedQuestion(item, noValidQuestion(HyperionQuizQuestionChecks.Defect.CONSPICUOUS_LENGTH), true, counters);
            }
            else {
                item.setQuestion(repaired);
                counters.lengthRepaired++;
            }
        }
        log.info("Quiz question pool of course [{}]: evened out the option lengths of {} of {} questions whose option lengths gave the answer away", course.getId(),
                cued.size() - failed.size(), cued.size());
        return items.stream().filter(item -> !failed.contains(item.getId())).toList();
    }

    /**
     * Returns the original question with the rewritten options when the rewrite can replace them: it passes the checks of a generated question,
     * keeps the title and the stem of the original apart from case and whitespace, marks the same options correct in the same order and its
     * option lengths no longer separate the correct from the wrong options. A rewrite of another question, such as another one of the same call,
     * is not used, and the rewrite changes nothing but the options.
     *
     * @param original  the stored question
     * @param rewritten the question as the length repair wrote it, or {@code null}
     * @param settings  the course's settings
     * @return the original question with the rewritten options, or {@code null} when the rewrite cannot be used
     */
    static @Nullable GeneratedQuizQuestionDTO usableLengthRepair(GeneratedQuizQuestionDTO original, @Nullable PoolQuestionOutput rewritten, HyperionCourseSettings settings) {
        if (rewritten == null) {
            return null;
        }
        GeneratedQuizQuestionDTO question = HyperionQuizQuestionPoolQuestionMapper
                .mapRepair(rewritten, original.type(), settings.multipleChoiceMinCorrectOptions(), settings.multipleChoiceMaxCorrectOptions()).question();
        if (question == null || HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(question)
                || !HyperionQuizQuestionChecks.normalise(question.title()).equals(HyperionQuizQuestionChecks.normalise(original.title()))
                || !HyperionQuizQuestionChecks.normalise(question.questionText()).equals(HyperionQuizQuestionChecks.normalise(original.questionText()))) {
            return null;
        }
        List<Boolean> keyed = original.options().stream().map(GeneratedQuizAnswerOptionDTO::correct).toList();
        if (!question.options().stream().map(GeneratedQuizAnswerOptionDTO::correct).toList().equals(keyed)) {
            return null;
        }
        return new GeneratedQuizQuestionDTO(original.type(), original.title(), original.questionText(), question.options(), original.hint(), original.explanation());
    }

    /** Records that an item cannot be checked at all; it fails without another attempt. */
    private void recordFilterFailure(QuizQuestionPoolItem item, String failure, Counters counters) {
        item.setFilterAttempts(item.getFilterAttempts() + 1);
        item.setFailure(failure);
        item.setState(QuizQuestionPoolItemState.FAILED_FILTER);
        item.setClaimedAt(null);
        item.setUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()));
        if (saveIfStillOwned(item)) {
            counters.failed(failure);
        }
    }

    /** Applies the filter's verdict, or its absence, to one item and saves it. */
    private void applyVerdict(QuizQuestionPoolItem item, HyperionQuizQuestionFilterService.@Nullable Verdict verdict, HyperionCourseSettings settings, Counters counters) {
        int attempts = item.getFilterAttempts() + 1;
        item.setFilterAttempts(attempts);
        boolean repaired = false;
        if (verdict == null) {
            item.setFailure(FAILURE_FILTER_UNUSABLE);
            item.setState(attempts < MAX_ATTEMPTS ? QuizQuestionPoolItemState.GENERATED : QuizQuestionPoolItemState.FAILED_FILTER);
        }
        else {
            repaired = applyDecision(item, verdict, settings);
        }
        item.setClaimedAt(null);
        item.setUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()));
        if (saveIfStillOwned(item)) {
            countVerdict(item, repaired, counters);
        }
    }

    /**
     * Applies a verdict of the filter to an item: an accepted question, or a repaired one in its repaired form, is filtered; a rejected one, or one
     * whose repair cannot be taken, is generated again while its item has generation attempts left, see {@link #applyVerdict}.
     *
     * @return whether the item now holds the filter's repaired question
     */
    private boolean applyDecision(QuizQuestionPoolItem item, HyperionQuizQuestionFilterService.Verdict verdict, HyperionCourseSettings settings) {
        QuizQuestionFilterDecisionDTO decision = verdict.decision();
        boolean repaired = false;
        if (verdict.outcome() == HyperionQuizQuestionFilterService.Outcome.REPAIR) {
            MappedQuestion repair = HyperionQuizQuestionPoolQuestionMapper.mapRepair(verdict.repaired(), item.getQuestionType(), settings.multipleChoiceMinCorrectOptions(),
                    settings.multipleChoiceMaxCorrectOptions());
            if (repair.question() != null && HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(repair.question())) {
                // the length cue is evened out before the filter call; a repair that brings it back is not taken
                decision = verdict.rejectedRepair("The repaired question gives the answer away by the lengths of its options.");
            }
            else if (repair.question() != null) {
                item.setQuestion(withShuffledOptions(repair.question(), repairOrderSeed(item.getId(), item.getGenerationAttempts())));
                repaired = true;
            }
            else {
                decision = verdict.rejectedRepair("The repaired question was discarded: " + repair.defect() + ".");
            }
        }
        if (!decision.accepted() && item.getGenerationAttempts() < MAX_ATTEMPTS) {
            log.debug("Quiz question pool item [{}]: the filter rejected generation attempt {}, generating another question", item.getId(), item.getGenerationAttempts());
            discardQuestion(item);
            item.setFailure(null);
            item.setState(QuizQuestionPoolItemState.PENDING);
        }
        else {
            item.setDecision(decision);
            item.setAccepted(decision.accepted());
            item.setJudgeModel(filterService.getJudgeModel().isEmpty() ? null : filterService.getJudgeModel());
            item.setFailure(null);
            item.setState(QuizQuestionPoolItemState.FILTERED);
        }
        return repaired;
    }

    /** Counts the verdict that a saved item received, by the state the verdict left it in. */
    private static void countVerdict(QuizQuestionPoolItem item, boolean repaired, Counters counters) {
        if (item.getState() == QuizQuestionPoolItemState.FILTERED) {
            counters.judged++;
            if (Boolean.TRUE.equals(item.getAccepted())) {
                counters.accepted++;
                if (repaired) {
                    counters.repaired++;
                }
            }
            else {
                counters.rejected++;
            }
        }
        else if (item.getState() == QuizQuestionPoolItemState.FAILED_FILTER) {
            counters.failed(item.getFailure());
        }
        else if (item.getState() == QuizQuestionPoolItemState.PENDING) {
            counters.regenerated++;
        }
    }

    /**
     * Returns the pages (or paragraphs) a question is about: the pages its named lines lie on, each with its neighbours that the material has;
     * without named lines on the material's pages, the pages of its section.
     *
     * @param testedLines the IDs of the lines the question names, or {@code null}
     * @param pageOf      the page of every line of the material, by line ID
     * @param section     the lines of the section the question counts for, see {@link #sectionOf}
     * @return the pages in order
     */
    static SortedSet<Integer> contextPages(@Nullable List<String> testedLines, Map<String, Integer> pageOf, List<MaterialLine> section) {
        SortedSet<Integer> cited = citedPages(testedLines, pageOf, section);
        if (testedLines == null || testedLines.stream().noneMatch(pageOf::containsKey)) {
            return cited;
        }
        Set<Integer> existing = new HashSet<>(pageOf.values());
        SortedSet<Integer> pages = new TreeSet<>();
        cited.forEach(page -> List.of(page - 1, page, page + 1).stream().filter(existing::contains).forEach(pages::add));
        return pages;
    }

    /** The pages a question is about without their neighbours, see {@link #contextPages}: the material the filter must see to judge it. */
    static SortedSet<Integer> citedPages(@Nullable List<String> testedLines, Map<String, Integer> pageOf, List<MaterialLine> section) {
        SortedSet<Integer> pages = new TreeSet<>();
        if (testedLines != null) {
            testedLines.stream().map(pageOf::get).filter(Objects::nonNull).forEach(pages::add);
        }
        if (pages.isEmpty()) {
            section.forEach(line -> pages.add(line.page()));
        }
        return pages;
    }

    /**
     * Names pages as the filter prompt refers to them, joining consecutive pages, such as {@code pages 3 to 5 and 12 to 14} or {@code paragraph 2}.
     *
     * @param pages  the pages, not empty
     * @param slides whether the pages are slides rather than paragraphs of a text
     * @return the name
     */
    static String pagesName(SortedSet<Integer> pages, boolean slides) {
        List<String> runs = new ArrayList<>();
        Integer start = null;
        Integer previous = null;
        for (int page : pages) {
            if (start != null && page != previous + 1) {
                runs.add(pageRunName(start, previous));
                start = null;
            }
            if (start == null) {
                start = page;
            }
            previous = page;
        }
        runs.add(pageRunName(start, previous));
        return pagesNoun(pages.size() > 1, slides) + String.join(" and ", runs);
    }

    /** Names a run of consecutive pages, such as {@code 3 to 5}, or a single page. */
    private static String pageRunName(int start, int end) {
        return start == end ? String.valueOf(start) : start + " to " + end;
    }

    /** The word {@link #pagesName} puts before the pages, followed by a space. */
    private static String pagesNoun(boolean several, boolean slides) {
        if (slides) {
            return several ? "pages " : "page ";
        }
        return several ? "paragraphs " : "paragraph ";
    }

    /**
     * Returns the seed of the option order of a repaired question, another order than the one the question was generated with, so that the
     * repair's own order of its options, which may put a re-keyed option first, does not reach students.
     *
     * @param itemId  the item
     * @param attempt the generation attempt the repaired question replaces
     * @return the seed
     */
    static long repairOrderSeed(long itemId, int attempt) {
        return -optionOrderSeed(itemId, attempt);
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
