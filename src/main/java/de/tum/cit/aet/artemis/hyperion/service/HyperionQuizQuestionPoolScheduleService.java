package de.tum.cit.aet.artemis.hyperion.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_SCHEDULING;

import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettingsEntity;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolBuildTrigger;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLastCompletedBuildDTO;
import de.tum.cit.aet.artemis.hyperion.repository.HyperionCourseSettingsRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolBuildRepository;

/**
 * Builds the quiz question pools of the courses that enabled overnight generation on the schedule configured under
 * {@code artemis.hyperion.quiz-pool.schedule-cron}. The run executes on the pool's build executor and lasts at most
 * {@code artemis.hyperion.quiz-pool.schedule-window-hours}: after that it starts no further course, and the running builds stop
 * after their current unit of work and leave their remaining items to the next run.
 * <p>
 * The run builds {@code schedule-lanes} courses at the same time, in turns: a course's turn ends once it has generated
 * {@code schedule-questions-per-turn} questions and the filter has checked them, and a course with questions left then goes to the back of
 * the queue. So every course gets
 * questions early in the night, and a large course cannot hold up the others. When the generator stops answering, for example while the
 * model server restarts, every lane pauses for {@code schedule-generator-pause} and the course is tried again later, at most
 * {@link #MAX_UNAVAILABLE_TURNS} times in a row. Courses start in the order of their last completed build,
 * oldest first and never-completed first, so a course the window cut off comes early in the next run. Courses whose end date has passed
 * are skipped, and so is a course whose build lease another build holds. While the run lasts, the order of the courses waiting for a turn
 * is published under {@link #OVERNIGHT_QUEUE}, so that the pool page on every node can tell how many courses are ahead of a course.
 * <p>
 * A run is not lost when the node is down at the start of the window, for example while it restarts: every
 * {@value #CATCH_UP_INTERVAL_MINUTES} minutes, and a minute after the node started, the node starts the run of the window it is in when it
 * has not started that run yet. Such a run ends where the window ends.
 */
@Service
@Lazy(false)
@Profile(PROFILE_SCHEDULING)
@Conditional(HyperionEnabled.class)
public class HyperionQuizQuestionPoolScheduleService {

    private static final Logger log = LoggerFactory.getLogger(HyperionQuizQuestionPoolScheduleService.class);

    /** The most courses the overnight run builds at the same time. */
    public static final int MAX_LANES = 8;

    /** How many turns in a row of one course may find the generator not answering before the run gives the course up for the night. */
    static final int MAX_UNAVAILABLE_TURNS = 6;

    /** How often, in minutes, the node checks whether the run of the window it is in has started. */
    static final long CATCH_UP_INTERVAL_MINUTES = 15;

    /** When the overnight run starts, as a cron expression in the server's time zone. */
    static final String SCHEDULE_CRON = "${artemis.hyperion.quiz-pool.schedule-cron:0 0 22 * * *}";

    /**
     * The expiring distributed map that holds, under {@link #OVERNIGHT_QUEUE_KEY}, the courses waiting for a turn in the running overnight run,
     * next first. The entry is absent while no run lasts.
     */
    public static final String OVERNIGHT_QUEUE = "hyperion-quiz-pool-overnight-queue";

    /** The key of the queue in {@link #OVERNIGHT_QUEUE}. */
    public static final String OVERNIGHT_QUEUE_KEY = "queue";

    private final HyperionCourseSettingsRepository settingsRepository;

    private final CourseRepository courseRepository;

    private final QuizQuestionPoolBuildRepository buildRepository;

    private final HyperionQuizQuestionPoolBuildService buildService;

    private final HyperionQuizQuestionPoolModelService modelService;

    private final FeatureToggleService featureToggleService;

    private final TaskExecutor executor;

    private final Duration window;

    private final int lanes;

    private final int questionsPerTurn;

    private final Duration generatorPause;

    private final DistributedMap<String, List<Long>> overnightQueue;

    /** The configured start of the overnight run, or {@code null} when the schedule is disabled. */
    private final @Nullable CronExpression schedule;

    /** The start of the window whose run this node started last, or {@code null} before its first run. */
    private final AtomicReference<ZonedDateTime> lastRunWindow = new AtomicReference<>();

    /** The runs this node started that are still going on. */
    private final AtomicInteger activeRuns = new AtomicInteger();

    public HyperionQuizQuestionPoolScheduleService(HyperionCourseSettingsRepository settingsRepository, CourseRepository courseRepository,
            QuizQuestionPoolBuildRepository buildRepository, HyperionQuizQuestionPoolBuildService buildService, HyperionQuizQuestionPoolModelService modelService,
            FeatureToggleService featureToggleService, @Qualifier("hyperionQuizQuestionPoolTaskExecutor") TaskExecutor executor, DistributedDataProvider distributedDataProvider,
            @Value(SCHEDULE_CRON) String scheduleCron, @Value("${artemis.hyperion.quiz-pool.schedule-window-hours:7}") int windowHours,
            @Value("${artemis.hyperion.quiz-pool.schedule-lanes:2}") int lanes, @Value("${artemis.hyperion.quiz-pool.schedule-questions-per-turn:12}") int questionsPerTurn,
            @Value("${artemis.hyperion.quiz-pool.schedule-generator-pause:PT5M}") Duration generatorPause) {
        if (windowHours < 1 || windowHours > 23) {
            throw new IllegalArgumentException("artemis.hyperion.quiz-pool.schedule-window-hours must be between 1 and 23, got " + windowHours);
        }
        if (lanes < 1 || lanes > MAX_LANES) {
            throw new IllegalArgumentException("artemis.hyperion.quiz-pool.schedule-lanes must be between 1 and " + MAX_LANES + ", got " + lanes);
        }
        if (questionsPerTurn < 1) {
            throw new IllegalArgumentException("artemis.hyperion.quiz-pool.schedule-questions-per-turn must be at least 1, got " + questionsPerTurn);
        }
        this.settingsRepository = settingsRepository;
        this.courseRepository = courseRepository;
        this.buildRepository = buildRepository;
        this.buildService = buildService;
        this.modelService = modelService;
        this.featureToggleService = featureToggleService;
        this.executor = executor;
        this.window = Duration.ofHours(windowHours);
        this.lanes = lanes;
        this.questionsPerTurn = questionsPerTurn;
        this.generatorPause = generatorPause;
        // A run lasts the window and the current unit of work of its lanes; the entry expires after that should a node stop during a run.
        this.overnightQueue = distributedDataProvider.getExpiringMap(OVERNIGHT_QUEUE, window.plusHours(1));
        this.schedule = Scheduled.CRON_DISABLED.equals(scheduleCron) ? null : CronExpression.parse(scheduleCron);
    }

    /**
     * Starts the overnight run on the pool's build executor and returns at once. Runs on the scheduling node at the configured time.
     */
    @Scheduled(cron = SCHEDULE_CRON)
    public void startScheduledBuilds() {
        startScheduledBuilds(ZonedDateTime.now(ZoneId.systemDefault()));
    }

    /**
     * Starts the run of the window that begins at {@code now}, unless this node already started it.
     *
     * @param now the time the schedule fired
     * @return whether the run was handed to the pool's build executor
     */
    boolean startScheduledBuilds(ZonedDateTime now) {
        return startRun(currentWindowStart(now).orElse(now), now);
    }

    /**
     * Starts the run of the window the node is in when the node has not started it, for example because it was down when the window began.
     * Runs on the scheduling node every {@value #CATCH_UP_INTERVAL_MINUTES} minutes, the first time a minute after the node started.
     */
    @Scheduled(initialDelay = 1, fixedDelay = CATCH_UP_INTERVAL_MINUTES, timeUnit = TimeUnit.MINUTES)
    public void startMissedRun() {
        startMissedRun(ZonedDateTime.now(ZoneId.systemDefault()));
    }

    /**
     * Starts the run of the window that contains {@code now} when no run of this node is going on and this node has not started the run of
     * that window. The run ends where the window ends.
     *
     * @param now the current time
     * @return whether a run was handed to the pool's build executor
     */
    boolean startMissedRun(ZonedDateTime now) {
        if (activeRuns.get() > 0) {
            return false;
        }
        Optional<ZonedDateTime> windowStart = currentWindowStart(now);
        if (windowStart.isEmpty() || isSameStart(windowStart.get(), lastRunWindow.get())) {
            return false;
        }
        log.info("Scheduled quiz question pool build: the run of the window that began at {} has not started on this node, starting it now", windowStart.get());
        return startRun(windowStart.get(), now);
    }

    /**
     * The start of the window that contains {@code time}: the latest start of the schedule at or before {@code time} that lies less than the
     * window before it.
     *
     * @param time the time to look at
     * @return the start of the window, or empty when {@code time} lies in no window or the schedule is disabled
     */
    Optional<ZonedDateTime> currentWindowStart(ZonedDateTime time) {
        if (schedule == null) {
            return Optional.empty();
        }
        ZonedDateTime start = null;
        ZonedDateTime next = schedule.next(time.minus(window));
        while (next != null && !next.isAfter(time)) {
            start = next;
            next = schedule.next(next);
        }
        return Optional.ofNullable(start);
    }

    /**
     * Hands the run of the window that begins at {@code windowStart} to the pool's build executor, unless this node already started it. The
     * run ends where the window ends. When the executor takes no further task, the window counts as not started, so the next check tries
     * again.
     */
    private boolean startRun(ZonedDateTime windowStart, ZonedDateTime now) {
        ZonedDateTime previous = lastRunWindow.getAndSet(windowStart);
        if (isSameStart(windowStart, previous)) {
            log.info("Scheduled quiz question pool build: the run of the window that began at {} has already started", windowStart);
            return false;
        }
        ZonedDateTime deadline = windowStart.plus(window);
        activeRuns.incrementAndGet();
        try {
            executor.execute(() -> {
                try {
                    buildEnabledPools(now, deadline);
                }
                finally {
                    activeRuns.decrementAndGet();
                }
            });
            return true;
        }
        catch (TaskRejectedException e) {
            activeRuns.decrementAndGet();
            lastRunWindow.compareAndSet(windowStart, previous);
            log.error("Scheduled quiz question pool build could not be started: the pool executor is full; the next check tries again", e);
            return false;
        }
    }

    private static boolean isSameStart(ZonedDateTime start, @Nullable ZonedDateTime other) {
        return other != null && other.isEqual(start);
    }

    /**
     * Builds the pool of every course that enabled overnight generation and has not ended at {@code now}, in turns and on up to
     * {@code schedule-lanes} lanes at the same time, until every pool is complete or {@code deadline} has passed. The calling thread runs the
     * first lane and returns once every lane has ended.
     *
     * @param now      the time that decides whether a course has ended
     * @param deadline the time after which no further turn is started and the running builds stop after their current unit of work
     * @return the number of courses that had at least one turn
     */
    int buildEnabledPools(ZonedDateTime now, ZonedDateTime deadline) {
        if (!featureToggleService.isFeatureEnabled(Feature.SmartQuizzes)) {
            return 0;
        }
        if (!modelService.isConfigured()) {
            log.warn("Scheduled quiz question pool build skipped: no model is configured for the pool");
            return 0;
        }
        Deque<Long> queue = new ConcurrentLinkedDeque<>(coursesInBuildOrder());
        log.info("Scheduled quiz question pool build: {} courses enabled, {} lanes, {} questions per turn, window ends at {}", queue.size(), lanes, questionsPerTurn, deadline);
        Run run = new Run(queue, now, deadline);
        publishQueue(run);
        List<CompletableFuture<Void>> otherLanes = new ArrayList<>();
        try {
            // counted before the first lane starts: a started lane takes a course from the queue, which would otherwise keep the next lane from starting
            int lanesToStart = Math.min(lanes, queue.size());
            for (int lane = 2; lane <= lanesToStart; lane++) {
                try {
                    otherLanes.add(CompletableFuture.runAsync(() -> runLane(run), executor));
                }
                catch (TaskRejectedException _) {
                    log.warn("Scheduled quiz question pool build runs on {} lanes: the pool executor took no further lane", lane - 1);
                    break;
                }
            }
            runLane(run);
        }
        finally {
            // every lane ends before the order is withdrawn, also when a lane failed, so that no lane publishes it again afterwards
            awaitLanes(otherLanes);
            withdrawQueue();
        }
        log.info("Scheduled quiz question pool build finished: {} courses built", run.built.size());
        return run.built.size();
    }

    /** Waits until every given lane has ended; a lane that failed is logged and does not keep the others from being waited for. */
    private static void awaitLanes(List<CompletableFuture<Void>> lanes) {
        for (CompletableFuture<Void> lane : lanes) {
            try {
                lane.join();
            }
            catch (CompletionException | CancellationException e) {
                log.error("Scheduled quiz question pool build: a lane failed", e);
            }
        }
    }

    /**
     * Publishes the courses waiting in the run, next first. A lane publishes after it takes a course from the queue or puts one back; copying
     * and storing under the queue's lock keeps a lane from overwriting a newer order with an older one. The order only informs the pool page,
     * so a failure to store it is logged and the run goes on.
     */
    private void publishQueue(Run run) {
        try {
            synchronized (run.queue()) {
                overnightQueue.put(OVERNIGHT_QUEUE_KEY, new ArrayList<>(run.queue()));
            }
        }
        catch (RuntimeException e) {
            log.warn("Scheduled quiz question pool build: the order of the waiting courses could not be published", e);
        }
    }

    /** Removes the published order once every lane has ended, so that no course shows as waiting for a run that is over. */
    private void withdrawQueue() {
        try {
            overnightQueue.remove(OVERNIGHT_QUEUE_KEY);
        }
        catch (RuntimeException e) {
            log.warn("Scheduled quiz question pool build: the order of the waiting courses could not be removed; it expires on its own", e);
        }
    }

    /**
     * The state the lanes of one overnight run share.
     *
     * @param queue            the courses waiting for a turn
     * @param now              the time that decides whether a course has ended
     * @param deadline         the end of the window
     * @param built            the courses that had at least one turn
     * @param unavailableTurns per course, the turns in a row that found the generator not answering
     * @param pausedUntil      until when every lane waits before its next turn, after a turn found the generator not answering
     * @param windowEnded      whether a lane already logged the end of the window
     */
    private record Run(Deque<Long> queue, ZonedDateTime now, ZonedDateTime deadline, Set<Long> built, Map<Long, Integer> unavailableTurns,
            AtomicReference<ZonedDateTime> pausedUntil, AtomicBoolean windowEnded) {

        Run(Deque<Long> queue, ZonedDateTime now, ZonedDateTime deadline) {
            this(queue, now, deadline, ConcurrentHashMap.newKeySet(), new ConcurrentHashMap<>(), new AtomicReference<>(now), new AtomicBoolean());
        }
    }

    /**
     * Gives the courses in the queue their turns until the queue is empty, the window has ended or Smart Quizzes were turned off. A course
     * whose turn ended with questions left goes to the back of the queue, and so does a course whose turn found the generator not answering,
     * after which every lane pauses. A lane waits out a pause before it takes the next course, so the courses stay in the published queue while
     * they wait, and checks after the pause whether Smart Quizzes are still on. Lanes share the queue, so a course is built by one lane at a time.
     * A course that was skipped, for example because its instructors turned overnight generation off during the run, leaves the queue.
     */
    private void runLane(Run run) {
        while (!run.queue().isEmpty() && featureToggleService.isFeatureEnabled(Feature.SmartQuizzes)) {
            if (windowEndedFor(run) || !featureToggleService.isFeatureEnabled(Feature.SmartQuizzes)) {
                return;
            }
            Long courseId = run.queue().pollFirst();
            if (courseId == null) {
                return;
            }
            publishQueue(run);
            Optional<HyperionQuizQuestionPoolBuildService.StopReason> stopReason = buildTurn(courseId, run.now(), run.deadline());
            if (stopReason.isPresent()) {
                run.built().add(courseId);
                afterTurn(run, courseId, stopReason.get());
            }
        }
    }

    /**
     * Waits out a pause of the run, see {@link #waitForPause}, and tells whether the lane stops because the window ended; the first lane to find
     * that logs it.
     *
     * @return whether the window ended, or the thread was interrupted while waiting
     */
    private boolean windowEndedFor(Run run) {
        if (waitForPause(run) && ZonedDateTime.now(ZoneId.systemDefault()).isBefore(run.deadline())) {
            return false;
        }
        if (run.windowEnded().compareAndSet(false, true)) {
            log.info("Scheduled quiz question pool build: the window ended, {} courses wait for the next run", run.queue().size());
        }
        return true;
    }

    /**
     * Puts a course back to the end of the queue after its turn when the turn ended with questions left, or found the generator not answering
     * fewer than {@link #MAX_UNAVAILABLE_TURNS} times in a row; then every lane pauses, see {@link #runLane}.
     *
     * @param stopReason why the course's turn ended
     */
    private void afterTurn(Run run, long courseId, HyperionQuizQuestionPoolBuildService.StopReason stopReason) {
        switch (stopReason) {
            case TURN_ENDED -> {
                run.unavailableTurns().remove(courseId);
                run.queue().addLast(courseId);
                publishQueue(run);
            }
            case GENERATION_UNAVAILABLE -> {
                int turns = run.unavailableTurns().merge(courseId, 1, Integer::sum);
                if (turns < MAX_UNAVAILABLE_TURNS) {
                    run.pausedUntil().accumulateAndGet(ZonedDateTime.now(ZoneId.systemDefault()).plus(generatorPause), (current, next) -> next.isAfter(current) ? next : current);
                    log.warn("Scheduled quiz question pool build: the generator did not answer for course [{}]; the lanes pause for {} s and try the course again ({} of {})",
                            courseId, generatorPause.toSeconds(), turns, MAX_UNAVAILABLE_TURNS - 1);
                    run.queue().addLast(courseId);
                    publishQueue(run);
                }
                else {
                    log.warn("Scheduled quiz question pool build: the generator did not answer for course [{}] in {} turns in a row; the course waits for the next run", courseId,
                            turns);
                }
            }
            default -> run.unavailableTurns().remove(courseId);
        }
    }

    /**
     * Waits until the pause after a turn that found the generator not answering is over, or the window ends.
     *
     * @return whether the lane may go on; false when the window ended or the thread was interrupted while waiting
     */
    private boolean waitForPause(Run run) {
        while (true) {
            ZonedDateTime now = ZonedDateTime.now();
            // read once: another lane can extend the pause in the meantime, which the next round of the loop waits for
            ZonedDateTime paused = run.pausedUntil().get();
            ZonedDateTime until = paused.isBefore(run.deadline()) ? paused : run.deadline();
            if (!now.isBefore(until)) {
                return now.isBefore(run.deadline());
            }
            try {
                Thread.sleep(Duration.between(now, until));
            }
            catch (InterruptedException _) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    /**
     * Builds one turn of a course: plans its missing questions and generates at most {@code schedule-questions-per-turn} of them. The course's
     * settings are read again before every turn, so a course whose instructors turned overnight generation off since the run started is skipped.
     *
     * @return why the turn ended, or empty when the course was skipped or its build failed
     */
    private Optional<HyperionQuizQuestionPoolBuildService.StopReason> buildTurn(long courseId, ZonedDateTime now, ZonedDateTime deadline) {
        if (!settingsRepository.findByCourseId(courseId).map(entity -> entity.getSettings().poolGenerationEnabled()).orElse(false)) {
            log.info("Scheduled quiz question pool build of course [{}] skipped: overnight generation was turned off", courseId);
            return Optional.empty();
        }
        Optional<Course> course = courseRepository.findById(courseId);
        if (course.isEmpty() || (course.get().getEndDate() != null && course.get().getEndDate().isBefore(now))) {
            return Optional.empty();
        }
        String leaseToken = buildService.tryStart(courseId);
        if (leaseToken == null) {
            log.info("Scheduled quiz question pool build of course [{}] skipped: a build is already running", courseId);
            return Optional.empty();
        }
        long buildId;
        try {
            int enqueued = buildService.enqueue(course.get(), leaseToken);
            buildId = buildService.recordStart(course.get(), QuizQuestionPoolBuildTrigger.SCHEDULED, enqueued).getId();
        }
        catch (RuntimeException e) {
            log.error("Scheduled quiz question pool build of course [{}] could not be enqueued", courseId, e);
            buildService.release(courseId, leaseToken);
            return Optional.empty();
        }
        try {
            return Optional.of(buildService.buildAndRelease(courseId, null, buildId, leaseToken, deadline, questionsPerTurn).stopReason());
        }
        catch (RuntimeException e) {
            log.error("Scheduled quiz question pool build of course [{}] failed; the run continues with the next course", courseId, e);
            return Optional.empty();
        }
    }

    /**
     * Returns the courses that enabled overnight generation, those without a completed build first, then by the time their last
     * completed build finished, oldest first; ties by course id.
     */
    private List<Long> coursesInBuildOrder() {
        Map<Long, ZonedDateTime> lastCompleted = buildRepository.findLastCompletedBuildPerCourse().stream()
                .collect(Collectors.toMap(QuizQuestionPoolLastCompletedBuildDTO::courseId, QuizQuestionPoolLastCompletedBuildDTO::finishedAt));
        Comparator<Long> byLastCompleted = Comparator.comparing(lastCompleted::get, Comparator.nullsFirst(Comparator.naturalOrder()));
        return settingsRepository.findAll().stream().filter(entity -> entity.getSettings().poolGenerationEnabled()).map(HyperionCourseSettingsEntity::getCourseId)
                .sorted(byLastCompleted.thenComparing(Comparator.naturalOrder())).toList();
    }
}
