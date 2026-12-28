package de.tum.cit.aet.artemis.sandbox.service;

import static de.tum.cit.aet.artemis.sandbox.service.SandboxConfigurationService.ENTITY_NAME;

import java.time.Clock;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.concurrent.Executor;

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
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService;
import de.tum.cit.aet.artemis.sandbox.config.SandboxEnabled;
import de.tum.cit.aet.artemis.sandbox.config.SandboxPolicySuggestionConfiguration;
import de.tum.cit.aet.artemis.sandbox.config.SandboxPolicySuggestionEnabled;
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
 * Like a suggestion, an application runs in the background and its state is a plain entry in the distributed data of the cluster, which only its worker
 * writes. A request to stop is an entry of its own, which the worker reads before each step.
 */
@Conditional({ SandboxEnabled.class, SandboxPolicySuggestionEnabled.class })
@Lazy
@Service
public class SandboxPolicySuggestionLoopService {

    private static final Logger log = LoggerFactory.getLogger(SandboxPolicySuggestionLoopService.class);

    /** The applications by exercise id, as JSON, like the suggestions. */
    private static final String LOOPS_MAP = "sandboxPolicySuggestionLoops";

    /** The requests to stop by exercise id: when the application to stop was started. */
    private static final String STOPS_MAP = "sandboxPolicySuggestionLoopStops";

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

    /** A round asks the language model a second time if it did not answer, e.g. because its provider refused the request with HTTP 429. */
    static final int MODEL_ATTEMPTS = 2;

    /** How long a round waits before it asks the language model again. */
    static final Duration MODEL_RETRY_DELAY = Duration.ofMinutes(2);

    /** How long an entry can be read after it was last written; a running application writes its state every {@link #HEARTBEAT}. */
    static final Duration TIME_TO_LIVE = Duration.ofHours(2);

    /** The suggestion service refuses a start while a suggestion of the exercise runs. */
    private static final String SUGGESTION_RUNNING = "sandboxSuggestionRunning";

    /** The mutation guard refuses a save while another save or a repository copy of the exercise runs. */
    private static final String EXERCISE_SAVE_RUNNING = "exerciseSaveRunning";

    private final SandboxPolicySuggestionService suggestionService;

    private final SandboxPolicyService policyService;

    private final SandboxPolicySuggestionInputService inputService;

    private final ProgrammingExerciseMutationGuardService mutationGuard;

    private final DistributedDataProvider distributedDataProvider;

    private final JsonMapper jsonMapper;

    private final Executor executor;

    private Clock clock = Clock.systemDefaultZone();

    private Pause pause = Thread::sleep;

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
        if (isRunning(exercise)) {
            throw new ConflictException("An automatic application of policy suggestions is already running for this exercise.", ENTITY_NAME, "sandboxSuggestionLoopRunning");
        }
        String key = String.valueOf(exercise.getId());
        ZonedDateTime now = ZonedDateTime.now(clock);
        PolicySuggestionLoopRun run = new PolicySuggestionLoopRun(key, exercise, courseId, user, maxRounds, now);
        SandboxPolicySuggestionLoopDTO started = run.state(PolicySuggestionLoopState.RUNNING, PolicySuggestionLoopStep.SUGGESTING, null, null, now);
        stops().remove(key);
        loops().put(key, write(started));
        try {
            executor.execute(() -> run(run));
        }
        catch (TaskRejectedException _) {
            loops().remove(key);
            throw new ServiceUnavailableAlertException("Too many automatic applications of policy suggestions are running. Try again later.", ENTITY_NAME,
                    "sandboxSuggestionLoopBusy");
        }
        return find(exercise).orElse(started);
    }

    /**
     * Reads the application of an exercise. A running one that stopped reporting is reported as interrupted.
     *
     * @param exercise the programming exercise
     * @return the running application or the last one that ended; empty if there is none or it is too old
     */
    public Optional<SandboxPolicySuggestionLoopDTO> find(ProgrammingExercise exercise) {
        String key = String.valueOf(exercise.getId());
        return read(loops().get(key)).map(loop -> {
            if (isInterrupted(loop)) {
                return interrupted(loop);
            }
            return loop.state().isRunning() && isStopRequested(key, loop) ? withStopRequested(loop) : loop;
        });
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
     * @param startedAt when the application to stop was started, as the instructor saw it; another application of the exercise is then not asked to stop.
     *                      Null asks the current one to stop
     * @return the application with the request to stop; the current one, unchanged, if it is not the one named; empty if the exercise has none
     */
    public Optional<SandboxPolicySuggestionLoopDTO> stop(ProgrammingExercise exercise, @Nullable ZonedDateTime startedAt) {
        Optional<SandboxPolicySuggestionLoopDTO> loop = find(exercise);
        if (loop.isPresent() && loop.get().state().isRunning() && (startedAt == null || loop.get().startedAt().isEqual(startedAt))) {
            stops().put(String.valueOf(exercise.getId()), loop.get().startedAt().toInstant().toString());
            return find(exercise);
        }
        return loop;
    }

    /**
     * Runs the rounds and stores how the application ended. Every failure ends in a stored state, so that the client never waits for an application that is
     * gone; only one that another application replaced stores nothing.
     */
    private void run(PolicySuggestionLoopRun run) {
        PolicySuggestionLoopEnding ending;
        try {
            ending = rounds(run);
        }
        catch (LoopStopRequestedException _) {
            ending = new PolicySuggestionLoopEnding(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.STOPPED_BY_INSTRUCTOR, null);
        }
        catch (LoopSupersededException _) {
            log.info("An automatic application of policy suggestions for programming exercise {} stopped, because another one replaced it", run.exercise.getId());
            return;
        }
        catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            ending = new PolicySuggestionLoopEnding(PolicySuggestionLoopState.FAILED, PolicySuggestionLoopOutcome.INTERRUPTED, null);
        }
        catch (RuntimeException e) {
            log.error("The automatic application of policy suggestions for programming exercise {} failed", run.exercise.getId(), e);
            ending = new PolicySuggestionLoopEnding(PolicySuggestionLoopState.FAILED, PolicySuggestionLoopOutcome.ERROR, null);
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
    private PolicySuggestionLoopEnding rounds(PolicySuggestionLoopRun run) throws LoopStopRequestedException, LoopSupersededException, InterruptedException {
        for (int round = 1;; round++) {
            run.round = round;
            store(run, PolicySuggestionLoopStep.SUGGESTING);
            Optional<SandboxPolicySuggestionDTO> suggested = suggestUntilTheModelAnswers(run);
            if (suggested.isEmpty() || suggested.get().state() != PolicySuggestionState.SUCCEEDED) {
                return new PolicySuggestionLoopEnding(PolicySuggestionLoopState.FAILED, PolicySuggestionLoopOutcome.SUGGESTION_FAILED,
                        suggested.map(SandboxPolicySuggestionDTO::failure).orElse(null));
            }
            SandboxPolicySuggestionDTO suggestion = suggested.get();
            SandboxPolicyChangeDTO change = suggestion.change();
            // Without a solution build that ran the tests of the commit, e.g. after a compilation failure, nothing was counted, which a 0 would hide.
            @Nullable
            Integer blocked = PolicySuggestionLoopRounds.solutionRanTests(suggestion) ? PolicySuggestionLoopRounds.blockedInSolution(suggestion) : null;
            run.current = new RoundDTO(round, suggestion.baseCommitHash(), blocked, suggestion.tests().size(), change == null ? 0 : change.policies().size(), null, null);
            Optional<PolicySuggestionLoopEnding> ending = PolicySuggestionLoopRounds.endingBeforeSave(run, suggestion, blocked);
            if (ending.isEmpty()) {
                ending = saveRound(run, change);
            }
            if (ending.isPresent()) {
                return ending.get();
            }
        }
    }

    /**
     * Saves the change of the round once and waits for the builds of its commit. A save that fails ends the application, because its change may be in the
     * tests repository already.
     *
     * @return how the application ends after the round; empty if it goes on with the next round
     */
    private Optional<PolicySuggestionLoopEnding> saveRound(PolicySuggestionLoopRun run, SandboxPolicyChangeDTO change)
            throws LoopStopRequestedException, LoopSupersededException, InterruptedException {
        store(run, PolicySuggestionLoopStep.SAVING);
        String commit;
        try {
            commit = save(run, change);
        }
        catch (ConflictException e) {
            log.info("The automatic application for programming exercise {} could not save round {}: {}", run.exercise.getId(), run.round, e.getMessage());
            return Optional.of(
                    EXERCISE_SAVE_RUNNING.equals(e.getErrorKey()) ? new PolicySuggestionLoopEnding(PolicySuggestionLoopState.FAILED, PolicySuggestionLoopOutcome.SAVE_FAILED, null)
                            : new PolicySuggestionLoopEnding(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.REPOSITORY_CHANGED, null));
        }
        catch (RuntimeException e) {
            log.warn("The automatic application for programming exercise {} could not save round {}", run.exercise.getId(), run.round, e);
            return Optional.of(new PolicySuggestionLoopEnding(PolicySuggestionLoopState.FAILED, PolicySuggestionLoopOutcome.SAVE_FAILED, null));
        }
        RoundDTO current = run.current;
        run.current = new RoundDTO(current.round(), current.baseCommitHash(), current.blockedAccesses(), current.testsWithAccess(), current.changedPolicies(), commit, null);
        // The processing of a save runs at the head commit of the repository, which a push in the meantime may have moved; it skips the saved commit then.
        if (!inputService.testsHeadCommit(run.exercise).filter(commit::equals).isPresent()) {
            return Optional.of(new PolicySuggestionLoopEnding(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.REPOSITORY_CHANGED, null));
        }
        store(run, PolicySuggestionLoopStep.WAITING_FOR_BUILDS);
        if (!awaitBuilds(run, commit)) {
            return Optional.of(new PolicySuggestionLoopEnding(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.BUILDS_TIMED_OUT, null));
        }
        run.finished.add(new RoundDTO(current.round(), current.baseCommitHash(), current.blockedAccesses(), current.testsWithAccess(), current.changedPolicies(), commit,
                ZonedDateTime.now(clock)));
        run.current = null;
        run.savedCommit = commit;
        // The builds of the saved commit already tell whether its policies are enough; only an access they still block is worth asking the model about.
        if (inputService.solutionBlocksNothingAt(run.exercise, commit)) {
            return Optional.of(new PolicySuggestionLoopEnding(PolicySuggestionLoopState.FINISHED, PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS, null));
        }
        return Optional.empty();
    }

    /**
     * Saves the change of a suggestion in one commit, like an instructor saves it after the review. The exercise is read anew, so that the save checks the
     * end date of the course as it is stored now.
     *
     * @return the commit that holds the change
     */
    private String save(PolicySuggestionLoopRun run, SandboxPolicyChangeDTO change) throws LoopStopRequestedException, LoopSupersededException {
        String message = "Allow the accesses the policy suggestion found (automatic round " + run.round + " of " + run.maxRounds + ")";
        SandboxPolicyChangeDTO named = new SandboxPolicyChangeDTO(change.baseCommitHash(), message, change.policies(), change.removedPolicyPaths());
        ProgrammingExercise current = inputService.current(run.exercise);
        // Coordinates with live saves and generation runs that change the same repositories.
        try (var _ = mutationGuard.claimExternalMutation(run.exercise.getId())) {
            checkpoint(run);
            return policyService.saveAtUnchangedHead(current, named, run.user);
        }
    }

    /**
     * Makes the suggestion of a round. A request the language model did not answer is made again once, after {@link #MODEL_RETRY_DELAY}; an answer that the
     * checks refused is not, the suggestion has asked again for it.
     *
     * @return the last suggestion; empty if another suggestion took its place
     */
    private Optional<SandboxPolicySuggestionDTO> suggestUntilTheModelAnswers(PolicySuggestionLoopRun run)
            throws LoopStopRequestedException, LoopSupersededException, InterruptedException {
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
     * Starts a suggestion and waits until it has ended. A suggestion that an instructor started just before is waited for first.
     *
     * @return the ended suggestion; empty if another suggestion took its place or it did not end in time
     */
    private Optional<SandboxPolicySuggestionDTO> suggest(PolicySuggestionLoopRun run) throws LoopStopRequestedException, LoopSupersededException, InterruptedException {
        ZonedDateTime deadline = ZonedDateTime.now(clock).plus(SUGGESTION_TIMEOUT);
        SandboxPolicySuggestionDTO started = null;
        while (started == null) {
            checkpoint(run);
            try {
                // A round after a save judges the saved commit by its own builds, not by a later build of another commit.
                started = suggestionService.start(run.exercise, run.courseId, run.user.getId(), run.savedCommit != null);
            }
            catch (ConflictException e) {
                if (!SUGGESTION_RUNNING.equals(e.getErrorKey()) || ZonedDateTime.now(clock).isAfter(deadline)) {
                    throw e;
                }
                waitAWhile(run);
            }
        }
        ZonedDateTime startedAt = started.startedAt();
        deadline = ZonedDateTime.now(clock).plus(SUGGESTION_TIMEOUT);
        while (true) {
            Optional<SandboxPolicySuggestionDTO> suggestion = suggestionService.find(run.exercise).filter(found -> found.startedAt().isEqual(startedAt));
            if (suggestion.isEmpty() || !suggestion.get().state().isRunning()) {
                // A request to stop that arrived while the suggestion ran ends the application as stopped, whatever the suggestion found.
                checkpoint(run);
                return suggestion;
            }
            if (ZonedDateTime.now(clock).isAfter(deadline)) {
                return Optional.empty();
            }
            waitAWhile(run);
        }
    }

    /**
     * Waits until the template and solution builds of the saved commit have finished.
     *
     * @return whether they did before {@link #BUILDS_TIMEOUT}
     */
    private boolean awaitBuilds(PolicySuggestionLoopRun run, String commitHash) throws LoopStopRequestedException, LoopSupersededException, InterruptedException {
        ZonedDateTime deadline = ZonedDateTime.now(clock).plus(BUILDS_TIMEOUT);
        while (!ZonedDateTime.now(clock).isAfter(deadline)) {
            if (inputService.buildsRanFor(run.exercise, commitHash)) {
                return true;
            }
            waitAWhile(run);
        }
        return false;
    }

    /**
     * Waits for {@link #POLL_INTERVAL} and stores the state again every {@link #HEARTBEAT}, which also takes up a request to stop.
     */
    private void waitAWhile(PolicySuggestionLoopRun run) throws LoopStopRequestedException, LoopSupersededException, InterruptedException {
        pause.pause(POLL_INTERVAL);
        if (!ZonedDateTime.now(clock).isBefore(run.reportedAt.plus(HEARTBEAT))) {
            store(run, run.step);
        }
    }

    /**
     * Stores the state of the running application.
     *
     * @throws LoopStopRequestedException if the instructor asked it to stop
     * @throws LoopSupersededException    if another application replaced it
     */
    private void store(PolicySuggestionLoopRun run, PolicySuggestionLoopStep step) throws LoopStopRequestedException, LoopSupersededException {
        checkpoint(run);
        ZonedDateTime now = ZonedDateTime.now(clock);
        run.step = step;
        run.reportedAt = now;
        loops().put(run.key, write(run.state(PolicySuggestionLoopState.RUNNING, step, null, null, now)));
    }

    /**
     * Makes sure that the application may take its next step.
     *
     * @throws LoopStopRequestedException if the instructor asked it to stop
     * @throws LoopSupersededException    if another application replaced it, which a start only does once this one counted as interrupted
     */
    private void checkpoint(PolicySuggestionLoopRun run) throws LoopStopRequestedException, LoopSupersededException {
        Optional<SandboxPolicySuggestionLoopDTO> stored = read(loops().get(run.key));
        if (stored.isEmpty() || !stored.get().startedAt().isEqual(run.startedAt) || !stored.get().state().isRunning()) {
            throw new LoopSupersededException();
        }
        if (isStopRequested(run.key, stored.get())) {
            throw new LoopStopRequestedException();
        }
    }

    /**
     * Stores how an application ended, unless another application replaced it. An application that the instructor asked to stop, e.g. while it read the
     * builds of its last save, ends as stopped by the instructor, unless it failed.
     */
    private void end(PolicySuggestionLoopRun run, PolicySuggestionLoopEnding ending) {
        if (run.current != null) {
            run.finished.add(run.current);
            run.current = null;
        }
        Optional<SandboxPolicySuggestionLoopDTO> stored = read(loops().get(run.key));
        if (stored.isEmpty() || !stored.get().startedAt().isEqual(run.startedAt)) {
            log.info("The automatic application for programming exercise {} did not store its end, because another one replaced it", run.exercise.getId());
            return;
        }
        PolicySuggestionLoopEnding end = isStopRequested(run.key, stored.get()) && ending.state() != PolicySuggestionLoopState.FAILED
                ? new PolicySuggestionLoopEnding(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.STOPPED_BY_INSTRUCTOR, null)
                : ending;
        loops().put(run.key, write(run.state(end.state(), null, end.outcome(), end.failure(), ZonedDateTime.now(clock))));
        stops().remove(run.key);
    }

    private boolean isStopRequested(String key, SandboxPolicySuggestionLoopDTO loop) {
        return loop.startedAt().toInstant().toString().equals(stops().get(key));
    }

    private boolean isInterrupted(SandboxPolicySuggestionLoopDTO loop) {
        return loop.state().isRunning() && loop.updatedAt().plus(INTERRUPTED_AFTER).isBefore(ZonedDateTime.now(clock));
    }

    private static SandboxPolicySuggestionLoopDTO interrupted(SandboxPolicySuggestionLoopDTO loop) {
        return new SandboxPolicySuggestionLoopDTO(PolicySuggestionLoopState.FAILED, null, loop.round(), loop.maxRounds(), loop.startedAt(), loop.updatedAt(), loop.startedBy(),
                false, PolicySuggestionLoopOutcome.INTERRUPTED, null, loop.rounds());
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

    /** The maps are requested on each use rather than in the constructor, so creating the service never contacts the distributed data provider. */
    private DistributedMap<String, String> loops() {
        return distributedDataProvider.getExpiringMap(LOOPS_MAP, TIME_TO_LIVE);
    }

    private DistributedMap<String, String> stops() {
        return distributedDataProvider.getExpiringMap(STOPS_MAP, TIME_TO_LIVE);
    }
}
