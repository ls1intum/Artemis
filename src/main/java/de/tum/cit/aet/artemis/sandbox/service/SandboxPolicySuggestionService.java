package de.tum.cit.aet.artemis.sandbox.service;

import static de.tum.cit.aet.artemis.sandbox.service.SandboxConfigurationService.ENTITY_NAME;

import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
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

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.sandbox.config.SandboxEnabled;
import de.tum.cit.aet.artemis.sandbox.config.SandboxPolicySuggestionConfiguration;
import de.tum.cit.aet.artemis.sandbox.config.SandboxPolicySuggestionEnabled;
import de.tum.cit.aet.artemis.sandbox.domain.CompatibilityVerdict;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionFailure;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionState;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxStatus;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyPreviewDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO;
import de.tum.cit.aet.artemis.sandbox.util.PolicyChanges;
import de.tum.cit.aet.artemis.sandbox.util.PolicySuggestionAnswers;
import de.tum.cit.aet.artemis.sandbox.util.PolicySuggestionChanges;
import de.tum.cit.aet.artemis.sandbox.util.PolicySuggestionPrompt;
import de.tum.cit.aet.artemis.sandbox.util.PolicySuggestionResults;

/**
 * Suggests the security policies of a programming exercise (Objective 3): it reads the exercise, asks a language model which resource accesses each test
 * needs, checks the answer as untrusted input and builds the change of the policies from it. Nothing is written to the tests repository: the instructor
 * reviews the change and saves it through the policy editor's own save, which checks it again.
 * <p>
 * A suggestion takes as long as the model needs, so it runs in the background and the client asks for its state. The state is kept in the distributed data
 * of the cluster, so that any node answers, for as long as an instructor plausibly comes back to it. Each exercise has at most one running suggestion.
 */
@Conditional({ SandboxEnabled.class, SandboxPolicySuggestionEnabled.class })
@Lazy
@Service
public class SandboxPolicySuggestionService {

    private static final Logger log = LoggerFactory.getLogger(SandboxPolicySuggestionService.class);

    /**
     * The suggestions by exercise id, as JSON: a suggestion nests the policy documents, and JSON keeps an entry of an older release readable when one of
     * their records gains a component, which the positional encoding of the distributed data does not.
     */
    private static final String SUGGESTIONS_MAP = "sandboxPolicySuggestions";

    /** How long a suggestion can be read after its start; afterwards the policies it was made for have probably changed anyway. */
    private static final Duration TIME_TO_LIVE = Duration.ofHours(2);

    /**
     * After this time a running suggestion counts as interrupted, e.g. because its node was restarted, and a new one may take its slot. A suggestion usually
     * ends far earlier, but nothing bounds it: it can wait in the queue, and the time limit and the retries of its preset are configurable. A run that is
     * still alive when it loses its slot therefore stops at its next step, see {@link #store}.
     */
    static final Duration RUNNING_TIMEOUT = Duration.ofMinutes(30);

    /** The model is asked again once, with what the checks refused in its first answer. */
    private static final int MAX_ATTEMPTS = 2;

    private static final String UNREADABLE_ANSWER = "The answer was not a single JSON object in the requested format, or it was cut off. Answer with the JSON object only, with short reasons.";

    private final SandboxPolicyService policyService;

    private final SandboxPolicySuggestionInputService inputService;

    private final SandboxPolicySuggestionModelService modelService;

    private final DistributedDataProvider distributedDataProvider;

    private final JsonMapper jsonMapper;

    private final Executor executor;

    public SandboxPolicySuggestionService(SandboxPolicyService policyService, SandboxPolicySuggestionInputService inputService, SandboxPolicySuggestionModelService modelService,
            DistributedDataProvider distributedDataProvider, JsonMapper jsonMapper, @Qualifier(SandboxPolicySuggestionConfiguration.EXECUTOR) Executor executor) {
        this.policyService = policyService;
        this.inputService = inputService;
        this.modelService = modelService;
        this.distributedDataProvider = distributedDataProvider;
        this.jsonMapper = jsonMapper;
        this.executor = executor;
    }

    /**
     * Starts a suggestion for the head commit of the tests repository. It replaces the previous suggestion of the exercise.
     *
     * @param exercise  the programming exercise, with its template and solution participation
     * @param courseId  the course of the exercise, for which the token usage of the model is recorded
     * @param userId    the instructor who starts the suggestion, for whom the token usage of the model is recorded
     * @param admission checks that the suggestion may start, e.g. that no automatic application runs for the exercise, and refuses it by throwing; it runs
     *                      while the slot of the exercise is locked, so that nothing else takes the slot or replaces its suggestion between the check and the start
     * @return the state of the suggestion right after its start
     * @throws BadRequestAlertException         if the exercise is no Java exercise or its sandbox is not active and configured
     * @throws ConflictException                if a suggestion for the exercise is already running
     * @throws ServiceUnavailableAlertException if too many suggestions are running
     */
    public SandboxPolicySuggestionDTO start(ProgrammingExercise exercise, long courseId, long userId, Runnable admission) {
        return start(exercise, courseId, userId, false, admission);
    }

    /**
     * Starts a suggestion like {@link #start(ProgrammingExercise, long, long, Runnable)}, but, if asked to, from the builds of the commit it is made for, e.g. for the
     * next round of an automatic application, which judges the commit it saved by the builds of that commit only, not by a later build of another one.
     *
     * @param exercise              the programming exercise, with its template and solution participation
     * @param courseId              the course of the exercise, for which the token usage of the model is recorded
     * @param userId                the instructor who starts the suggestion, for whom the token usage of the model is recorded
     * @param buildsOfTheBaseCommit whether the suggestion reads the latest builds of the head commit of the tests repository instead of the latest builds
     * @return the state of the suggestion right after its start
     */
    public SandboxPolicySuggestionDTO start(ProgrammingExercise exercise, long courseId, long userId, boolean buildsOfTheBaseCommit) {
        return start(exercise, courseId, userId, buildsOfTheBaseCommit, () -> {
        });
    }

    private SandboxPolicySuggestionDTO start(ProgrammingExercise exercise, long courseId, long userId, boolean buildsOfTheBaseCommit, Runnable admission) {
        SandboxPolicyService.Snapshot snapshot = policyService.getSnapshot(exercise);
        if (snapshot.status() != SandboxStatus.CONFIGURED) {
            throw new BadRequestAlertException("A policy can only be suggested while the sandbox is active and configured.", ENTITY_NAME, "sandboxSuggestionNotConfigured");
        }
        String key = String.valueOf(exercise.getId());
        Progress progress = new Progress(ZonedDateTime.now(ZoneId.systemDefault()), snapshot.policies().baseCommitHash());
        Claim claim = claim(key, progress.at(PolicySuggestionState.COLLECTING), admission);
        progress.stored = claim.stored();
        try {
            SandboxPolicySuggestionModelService.Caller caller = new SandboxPolicySuggestionModelService.Caller(courseId, exercise.getId(), userId);
            executor.execute(() -> run(key, exercise, snapshot, buildsOfTheBaseCommit, progress, caller));
        }
        catch (TaskRejectedException _) {
            giveBack(key, claim);
            throw new ServiceUnavailableAlertException("Too many policy suggestions are running. Try again in a few minutes.", ENTITY_NAME, "sandboxSuggestionBusy");
        }
        return find(exercise).orElseGet(() -> progress.at(PolicySuggestionState.COLLECTING));
    }

    /**
     * Reads the suggestion of an exercise.
     *
     * @param exercise the programming exercise
     * @return the running suggestion or the last one that finished; empty if there is none or it is too old
     */
    public Optional<SandboxPolicySuggestionDTO> find(ProgrammingExercise exercise) {
        String key = String.valueOf(exercise.getId());
        String stored = suggestions().get(key);
        return read(stored).map(suggestion -> isInterrupted(suggestion) ? interrupt(key, stored, suggestion) : suggestion).map(suggestion -> withOutdated(exercise, suggestion));
    }

    /**
     * Ends a suggestion that has been running for longer than {@link #RUNNING_TIMEOUT}. Its failure is stored in place of its running state, so that its
     * worker, which may still be waiting for the model, loses the slot and cannot store a result after the client was told that it failed.
     *
     * <p>
     * The failure replaces exactly the state that was read, so a progress update of the worker in between defeats it. The state is then read again, and the
     * failure replaces the newer running state, until it is stored or the suggestion is no longer running past its time: a result the worker stored, a
     * suggestion started meanwhile, or none. Each failed attempt means that the worker stored something in between, and a running worker stores only a few
     * progress updates before it stores its result, so this ends.
     *
     * @param stored the running state as it was read
     * @return the failed suggestion as it was stored; or the state that was stored meanwhile instead, e.g. the result the worker stored just before
     */
    private SandboxPolicySuggestionDTO interrupt(String key, String stored, SandboxPolicySuggestionDTO suggestion) {
        DistributedMap<String, String> suggestions = suggestions();
        String expected = stored;
        SandboxPolicySuggestionDTO running = suggestion;
        while (true) {
            SandboxPolicySuggestionDTO failed = interrupted(running);
            if (suggestions.replace(key, expected, write(failed))) {
                return failed;
            }
            String current = suggestions.get(key);
            Optional<SandboxPolicySuggestionDTO> read = read(current);
            if (read.isEmpty()) {
                // The suggestion expired meanwhile; the client still learns that it failed.
                return failed;
            }
            if (!isInterrupted(read.get())) {
                return read.get();
            }
            expected = current;
            running = read.get();
        }
    }

    /**
     * The slot of an exercise that a start took.
     *
     * @param stored   the state that marks the slot as taken by the new suggestion
     * @param replaced the state of the suggestion that had the slot before; null if there was none
     */
    private record Claim(String stored, @Nullable String replaced) {
    }

    /**
     * Gives back the slot of a start that could not be run. Only the slot this request took is given back, not the one of a suggestion that replaced it
     * meanwhile, and the suggestion it replaced takes its place again in one step, for the rest of its time, so that a refused start does not lose it and no
     * other start finds the slot empty in between. It holds the lock of the slot, like {@link #claim}, so that no other start takes the slot between putting
     * the previous suggestion back and setting its time, which would then be the time of the other start.
     */
    private void giveBack(String key, Claim claim) {
        DistributedMap<String, String> suggestions = suggestions();
        Optional<Duration> rest = Optional.ofNullable(claim.replaced()).flatMap(this::read)
                .map(previous -> Duration.between(ZonedDateTime.now(ZoneId.systemDefault()), previous.startedAt().plus(TIME_TO_LIVE))).filter(Duration::isPositive);
        suggestions.lock(key);
        try {
            if (rest.isEmpty()) {
                suggestions.remove(key, claim.stored());
            }
            else if (suggestions.replace(key, claim.stored(), claim.replaced())) {
                suggestions.refreshTimeToLive(key, rest.get());
            }
        }
        finally {
            suggestions.unlock(key);
        }
    }

    /**
     * Takes the slot of the exercise for a new suggestion, on whichever node the request arrived. It holds the lock of the slot, so that it does not overlap
     * with another start or with a refused start that gives its slot back.
     *
     * @param admission checks under the lock that the suggestion may start, and refuses it by throwing
     * @return the slot this suggestion took
     * @throws ConflictException if a suggestion of the exercise is running, or if another request took the slot at the same time
     */
    private Claim claim(String key, SandboxPolicySuggestionDTO started, Runnable admission) {
        DistributedMap<String, String> suggestions = suggestions();
        String claimed = write(started);
        suggestions.lock(key);
        try {
            admission.run();
            String previous = suggestions.putIfAbsent(key, claimed);
            if (previous == null) {
                return new Claim(claimed, null);
            }
            boolean running = read(previous).filter(suggestion -> suggestion.state().isRunning() && !isInterrupted(suggestion)).isPresent();
            // The previous suggestion is replaced in one step, so that no other start finds the slot empty and takes it without knowing the suggestion it would
            // have to put back. The new one is kept for its own time, not for what is left of the previous one: the time is renewed first, so that the entry
            // cannot expire between the replacement and the renewal.
            if (running || !suggestions.refreshTimeToLive(key, TIME_TO_LIVE) || !suggestions.replace(key, previous, claimed)) {
                throw new ConflictException("A policy suggestion for this exercise is already running.", ENTITY_NAME, "sandboxSuggestionRunning");
            }
            return new Claim(claimed, previous);
        }
        finally {
            suggestions.unlock(key);
        }
    }

    /**
     * Makes the suggestion and stores how it ended. Every failure ends in a stored state, so that the client never waits for a suggestion that is gone. Only
     * a suggestion that lost the slot of its exercise stores nothing: the client then reads the suggestion that took the slot.
     */
    private void run(String key, ProgrammingExercise exercise, SandboxPolicyService.Snapshot snapshot, boolean buildsOfTheBaseCommit, Progress progress,
            SandboxPolicySuggestionModelService.Caller caller) {
        try {
            store(key, progress, collectAndSuggest(key, exercise, snapshot, buildsOfTheBaseCommit, progress, caller));
        }
        catch (SupersededException _) {
            log.info("A policy suggestion for programming exercise {} stopped, because it no longer has the slot of the exercise", exercise.getId());
        }
    }

    /**
     * Reads the input of the suggestion and asks the model.
     *
     * @param buildsOfTheBaseCommit whether the input takes the latest builds of the base commit, see {@link #start(ProgrammingExercise, long, long, boolean)}
     * @return the suggestion as it ended, also a failed one
     * @throws SupersededException if the suggestion has lost the slot of its exercise
     */
    private SandboxPolicySuggestionDTO collectAndSuggest(String key, ProgrammingExercise exercise, SandboxPolicyService.Snapshot snapshot, boolean buildsOfTheBaseCommit,
            Progress progress, SandboxPolicySuggestionModelService.Caller caller) throws SupersededException {
        try {
            // A suggestion that waited in the queue until another one took its slot stops here, before it reads the repositories.
            store(key, progress, progress.at(PolicySuggestionState.COLLECTING));
            PolicySuggestionInput input = inputService.collect(exercise, snapshot, buildsOfTheBaseCommit);
            PolicySuggestionPrompt.Data data = PolicySuggestionPrompt.data(input, snapshot.policies(), snapshot.structure());
            progress.builds = PolicySuggestionResults.builds(input.builds(), snapshot.structure());
            progress.inputTruncated = data.truncated();
            return suggest(key, exercise, snapshot, progress, data.text(), caller);
        }
        catch (RuntimeException e) {
            log.error("The policy suggestion for programming exercise {} failed", exercise.getId(), e);
            return progress.failed(PolicySuggestionFailure.ERROR, List.of());
        }
    }

    /**
     * Asks the model and checks its answer, at most {@link #MAX_ATTEMPTS} times: the second request names what the checks refused in the first answer.
     *
     * @return the suggestion as it ended
     * @throws SupersededException if the suggestion has lost the slot of its exercise
     */
    private SandboxPolicySuggestionDTO suggest(String key, ProgrammingExercise exercise, SandboxPolicyService.Snapshot snapshot, Progress progress, String data,
            SandboxPolicySuggestionModelService.Caller caller) throws SupersededException {
        List<String> problems = List.of();
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            // The model is only asked by the suggestion that still has the slot of the exercise.
            store(key, progress, progress.at(PolicySuggestionState.ASKING_MODEL));
            Optional<PolicySuggestionAnswer> answer;
            try {
                answer = modelService.ask(data, problems, caller);
            }
            catch (RuntimeException e) {
                log.warn("The language model did not answer the policy suggestion for programming exercise {}", exercise.getId(), e);
                return progress.failed(PolicySuggestionFailure.MODEL_FAILED, List.of());
            }
            store(key, progress, progress.at(PolicySuggestionState.CHECKING));
            Attempt checked = answer.map(read -> check(exercise, snapshot, progress, read)).orElseGet(() -> new Attempt(null, List.of(UNREADABLE_ANSWER)));
            if (checked.suggestion() != null) {
                return checked.suggestion();
            }
            problems = checked.problems();
        }
        log.info("The policy suggestion for programming exercise {} was refused: {}", exercise.getId(), problems);
        return progress.failed(PolicySuggestionFailure.INVALID_ANSWER, problems);
    }

    /**
     * The outcome of one answer of the model.
     *
     * @param suggestion the suggestion it makes, if the checks accept it
     * @param problems   what the checks refused, which the next request names
     */
    private record Attempt(@Nullable SandboxPolicySuggestionDTO suggestion, List<String> problems) {
    }

    /**
     * Checks an answer of the model and builds the change it asks for. A new policy gets a path that neither exists nor is ignored by Git, which would leave
     * the policy out of the commit, so the save would refuse it.
     */
    private Attempt check(ProgrammingExercise exercise, SandboxPolicyService.Snapshot snapshot, Progress progress, PolicySuggestionAnswer answer) {
        PolicySuggestionAnswers.Checked checked = PolicySuggestionAnswers.check(answer, snapshot.structure());
        if (!checked.problems().isEmpty()) {
            return new Attempt(null, checked.problems());
        }
        PolicySuggestionChanges.Built built = PolicySuggestionChanges.build(snapshot.policies(), snapshot.structure(), checked.answer().tests(),
                path -> snapshot.takenPaths().contains(path) || snapshot.ignoredPaths().test(path));
        SandboxPolicyChangeDTO change = built.change();
        List<String> problems = change == null ? built.problems() : problemsOf(exercise, snapshot, change);
        if (!problems.isEmpty()) {
            return new Attempt(null, problems);
        }
        log.info("Suggested the security policies of programming exercise {}: {} tests need accesses, {} findings, {} policies change", exercise.getId(),
                checked.answer().tests().size(), checked.answer().findings().size(), change == null ? 0 : change.policies().size());
        return new Attempt(progress.succeeded(checked.answer(), built, checked.warnings()), List.of());
    }

    /**
     * Checks a built change like a save of the policy editor would: the rules for the tests of a policy, which also rewrite the {@code @Policy}
     * annotations, and whether the Ares version the tests repository pins accepts the rendered policies.
     *
     * @return why a save would refuse the change; empty if it would not
     */
    private List<String> problemsOf(ProgrammingExercise exercise, SandboxPolicyService.Snapshot snapshot, SandboxPolicyChangeDTO change) {
        try {
            SandboxPolicyPreviewDTO preview = policyService.previewAtBaseCommit(exercise, change);
            PolicyChanges.rewrittenTestClasses(snapshot.javaSources(), change);
            return preview.verdict() == CompatibilityVerdict.INCOMPATIBLE ? preview.problems() : List.of();
        }
        catch (BadRequestAlertException e) {
            return List.of(e.getMessage());
        }
    }

    /** What is known of a running suggestion, from which each of its stored states is written. */
    private static final class Progress {

        private final ZonedDateTime startedAt;

        private final String baseCommitHash;

        private List<SandboxPolicySuggestionDTO.BuildDTO> builds = List.of();

        private boolean inputTruncated;

        /** The state this suggestion stored last. As long as it is the stored state of the exercise, the suggestion has the slot of the exercise. */
        private String stored = "";

        private Progress(ZonedDateTime startedAt, String baseCommitHash) {
            this.startedAt = startedAt;
            this.baseCommitHash = baseCommitHash;
        }

        private SandboxPolicySuggestionDTO at(PolicySuggestionState state) {
            return new SandboxPolicySuggestionDTO(state, startedAt, baseCommitHash, false, builds, inputTruncated, List.of(), List.of(), null, List.of(), null, List.of(),
                    List.of());
        }

        private SandboxPolicySuggestionDTO failed(PolicySuggestionFailure failure, List<String> problems) {
            return new SandboxPolicySuggestionDTO(PolicySuggestionState.FAILED, startedAt, baseCommitHash, false, builds, inputTruncated, List.of(), List.of(), null, List.of(),
                    failure, problems, List.of());
        }

        private SandboxPolicySuggestionDTO succeeded(PolicySuggestionAnswer answer, PolicySuggestionChanges.Built built, List<String> warnings) {
            return new SandboxPolicySuggestionDTO(PolicySuggestionState.SUCCEEDED, startedAt, baseCommitHash, false, builds, inputTruncated,
                    PolicySuggestionResults.tests(answer.tests(), built.policyPathsByTest()), PolicySuggestionResults.findings(answer.findings()), built.change(),
                    PolicySuggestionResults.assignmentChanges(built), null, List.of(), warnings);
        }
    }

    private static boolean isInterrupted(SandboxPolicySuggestionDTO suggestion) {
        return suggestion.state().isRunning() && suggestion.startedAt().plus(RUNNING_TIMEOUT).isBefore(ZonedDateTime.now(ZoneId.systemDefault()));
    }

    private static SandboxPolicySuggestionDTO interrupted(SandboxPolicySuggestionDTO suggestion) {
        return new SandboxPolicySuggestionDTO(PolicySuggestionState.FAILED, suggestion.startedAt(), suggestion.baseCommitHash(), false, suggestion.builds(),
                suggestion.inputTruncated(), List.of(), List.of(), null, List.of(), PolicySuggestionFailure.INTERRUPTED, List.of(), List.of());
    }

    /**
     * A finished suggestion is made for one commit of the tests repository. Once the repository has another head commit, e.g. because the suggested change
     * was saved, a save of the change would be refused as a conflict, so the client offers a new suggestion instead.
     */
    private SandboxPolicySuggestionDTO withOutdated(ProgrammingExercise exercise, SandboxPolicySuggestionDTO suggestion) {
        boolean outdated = suggestion.state() == PolicySuggestionState.SUCCEEDED
                && inputService.testsHeadCommit(exercise).filter(head -> !head.equals(suggestion.baseCommitHash())).isPresent();
        if (!outdated) {
            return suggestion;
        }
        return new SandboxPolicySuggestionDTO(suggestion.state(), suggestion.startedAt(), suggestion.baseCommitHash(), true, suggestion.builds(), suggestion.inputTruncated(),
                suggestion.tests(), suggestion.findings(), suggestion.change(), suggestion.assignmentChanges(), suggestion.failure(), suggestion.problems(), suggestion.warnings());
    }

    /**
     * Stores the next state of a suggestion, if it still has the slot of its exercise. It has lost the slot if the stored state is not the one it stored
     * last: then it counted as interrupted and another suggestion took its place, or its entry expired. Its state must not overwrite the one of the other
     * suggestion, so it stops.
     *
     * @throws SupersededException if the suggestion has lost the slot
     */
    private void store(String key, Progress progress, SandboxPolicySuggestionDTO suggestion) throws SupersededException {
        String next = write(suggestion);
        if (!suggestions().replace(key, progress.stored, next)) {
            throw new SupersededException();
        }
        progress.stored = next;
    }

    /** Stops a suggestion that has lost the slot of its exercise. It is a checked exception, so that no handler of a failure takes it for one. */
    private static final class SupersededException extends Exception {

        private SupersededException() {
            super("The policy suggestion no longer has the slot of its exercise", null, false, false);
        }
    }

    private String write(SandboxPolicySuggestionDTO suggestion) {
        return jsonMapper.writeValueAsString(suggestion);
    }

    /**
     * @param stored a stored suggestion; null if the exercise has none
     * @return the suggestion; empty if there is none or if it was written by a release whose suggestions this one cannot read
     */
    private Optional<SandboxPolicySuggestionDTO> read(@Nullable String stored) {
        if (stored == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(jsonMapper.readValue(stored, SandboxPolicySuggestionDTO.class));
        }
        catch (JacksonException e) {
            log.warn("Could not read a stored policy suggestion, so it is ignored: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * The map is requested on each use rather than in the constructor, so creating the service never contacts the distributed data provider.
     */
    private DistributedMap<String, String> suggestions() {
        return distributedDataProvider.getExpiringMap(SUGGESTIONS_MAP, TIME_TO_LIVE);
    }
}
