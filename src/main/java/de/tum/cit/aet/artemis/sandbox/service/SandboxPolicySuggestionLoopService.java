package de.tum.cit.aet.artemis.sandbox.service;

import static de.tum.cit.aet.artemis.sandbox.service.SandboxConfigurationService.ENTITY_NAME;

import java.time.Clock;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.HttpStatusException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.lock.DistributedLock;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService;
import de.tum.cit.aet.artemis.sandbox.config.SandboxEnabled;
import de.tum.cit.aet.artemis.sandbox.config.SandboxPolicySuggestionConfiguration;
import de.tum.cit.aet.artemis.sandbox.config.SandboxPolicySuggestionEnabled;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionBuild;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionFailure;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopState;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopStep;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionState;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionLoopDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionLoopDTO.RoundDTO;

/**
 * Applies policy suggestions automatically (Objective 3): it suggests the security policies of a programming exercise, saves the change in one commit of the
 * tests repository without a review, waits for the template and solution builds that the commit starts and repeats that, so that the next suggestion reads
 * what Ares blocked with the saved policies. It ends once the builds show no blocked access, once a suggestion changes nothing, or after the number of saved
 * changes the instructor allowed.
 * <p>
 * Every round runs the same suggestion and the same save as an instructor would, with all their checks: the suggestion checks the answer of the model as
 * untrusted input and builds the change itself, and the save refuses a change once the tests repository has another head commit. Only the review of the
 * change is left out, which the instructor agrees to when starting; each saved change is one commit that names the round, so it can be reverted.
 * <p>
 * Like a suggestion, an application runs in the background, its state is kept in the distributed data of the cluster, and each exercise has at most one.
 */
@Conditional({ SandboxEnabled.class, SandboxPolicySuggestionEnabled.class })
@Lazy
@Service
public class SandboxPolicySuggestionLoopService {

    private static final Logger log = LoggerFactory.getLogger(SandboxPolicySuggestionLoopService.class);

    /** The applications by exercise id, as JSON, like the suggestions. */
    private static final String LOOPS_MAP = "sandboxPolicySuggestionLoops";

    /** The prefix of the lock under which the slot of an exercise is taken and given back, followed by the id of the exercise. */
    private static final String SLOT_LOCK = "sandboxPolicySuggestionLoopSlot-";

    /** The number of changes an application saves at most, unless the instructor chooses another one. */
    public static final int DEFAULT_ROUNDS = 3;

    /** The highest number of changes an application may save. Each round sends the exercise, including the solution, to the language model again. */
    public static final int MAX_ROUNDS = 5;

    /** How often a waiting application looks whether its suggestion or its builds are done. */
    static final Duration POLL_INTERVAL = Duration.ofSeconds(5);

    /** How long an application waits for the builds that a saved change started. */
    static final Duration BUILDS_TIMEOUT = Duration.ofMinutes(30);

    /** A suggestion counts as interrupted after {@link SandboxPolicySuggestionService#RUNNING_TIMEOUT}; the application waits a little longer for that. */
    static final Duration SUGGESTION_TIMEOUT = SandboxPolicySuggestionService.RUNNING_TIMEOUT.plusMinutes(5);

    /** A waiting application stores its state at least this often, so that one that stopped reporting can be told apart from one that waits. */
    static final Duration HEARTBEAT = Duration.ofMinutes(1);

    /** An application that has not stored its state for this long counts as interrupted, e.g. because its node was restarted. */
    static final Duration INTERRUPTED_AFTER = Duration.ofMinutes(10);

    /** How often a round asks the language model at most, as long as it does not answer, e.g. because its provider limits the requests per minute. */
    static final int MODEL_ATTEMPTS = 3;

    /** How long a round waits before it asks the language model again after it did not answer. */
    static final Duration MODEL_RETRY_DELAY = Duration.ofMinutes(2);

    /** How often a save is tried again while another save or a repository copy of the exercise runs. */
    static final int SAVE_ATTEMPTS = 12;

    private static final String EXERCISE_SAVE_RUNNING = "exerciseSaveRunning";

    /**
     * The longest a round may take within the limits above: each attempt at its suggestion, after waiting for one that ran already, with the wait before the
     * next one, the attempts at its save, each of which waits {@link #POLL_INTERVAL}, and the wait for its builds, with a minute for each save itself.
     */
    static final Duration LONGEST_ROUND = SUGGESTION_TIMEOUT.multipliedBy(2L * MODEL_ATTEMPTS).plus(MODEL_RETRY_DELAY.multipliedBy(MODEL_ATTEMPTS - 1L))
            .plus(POLL_INTERVAL.plusMinutes(1).multipliedBy(SAVE_ATTEMPTS)).plus(BUILDS_TIMEOUT);

    /**
     * How long an application can be read after it last reported: each report renews it, and it covers even the longest run within the limits, which allow
     * {@link #MAX_ROUNDS} rounds and one more suggestion after the last save, so a running one never expires; an ended one is still shown for a while.
     */
    public static final Duration TIME_TO_LIVE = LONGEST_ROUND.multipliedBy(MAX_ROUNDS + 1L).plusHours(1);

    /** The suggestion service refuses a start while a suggestion of the exercise runs. */
    private static final String SUGGESTION_RUNNING = "sandboxSuggestionRunning";

    /** The errors of a save whose change is pushed, but whose builds did not start or whose commit could not be read; sending it again completes it. */
    private static final Set<String> SAVED_BUT_UNCONFIRMED = Set.of("sandboxProcessingFailed", "sandboxPolicySavedButNotRead");

    /** The error of a save whose push failed, which may still have pushed the change, see {@link #saveAttempts}. */
    private static final String PUSH_FAILED = "sandboxPushFailed";

    private final SandboxPolicySuggestionService suggestionService;

    private final SandboxPolicyService policyService;

    private final SandboxPolicySuggestionInputService inputService;

    private final ProgrammingExerciseMutationGuardService mutationGuard;

    private final DistributedDataProvider distributedDataProvider;

    private final JsonMapper jsonMapper;

    private final Executor executor;

    private Clock clock = Clock.systemDefaultZone();

    private Pause pause = duration -> Thread.sleep(duration);

    /** How often a report during a save looks whether the next {@link #HEARTBEAT} is due. */
    private Duration reportCheckInterval = POLL_INTERVAL;

    public SandboxPolicySuggestionLoopService(SandboxPolicySuggestionService suggestionService, SandboxPolicyService policyService,
            SandboxPolicySuggestionInputService inputService, ProgrammingExerciseMutationGuardService mutationGuard, DistributedDataProvider distributedDataProvider,
            JsonMapper jsonMapper, @Qualifier(SandboxPolicySuggestionConfiguration.LOOP_EXECUTOR) Executor executor) {
        this.suggestionService = suggestionService;
        this.policyService = policyService;
        this.inputService = inputService;
        this.mutationGuard = mutationGuard;
        this.distributedDataProvider = distributedDataProvider;
        this.jsonMapper = jsonMapper;
        this.executor = executor;
    }

    /** Waits between two looks at a suggestion or at the builds. */
    @FunctionalInterface
    interface Pause {

        void pause(Duration duration) throws InterruptedException;
    }

    /**
     * Lets a test run an application without waiting and at a time it controls.
     *
     * @param clock the clock the application reads the time from
     * @param pause how the application waits
     */
    void useClockAndPause(Clock clock, Pause pause) {
        this.clock = clock;
        this.pause = pause;
    }

    /**
     * Lets a test look more often whether a report is due while a save runs, see {@link #whileReporting}.
     *
     * @param interval how long the reports wait between two looks
     */
    void useReportCheckInterval(Duration interval) {
        this.reportCheckInterval = interval;
    }

    /**
     * Starts an application. It replaces the previous one of the exercise once that has ended.
     *
     * @param exercise  the programming exercise, with its template and solution participation
     * @param courseId  the course of the exercise, for which the token usage of its suggestions is recorded
     * @param user      the instructor who starts it, who authors its commits
     * @param maxRounds how many changes it may save, from 1 to {@link #MAX_ROUNDS}
     * @return the state right after the start
     * @throws BadRequestAlertException         if the number of rounds is out of range
     * @throws ConflictException                if an application of the exercise is already running
     * @throws ServiceUnavailableAlertException if too many applications are running
     */
    public SandboxPolicySuggestionLoopDTO start(ProgrammingExercise exercise, long courseId, User user, int maxRounds) {
        if (maxRounds < 1 || maxRounds > MAX_ROUNDS) {
            throw new BadRequestAlertException("An automatic application saves from 1 to " + MAX_ROUNDS + " changes.", ENTITY_NAME, "sandboxSuggestionLoopRounds");
        }
        String key = String.valueOf(exercise.getId());
        ZonedDateTime now = ZonedDateTime.now(clock);
        Run run = new Run(key, exercise, courseId, user, maxRounds, now);
        Claim claim = claim(key, run.state(PolicySuggestionLoopState.RUNNING, PolicySuggestionLoopStep.SUGGESTING, null, null, now));
        run.stored = claim.stored();
        try {
            executor.execute(() -> run(run));
        }
        catch (TaskRejectedException e) {
            giveBack(key, claim, now);
            throw new ServiceUnavailableAlertException("Too many automatic applications of policy suggestions are running. Try again later.", ENTITY_NAME,
                    "sandboxSuggestionLoopBusy");
        }
        return find(exercise).orElseGet(() -> read(run.stored).orElseThrow());
    }

    /**
     * Reads the application of an exercise.
     *
     * @param exercise the programming exercise
     * @return the running application or the last one that ended; empty if there is none or it is too old
     */
    public Optional<SandboxPolicySuggestionLoopDTO> find(ProgrammingExercise exercise) {
        String key = String.valueOf(exercise.getId());
        String stored = loops().get(key);
        return read(stored).map(loop -> isInterrupted(loop) ? interrupt(key, stored, loop) : loop);
    }

    /**
     * Ends an application that stopped reporting. Its failure is stored in place of its running state, so that its worker, which may only have waited in
     * the queue, loses the slot and saves nothing after the client was told that it ended.
     *
     * @param stored the running state as it was read
     * @return the failed application; or the state that was stored meanwhile instead
     */
    private SandboxPolicySuggestionLoopDTO interrupt(String key, String stored, SandboxPolicySuggestionLoopDTO loop) {
        SandboxPolicySuggestionLoopDTO failed = interrupted(loop);
        DistributedMap<String, String> loops = loops();
        if (loops.replace(key, stored, write(failed))) {
            return failed;
        }
        return read(loops.get(key)).map(current -> isInterrupted(current) ? interrupted(current) : current).orElse(failed);
    }

    /**
     * @param exercise the programming exercise
     * @return whether an application of the exercise is running, during which nobody else suggests or saves a suggested change
     */
    public boolean isRunning(ProgrammingExercise exercise) {
        return find(exercise).filter(loop -> loop.state().isRunning()).isPresent();
    }

    /**
     * Asks the running application of an exercise to stop. It stops before its next step: a suggestion it is waiting for still ends, but nothing more is
     * saved.
     *
     * @param exercise  the programming exercise
     * @param startedAt when the application to stop was started, as the instructor saw it; another application of the exercise, e.g. one that another
     *                      instructor started meanwhile, is then not asked to stop. Null asks the current one to stop
     * @return the application with the request to stop; the current one, unchanged, if it is not the one named; empty if the exercise has none
     */
    public Optional<SandboxPolicySuggestionLoopDTO> stop(ProgrammingExercise exercise, @Nullable ZonedDateTime startedAt) {
        String key = String.valueOf(exercise.getId());
        DistributedMap<String, String> loops = loops();
        for (int attempt = 0; attempt < 10; attempt++) {
            String stored = loops.get(key);
            Optional<SandboxPolicySuggestionLoopDTO> loop = read(stored);
            if (loop.isEmpty() || !loop.get().state().isRunning() || isInterrupted(loop.get()) || loop.get().stopRequested()
                    || (startedAt != null && !loop.get().startedAt().isEqual(startedAt))) {
                return find(exercise);
            }
            if (loops.replace(key, stored, write(withStopRequested(loop.get())))) {
                return find(exercise);
            }
        }
        throw new ConflictException("The automatic application changed while it was asked to stop. Try again.", ENTITY_NAME, "sandboxSuggestionLoopChanged");
    }

    /**
     * Takes the slot of the exercise, on whichever node the request arrived.
     *
     * @throws ConflictException if an application of the exercise is running, or if another request took the slot at the same time
     */
    private Claim claim(String key, SandboxPolicySuggestionLoopDTO started) {
        // Taking the slot and setting its lifetime happen under the lock that a refused start also holds while it gives the slot back, so that neither sets the
        // lifetime of the other's state.
        DistributedLock slotLock = slotLock(key);
        slotLock.lock();
        try {
            DistributedMap<String, String> loops = loops();
            String claimed = write(started);
            String previous = loops.putIfAbsent(key, claimed);
            if (previous == null) {
                return new Claim(claimed, null);
            }
            boolean running = read(previous).filter(loop -> loop.state().isRunning() && !isInterrupted(loop)).isPresent();
            // The ended application is replaced in one step: a removal followed by a put let another start take the empty slot in between, which then gave it back
            // without the ended application if its executor refused it.
            if (running || !loops.replace(key, previous, claimed)) {
                throw new ConflictException("An automatic application of policy suggestions is already running for this exercise.", ENTITY_NAME, "sandboxSuggestionLoopRunning");
            }
            // A replacement keeps the expiry of the ended application, which may come before the worker first stores its state, so the new one gets its own. If the
            // entry expired in between, the slot is free and is taken anew.
            if (!loops.refreshTimeToLive(key, TIME_TO_LIVE) && loops.putIfAbsent(key, claimed, TIME_TO_LIVE) != null) {
                throw new ConflictException("An automatic application of policy suggestions is already running for this exercise.", ENTITY_NAME, "sandboxSuggestionLoopRunning");
            }
            return new Claim(claimed, previous);
        }
        finally {
            slotLock.unlock();
        }
    }

    /**
     * The slot of an exercise that a start took.
     *
     * @param stored   the state that marks the slot as taken by the new application
     * @param replaced the state of the application that had the slot before; null if there was none
     */
    private record Claim(String stored, @Nullable String replaced) {
    }

    /**
     * Gives back the slot of a start that found no free worker. Only the slot this request took is given back, also after a request to stop changed its state
     * meanwhile, since no worker will end it; the slot of another application that took it since stays. The application it replaced is put back for the rest
     * of its time, so that a refused start does not lose its rounds.
     *
     * @param startedAt when the refused application was started, which identifies its state, also with a request to stop
     */
    private void giveBack(String key, Claim claim, ZonedDateTime startedAt) {
        DistributedMap<String, String> loops = loops();
        // The rest of the lifetime of the application this start replaced; none if there was none or if its time is up.
        Optional<Duration> rest = Optional.ofNullable(claim.replaced()).flatMap(this::read)
                .map(previous -> Duration.between(ZonedDateTime.now(clock), previous.updatedAt().plus(TIME_TO_LIVE))).filter(Duration::isPositive);
        // The lock keeps another start from taking the slot between putting the application before back and setting its lifetime, which would then shorten
        // the lifetime of the new application instead.
        DistributedLock slotLock = slotLock(key);
        slotLock.lock();
        try {
            for (int attempt = 0; attempt < 10; attempt++) {
                String current = loops.get(key);
                if (current == null || read(current).filter(loop -> loop.startedAt().isEqual(startedAt)).isEmpty()) {
                    return;
                }
                // The application before is put back in the same step that removes this one, so that another start never finds the slot empty in between and
                // takes it without that application.
                if (rest.isPresent() ? loops.replace(key, current, claim.replaced()) : loops.remove(key, current)) {
                    rest.ifPresent(lifetime -> loops.refreshTimeToLive(key, lifetime));
                    return;
                }
            }
        }
        finally {
            slotLock.unlock();
        }
    }

    /**
     * Runs the rounds and stores how the application ended. Every failure ends in a stored state, so that the client never waits for an application that is
     * gone; only one that lost the slot of its exercise stores nothing.
     */
    private void run(Run run) {
        Ending ending;
        try {
            ending = rounds(run);
        }
        catch (StopRequestedException e) {
            ending = new Ending(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.STOPPED_BY_INSTRUCTOR, null);
        }
        catch (SupersededException e) {
            log.info("An automatic application of policy suggestions for programming exercise {} stopped, because it no longer has its slot", run.exercise.getId());
            return;
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            ending = new Ending(PolicySuggestionLoopState.FAILED, PolicySuggestionLoopOutcome.INTERRUPTED, null);
        }
        catch (RuntimeException e) {
            log.error("The automatic application of policy suggestions for programming exercise {} failed", run.exercise.getId(), e);
            ending = new Ending(PolicySuggestionLoopState.FAILED, PolicySuggestionLoopOutcome.ERROR, null);
        }
        end(run, ending);
    }

    /**
     * The rounds: each one suggests, and if the suggestion changes the policies, saves the change and waits for the builds it started. If the solution build
     * of the saved commit still has a blocked access, the next round follows; after the last allowed save, one more suggestion tells whether the saved
     * policies are enough.
     *
     * @return how the application ended
     */
    private Ending rounds(Run run) throws StopRequestedException, SupersededException, InterruptedException {
        for (int round = 1;; round++) {
            run.round = round;
            store(run, PolicySuggestionLoopStep.SUGGESTING);
            Optional<SandboxPolicySuggestionDTO> suggested = suggestUntilTheModelAnswers(run);
            if (suggested.isEmpty() || suggested.get().state() != PolicySuggestionState.SUCCEEDED) {
                return new Ending(PolicySuggestionLoopState.FAILED, PolicySuggestionLoopOutcome.SUGGESTION_FAILED, suggested.map(SandboxPolicySuggestionDTO::failure).orElse(null));
            }
            SandboxPolicySuggestionDTO suggestion = suggested.get();
            SandboxPolicyChangeDTO change = suggestion.change();
            // Without a solution build that ran the tests of the commit, e.g. after a compilation failure, nothing was counted, which a 0 would hide.
            @Nullable
            Integer blocked = solutionRanTests(suggestion) ? blockedInSolution(suggestion) : null;
            run.current = new RoundDTO(round, suggestion.baseCommitHash(), blocked, suggestion.tests().size(), change == null ? 0 : change.policies().size(), null, null);
            // A round after a save reads the builds of the saved commit; a suggestion of another commit, pushed meanwhile, says nothing about them.
            boolean madeForTheSavedCommit = run.savedCommit == null || run.savedCommit.equals(suggestion.baseCommitHash());
            if (suggestion.outdated() || !madeForTheSavedCommit) {
                return new Ending(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.REPOSITORY_CHANGED, null);
            }
            // The solution builds without a blocked access, so nothing is saved, whatever the suggestion would change.
            if (blocked != null && blocked == 0) {
                return new Ending(PolicySuggestionLoopState.FINISHED, PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS, null);
            }
            if (change == null) {
                return new Ending(PolicySuggestionLoopState.FINISHED, PolicySuggestionLoopOutcome.NOTHING_TO_ALLOW, null);
            }
            // A warning names an access that is rarely meant, so only the instructor decides whether it is saved; the suggestion stays for the review.
            if (!suggestion.warnings().isEmpty()) {
                return new Ending(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.REVIEW_NEEDED, null);
            }
            if (round > run.maxRounds) {
                return new Ending(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.ROUND_LIMIT, null);
            }
            store(run, PolicySuggestionLoopStep.SAVING);
            Optional<String> commit;
            try {
                commit = save(run, change);
            }
            catch (SavedButUnconfirmedException e) {
                // The commit may be in the tests repository, so the round names the commit of this change, which the instructor checks.
                log.warn("The automatic application for programming exercise {} saved round {}, but the save could not be completed", run.exercise.getId(), round, e);
                recordUnconfirmedSave(run);
                return new Ending(PolicySuggestionLoopState.FAILED, PolicySuggestionLoopOutcome.SAVE_FAILED, null);
            }
            catch (ConflictException e) {
                log.info("The automatic application for programming exercise {} could not save round {}: {}", run.exercise.getId(), round, e.getMessage());
                return EXERCISE_SAVE_RUNNING.equals(e.getErrorKey()) ? new Ending(PolicySuggestionLoopState.FAILED, PolicySuggestionLoopOutcome.SAVE_FAILED, null)
                        : new Ending(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.REPOSITORY_CHANGED, null);
            }
            catch (RuntimeException e) {
                log.warn("The automatic application for programming exercise {} could not save round {}", run.exercise.getId(), round, e);
                return new Ending(PolicySuggestionLoopState.FAILED, PolicySuggestionLoopOutcome.SAVE_FAILED, null);
            }
            if (commit.isEmpty()) {
                return new Ending(PolicySuggestionLoopState.FAILED, PolicySuggestionLoopOutcome.SAVE_FAILED, null);
            }
            run.current = new RoundDTO(round, run.current.baseCommitHash(), blocked, run.current.testsWithAccess(), run.current.changedPolicies(), commit.get(), null);
            // The processing of a save, also a resumed one, runs at the head commit of the repository, which a push in the meantime may have moved; it skips the
            // saved commit then, so no build of it follows.
            if (!inputService.testsHeadCommit(run.exercise).filter(commit.get()::equals).isPresent()) {
                return new Ending(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.REPOSITORY_CHANGED, null);
            }
            store(run, PolicySuggestionLoopStep.WAITING_FOR_BUILDS);
            if (!awaitBuilds(run, commit.get())) {
                return new Ending(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.BUILDS_TIMED_OUT, null);
            }
            run.current = new RoundDTO(round, run.current.baseCommitHash(), blocked, run.current.testsWithAccess(), run.current.changedPolicies(), commit.get(),
                    ZonedDateTime.now(clock));
            run.finished.add(run.current);
            run.current = null;
            run.savedCommit = commit.get();
            // A push while the builds ran makes its own commit the one the policies are judged by, which the builds of the saved commit say nothing about.
            if (!inputService.testsHeadCommit(run.exercise).filter(run.savedCommit::equals).isPresent()) {
                return new Ending(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.REPOSITORY_CHANGED, null);
            }
            // The builds of the saved commit already tell whether its policies are enough; only an access they still block is worth asking the model about.
            if (inputService.solutionBlocksNothingAt(run.exercise, run.savedCommit)) {
                return new Ending(PolicySuggestionLoopState.FINISHED, PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS, null);
            }
        }
    }

    /**
     * Makes the suggestion of a round. A request the language model did not answer, e.g. because its provider refused it with HTTP 429, is made again after
     * {@link #MODEL_RETRY_DELAY}, at most {@link #MODEL_ATTEMPTS} times; an answer that the checks refused is not, the suggestion has asked again for it.
     *
     * @return the last suggestion; empty if another suggestion took its place
     */
    private Optional<SandboxPolicySuggestionDTO> suggestUntilTheModelAnswers(Run run) throws StopRequestedException, SupersededException, InterruptedException {
        for (int attempt = 1;; attempt++) {
            Optional<SandboxPolicySuggestionDTO> suggested = suggest(run);
            boolean modelFailed = suggested.filter(suggestion -> suggestion.failure() == PolicySuggestionFailure.MODEL_FAILED).isPresent();
            if (!modelFailed || attempt == MODEL_ATTEMPTS) {
                return suggested;
            }
            log.info("The language model did not answer round {} of the automatic application for programming exercise {}; it is asked again in {}", run.round,
                    run.exercise.getId(), MODEL_RETRY_DELAY);
            ZonedDateTime until = ZonedDateTime.now(clock).plus(MODEL_RETRY_DELAY);
            while (ZonedDateTime.now(clock).isBefore(until)) {
                waitAWhile(run);
            }
        }
    }

    /**
     * Starts a suggestion and waits until it has ended.
     *
     * @return the ended suggestion; empty if another suggestion took its place, which only happens once it counted as interrupted
     */
    private Optional<SandboxPolicySuggestionDTO> suggest(Run run) throws StopRequestedException, SupersededException, InterruptedException {
        // The wait for a suggestion that runs already and the own suggestion each have their own limit, so a long wait does not cut the own one short.
        ZonedDateTime admissionDeadline = ZonedDateTime.now(clock).plus(SUGGESTION_TIMEOUT);
        SandboxPolicySuggestionDTO started;
        while (true) {
            // A request to stop that arrived while it waited, e.g. for the model to be asked again, keeps it from asking; a suggestion already asked ends.
            requireOwnership(run);
            try {
                // A round after a save judges the saved commit by its own builds, not by a later build of another commit.
                started = suggestionService.start(run.exercise, run.courseId, run.user.getId(), run.savedCommit != null);
                break;
            }
            catch (ConflictException e) {
                // A suggestion that an instructor started just before this application took the exercise is waited for, then this one starts.
                if (!SUGGESTION_RUNNING.equals(e.getErrorKey()) || ZonedDateTime.now(clock).isAfter(admissionDeadline)) {
                    throw e;
                }
            }
            waitAWhile(run);
        }
        ZonedDateTime deadline = ZonedDateTime.now(clock).plus(SUGGESTION_TIMEOUT);
        while (true) {
            ZonedDateTime startedAt = started.startedAt();
            Optional<SandboxPolicySuggestionDTO> suggestion = suggestionService.find(run.exercise).filter(found -> found.startedAt().isEqual(startedAt));
            if (suggestion.isEmpty() || !suggestion.get().state().isRunning()) {
                // A request to stop that arrived while the suggestion ran ends the application as stopped, whatever the suggestion found.
                requireOwnership(run);
                return suggestion;
            }
            if (ZonedDateTime.now(clock).isAfter(deadline)) {
                return Optional.empty();
            }
            waitAWhile(run);
        }
    }

    /**
     * Saves the change of a suggestion in one commit, like an instructor saves it after the review, while the tests repository still has the commit the
     * suggestion was made for. Another save or a repository copy of the exercise that runs at the same time is waited for.
     *
     * @return the commit that holds the change
     * @throws ConflictException            if the tests repository has another head commit, or if other saves of the exercise kept running
     * @throws SavedButUnconfirmedException if the change was pushed, but its builds kept not starting or its commit kept not being readable
     */
    private Optional<String> save(Run run, SandboxPolicyChangeDTO change) throws StopRequestedException, SupersededException, InterruptedException, SavedButUnconfirmedException {
        String message = "Allow the accesses the policy suggestion found (automatic round " + run.round + " of " + run.maxRounds + ")";
        SandboxPolicyChangeDTO named = new SandboxPolicyChangeDTO(change.baseCommitHash(), message, change.policies(), change.removedPolicyPaths());
        run.resumedSave = false;
        run.confirmedCommit = null;
        run.savedChange = named;
        try {
            return saveAttempts(run, named);
        }
        catch (StopRequestedException | InterruptedException | RuntimeException e) {
            // A stop, an interruption while it waits for the next attempt or a refused retry, e.g. after another instructor changed a policy, after a save that
            // pushed the change but could not confirm it, still records the pushed commit, so the change does not show as unsaved.
            if (run.confirmedCommit != null) {
                // The save confirmed its commit before the release of the exercise failed, e.g. because its reservation was lost.
                recordCommit(run, run.confirmedCommit);
            }
            else if (run.resumedSave) {
                recordUnconfirmedSave(run);
            }
            throw e;
        }
    }

    /**
     * Records in the current round that its change may be in the tests repository: it names the commit that carries the fingerprint of this very change, which
     * the instructor checks. A commit pushed after it belongs to another change and is not named; without a commit of this change, the round names none.
     */
    private void recordUnconfirmedSave(Run run) {
        SandboxPolicyService.ChangeLookup lookup = run.savedChange == null ? new SandboxPolicyService.ChangeLookup(null, true)
                : policyService.lookUpCommitOfChange(run.exercise, run.savedChange);
        recordCommit(run, lookup.commit());
        if (!lookup.readable()) {
            // Whether the change is in the tests repository is unknown, so the round says so rather than that it was not saved.
            RoundDTO current = run.current;
            run.current = new RoundDTO(current.round(), current.baseCommitHash(), current.blockedAccesses(), current.testsWithAccess(), current.changedPolicies(), null, null,
                    true);
        }
    }

    /**
     * Whether a save whose push failed may still have pushed the change, e.g. if only the acknowledgement of the push got lost: a commit carries the change, or
     * the tests repository could not be read, so that this is unknown. A retry of the same change saves nothing twice.
     */
    private boolean mayHavePushed(Run run, SandboxPolicyChangeDTO named) {
        SandboxPolicyService.ChangeLookup lookup = policyService.lookUpCommitOfChange(run.exercise, named);
        return lookup.commit() != null || !lookup.readable();
    }

    /** Records in the current round the commit that holds its change; null for none. */
    private void recordCommit(Run run, @Nullable String commit) {
        RoundDTO current = run.current;
        run.current = new RoundDTO(current.round(), current.baseCommitHash(), current.blockedAccesses(), current.testsWithAccess(), current.changedPolicies(), commit, null);
    }

    private Optional<String> saveAttempts(Run run, SandboxPolicyChangeDTO named)
            throws StopRequestedException, SupersededException, InterruptedException, SavedButUnconfirmedException {
        for (int attempt = 1;; attempt++) {
            // A request to stop that arrived while it waited, or another application that took the exercise, keeps it from saving.
            requireOwnership(run);
            // Like a manual save, an automatic one is refused once the course has ended, also if its end date was moved while the application waited. The
            // exercise was read when the application started, so the date is read anew.
            if (inputService.courseEnded(run.exercise)) {
                throw new AccessForbiddenException("The course has ended. Extend the course end date to change the sandbox of this exercise.");
            }
            try {
                // The application keeps reporting until the exercise is released, since the release runs the processing of the saved change, which may wait,
                // see SandboxTestRepositoryService. The confirmed commit is recorded before, so that a failed release does not lose it.
                return Optional.ofNullable(whileReporting(run, () -> {
                    try (var _ = mutationGuard.claimExternalMutation(run.exercise.getId())) {
                        // A build result that arrives while this lease is held skips the discovery of its test cases, also during a retry of a change that was
                        // processed already, which takes no boundary of its own; the discovery is replayed once the lease is released.
                        mutationGuard.afterExternalMutation(run.exercise.getId(), () -> policyService.replaySkippedTestCaseDiscovery(run.exercise));
                        // Claiming the exercise may take a while, during which a request to stop may arrive.
                        requireOwnership(run);
                        String saved = policyService.saveAtUnchangedHead(run.exercise, named, run.user);
                        run.confirmedCommit = saved;
                        return saved;
                    }
                }));
            }
            catch (ConflictException e) {
                if (!EXERCISE_SAVE_RUNNING.equals(e.getErrorKey()) || attempt == SAVE_ATTEMPTS) {
                    throw e;
                }
            }
            catch (HttpStatusException e) {
                // The change is pushed, but its builds did not start or its commit could not be read. The same request resumes that and saves nothing twice. A
                // failed push may still have reached the repository, e.g. if only its acknowledgement got lost; a commit of this very change tells.
                if (!SAVED_BUT_UNCONFIRMED.contains(e.getErrorKey()) && !(PUSH_FAILED.equals(e.getErrorKey()) && mayHavePushed(run, named))) {
                    throw e;
                }
                if (attempt == SAVE_ATTEMPTS) {
                    throw new SavedButUnconfirmedException(e);
                }
                run.resumedSave = true;
            }
            waitAWhile(run);
        }
    }

    /**
     * Runs a step that does not return to the application for a while, e.g. a save that waits for a repository copy of the exercise, while another thread keeps
     * storing its state every {@link #HEARTBEAT}. Otherwise a save that takes longer than {@link #INTERRUPTED_AFTER} lets the application count as
     * interrupted, and the application loses its slot although its save goes on. The reports end with the step. A request to stop that a report finds
     * does not end them: they keep renewing the stored state with the request, so that the application still has its slot when the step returns, can record
     * what the step saved and then stops. A lost slot ends them; the application takes it up once the step returned, like after any other step.
     *
     * @return what the step returned
     */
    private <T> T whileReporting(Run run, ReportedStep<T> step) throws StopRequestedException, SupersededException {
        AtomicBoolean done = new AtomicBoolean();
        Thread reports = Thread.ofVirtual().name("sandbox-policy-loop-report-" + run.key).start(() -> {
            try {
                while (!done.get()) {
                    Thread.sleep(reportCheckInterval);
                    if (done.get() || ZonedDateTime.now(clock).isBefore(run.reportedAt.plus(HEARTBEAT))) {
                        continue;
                    }
                    if (!run.stopRequested) {
                        try {
                            store(run, run.step);
                            continue;
                        }
                        catch (StopRequestedException e) {
                            run.stopRequested = true;
                        }
                    }
                    if (!renewWithStopRequested(run)) {
                        return;
                    }
                }
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            catch (SupersededException e) {
                // The application takes this up itself once the step returned, see requireOwnership.
                log.debug("The reports of the automatic application for programming exercise {} ended, because it lost its slot", run.exercise.getId());
            }
        });
        try {
            return step.get();
        }
        finally {
            done.set(true);
            reports.interrupt();
            awaitEnd(reports);
        }
    }

    /** A step of {@link #whileReporting}, which may find that the application is to stop or lost its slot. */
    @FunctionalInterface
    private interface ReportedStep<T> {

        T get() throws StopRequestedException, SupersededException;
    }

    /**
     * Stores the state of an application that the instructor asked to stop again, with that request, so that it keeps its slot while a step still runs.
     *
     * @return whether the application still has its slot; a state that another request changed meanwhile is renewed at the next report
     */
    private boolean renewWithStopRequested(Run run) {
        DistributedMap<String, String> loops = loops();
        String current = loops.get(run.key);
        if (!owns(run, current) || !read(current).map(SandboxPolicySuggestionLoopDTO::stopRequested).orElse(false)) {
            return false;
        }
        ZonedDateTime now = ZonedDateTime.now(clock);
        String next = write(withStopRequested(run.state(PolicySuggestionLoopState.RUNNING, run.step, null, null, now)));
        if (loops.replace(run.key, current, next)) {
            loops.refreshTimeToLive(run.key, TIME_TO_LIVE);
            run.stored = next;
            run.reportedAt = now;
        }
        return true;
    }

    /** Waits until the thread has ended, also if the waiting thread is interrupted meanwhile, whose interruption is then kept. */
    private static void awaitEnd(Thread thread) {
        boolean interrupted = false;
        while (thread.isAlive()) {
            try {
                thread.join();
            }
            catch (InterruptedException e) { // NOSONAR java:S2142 - reviewed, the interruption is restored below once the thread has ended
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Waits until the template and solution builds of the saved commit have finished.
     *
     * @return whether they did before {@link #BUILDS_TIMEOUT}
     */
    private boolean awaitBuilds(Run run, String commitHash) throws StopRequestedException, SupersededException, InterruptedException {
        ZonedDateTime deadline = ZonedDateTime.now(clock).plus(BUILDS_TIMEOUT);
        while (true) {
            // A result that only appears after the deadline does not count.
            if (ZonedDateTime.now(clock).isAfter(deadline)) {
                return false;
            }
            if (inputService.buildsRanFor(run.exercise, commitHash)) {
                // The lookup may have taken until after the deadline, so a result it found only then does not count either.
                return !ZonedDateTime.now(clock).isAfter(deadline);
            }
            waitAWhile(run);
        }
    }

    /**
     * Waits for {@link #POLL_INTERVAL} and stores the state again every {@link #HEARTBEAT}, which also takes up a request to stop.
     */
    private void waitAWhile(Run run) throws StopRequestedException, SupersededException, InterruptedException {
        pause.pause(POLL_INTERVAL);
        if (!ZonedDateTime.now(clock).isBefore(run.reportedAt.plus(HEARTBEAT))) {
            store(run, run.step);
        }
    }

    /**
     * Whether the latest solution build that the suggestion read ran the tests of the commit the suggestion is made for, so that its blocked accesses say
     * something about the policies of that commit. A build that only compiled, without a test result, does not count, and neither does one of another
     * commit, e.g. a clean build of an older commit while the head has not been built yet; the suggestion may still read it to learn from it.
     */
    private static boolean solutionRanTests(SandboxPolicySuggestionDTO suggestion) {
        return suggestion.builds().stream().anyMatch(build -> build.build() == PolicySuggestionBuild.SOLUTION && build.available() && !build.buildFailed() && build.testCases() > 0
                && build.commitHash() != null && build.commitHash().equals(suggestion.baseCommitHash()));
    }

    private static int blockedInSolution(SandboxPolicySuggestionDTO suggestion) {
        return suggestion.builds().stream().filter(build -> build.build() == PolicySuggestionBuild.SOLUTION).mapToInt(SandboxPolicySuggestionDTO.BuildDTO::blockedAccesses)
                .findFirst().orElse(0);
    }

    /**
     * Stores the state of a running application, if it still has the slot of its exercise.
     *
     * @throws StopRequestedException if the instructor asked it to stop meanwhile
     * @throws SupersededException    if another application took its slot, or its entry expired
     */
    private void store(Run run, PolicySuggestionLoopStep step) throws StopRequestedException, SupersededException {
        // A state without the request to stop would replace the one the reports during the last step kept renewing with it.
        if (run.stopRequested) {
            throw new StopRequestedException();
        }
        ZonedDateTime now = ZonedDateTime.now(clock);
        String next = write(run.state(PolicySuggestionLoopState.RUNNING, step, null, null, now));
        DistributedMap<String, String> loops = loops();
        if (!loops.replace(run.key, run.stored, next)) {
            if (ownedWithStopRequested(run)) {
                throw new StopRequestedException();
            }
            throw new SupersededException();
        }
        // Each report renews the lifetime of the entry, so a running application never expires, however long one of its steps, e.g. a save, takes.
        loops.refreshTimeToLive(run.key, TIME_TO_LIVE);
        run.stored = next;
        run.step = step;
        run.reportedAt = now;
    }

    /**
     * Stores how an application ended. A request to stop that arrived meanwhile does not keep it from storing its end.
     */
    private void end(Run run, Ending ending) {
        if (run.current != null) {
            run.finished.add(run.current);
            run.current = null;
        }
        String next = write(run.state(ending.state(), null, ending.outcome(), ending.failure(), ZonedDateTime.now(clock)));
        DistributedMap<String, String> loops = loops();
        if (loops.replace(run.key, run.stored, next)) {
            loops.refreshTimeToLive(run.key, TIME_TO_LIVE);
            return;
        }
        String stored = loops.get(run.key);
        if (owns(run, stored) && loops.replace(run.key, stored, next)) {
            loops.refreshTimeToLive(run.key, TIME_TO_LIVE);
            return;
        }
        log.info("The automatic application for programming exercise {} could not store its end, because it no longer has its slot", run.exercise.getId());
    }

    /**
     * Makes sure that the run still has the slot of its exercise and was not asked to stop.
     *
     * @throws StopRequestedException if the instructor asked it to stop
     * @throws SupersededException    if it counted as interrupted or another application took its slot
     */
    private void requireOwnership(Run run) throws StopRequestedException, SupersededException {
        String stored = loops().get(run.key);
        if (!owns(run, stored)) {
            throw new SupersededException();
        }
        if (read(stored).map(SandboxPolicySuggestionLoopDTO::stopRequested).orElse(false)) {
            throw new StopRequestedException();
        }
    }

    private boolean ownedWithStopRequested(Run run) {
        String stored = loops().get(run.key);
        return owns(run, stored) && read(stored).map(SandboxPolicySuggestionLoopDTO::stopRequested).orElse(false);
    }

    /**
     * Whether a stored state belongs to this run, which only the run itself and a request to stop write. The start is compared as an instant, because the
     * stored time may name its zone differently from the one the run took it in.
     */
    private boolean owns(Run run, @Nullable String stored) {
        return read(stored).filter(loop -> loop.state().isRunning() && loop.startedAt().isEqual(run.startedAt) && loop.startedBy().equals(run.user.getLogin())).isPresent();
    }

    private boolean isInterrupted(SandboxPolicySuggestionLoopDTO loop) {
        return loop.state().isRunning() && loop.updatedAt().plus(INTERRUPTED_AFTER).isBefore(ZonedDateTime.now(clock));
    }

    private static SandboxPolicySuggestionLoopDTO interrupted(SandboxPolicySuggestionLoopDTO loop) {
        return new SandboxPolicySuggestionLoopDTO(PolicySuggestionLoopState.FAILED, null, loop.round(), loop.maxRounds(), loop.startedAt(), loop.updatedAt(), loop.startedBy(),
                loop.stopRequested(), PolicySuggestionLoopOutcome.INTERRUPTED, null, loop.rounds());
    }

    private static SandboxPolicySuggestionLoopDTO withStopRequested(SandboxPolicySuggestionLoopDTO loop) {
        return new SandboxPolicySuggestionLoopDTO(loop.state(), loop.step(), loop.round(), loop.maxRounds(), loop.startedAt(), loop.updatedAt(), loop.startedBy(), true,
                loop.outcome(), loop.failure(), loop.rounds());
    }

    private String write(SandboxPolicySuggestionLoopDTO loop) {
        return jsonMapper.writeValueAsString(loop);
    }

    /**
     * @param stored a stored application; null if the exercise has none
     * @return the application; empty if there is none or if it was written by a release whose applications this one cannot read
     */
    private Optional<SandboxPolicySuggestionLoopDTO> read(@Nullable String stored) {
        if (stored == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(jsonMapper.readValue(stored, SandboxPolicySuggestionLoopDTO.class));
        }
        catch (JacksonException e) {
            log.warn("Could not read a stored automatic application of policy suggestions, so it is ignored: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * The map is requested on each use rather than in the constructor, so creating the service never contacts the distributed data provider.
     */
    /** @return the lock under which starts take the slot of the exercise and refused starts give it back */
    private DistributedLock slotLock(String key) {
        return distributedDataProvider.getLock(SLOT_LOCK + key);
    }

    private DistributedMap<String, String> loops() {
        return distributedDataProvider.getExpiringMap(LOOPS_MAP, TIME_TO_LIVE);
    }

    /** How an application ended. */
    private record Ending(PolicySuggestionLoopState state, PolicySuggestionLoopOutcome outcome, @Nullable PolicySuggestionFailure failure) {
    }

    /** What one application knows about itself while it runs. */
    private static final class Run {

        private final String key;

        private final ProgrammingExercise exercise;

        private final long courseId;

        private final User user;

        private final int maxRounds;

        private final ZonedDateTime startedAt;

        private final List<RoundDTO> finished = new ArrayList<>();

        /** The commit the last saved change created, which the next round has to be made for; null before the first save. */
        private @Nullable String savedCommit;

        /** Whether the last save resumed the processing of a change it had pushed before, which then ran at the head commit the repository had by then. */
        private boolean resumedSave;

        /** The commit the last save confirmed, also if the release of the exercise failed afterwards; null until it confirmed one. */
        private @Nullable String confirmedCommit;

        /** The change the last save sent, by whose fingerprint its commit is found if the save could not confirm it; null before the first save. */
        private @Nullable SandboxPolicyChangeDTO savedChange;

        /** The round that is under way; null between two rounds. */
        private @Nullable RoundDTO current;

        private int round = 1;

        private PolicySuggestionLoopStep step = PolicySuggestionLoopStep.SUGGESTING;

        /** The state this application stored last. As long as it is the stored state of the exercise, the application has the slot of the exercise. */
        private String stored = "";

        /** When this application stored its state last. */
        private ZonedDateTime reportedAt;

        /**
         * Whether the reports during a step found that the instructor asked the application to stop, so that its stored state, which they keep renewing,
         * carries that request; see {@link SandboxPolicySuggestionLoopService#whileReporting}.
         */
        private boolean stopRequested;

        private Run(String key, ProgrammingExercise exercise, long courseId, User user, int maxRounds, ZonedDateTime startedAt) {
            this.key = key;
            this.exercise = exercise;
            this.courseId = courseId;
            this.user = user;
            this.maxRounds = maxRounds;
            this.startedAt = startedAt;
            this.reportedAt = startedAt;
        }

        private SandboxPolicySuggestionLoopDTO state(PolicySuggestionLoopState state, @Nullable PolicySuggestionLoopStep step, @Nullable PolicySuggestionLoopOutcome outcome,
                @Nullable PolicySuggestionFailure failure, ZonedDateTime updatedAt) {
            List<RoundDTO> rounds = new ArrayList<>(finished);
            if (current != null) {
                rounds.add(current);
            }
            return new SandboxPolicySuggestionLoopDTO(state, step, round, maxRounds, startedAt, updatedAt, user.getLogin(), false, outcome, failure, List.copyOf(rounds));
        }
    }

    /** Stops an application whose instructor asked it to stop. It is a checked exception, so that no handler of a failure takes it for one. */
    private static final class StopRequestedException extends Exception {

        private StopRequestedException() {
            super("The instructor asked the automatic application to stop", null, false, false);
        }
    }

    /** Stops an application that has lost the slot of its exercise. */
    /** A save whose change is pushed, but that could not be completed in {@link #SAVE_ATTEMPTS} attempts. */
    private static final class SavedButUnconfirmedException extends Exception {

        private SavedButUnconfirmedException(Exception cause) {
            super("The change was pushed, but its save could not be completed", cause);
        }
    }

    private static final class SupersededException extends Exception {

        private SupersededException() {
            super("The automatic application no longer has the slot of its exercise", null, false, false);
        }
    }
}
