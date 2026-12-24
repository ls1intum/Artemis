package de.tum.cit.aet.artemis.sandbox.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.stubbing.Answer;
import org.springframework.core.task.TaskRejectedException;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorAlertException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService.MutationLease;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionBuild;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionFailure;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopState;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionState;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionLoopDTO;

class SandboxPolicySuggestionLoopServiceTest {

    private static final long EXERCISE_ID = 42L;

    private static final long COURSE_ID = 7L;

    private static final String BASE_COMMIT = "0".repeat(40);

    /** The commit that each saved change of these tests creates. */
    private static final String SAVED = "c".repeat(40);

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    /** The applications that wait for a worker, as with a busy executor. */
    private final Queue<Runnable> queued = new ArrayDeque<>();

    /** The suggestions the service answers, one for each start; the last one is repeated. */
    private final List<SandboxPolicySuggestionDTO> suggestions = new ArrayList<>();

    private SandboxPolicySuggestionService suggestionService;

    /** The map of the applications, which every service of a test shares, like the nodes of a cluster. */
    private LocalDataProviderService distributedDataProvider;

    private SandboxPolicyService policyService;

    private SandboxPolicySuggestionInputService inputService;

    private ProgrammingExercise exercise;

    private User user;

    private MutableClock clock;

    /** Runs before each pause of the application, as an instructor or a build does while it waits. */
    private Runnable whileWaiting = () -> {
    };

    private int started;

    /** The commit the latest suggestion was made for. */
    private String lastBase = BASE_COMMIT;

    /** When the latest suggestion was started; the service answers every suggestion as the one of that start. */
    private ZonedDateTime lastStart;

    @BeforeEach
    void setUp() {
        suggestionService = mock(SandboxPolicySuggestionService.class);
        distributedDataProvider = new LocalDataProviderService();
        policyService = mock(SandboxPolicyService.class);
        inputService = mock(SandboxPolicySuggestionInputService.class);
        exercise = mock(ProgrammingExercise.class);
        when(exercise.getId()).thenReturn(EXERCISE_ID);
        user = new User();
        user.setId(3L);
        user.setLogin("instructor1");
        clock = new MutableClock(Instant.parse("2026-12-15T09:00:00Z"));
        when(suggestionService.start(eq(exercise), eq(COURSE_ID), anyLong(), anyBoolean())).thenAnswer(_ -> {
            started++;
            lastStart = ZonedDateTime.now(clock);
            // A suggestion is made for the head of the tests repository, which a saved change moved to its commit.
            lastBase = saved() ? SAVED : BASE_COMMIT;
            return suggestion(PolicySuggestionState.COLLECTING, 0, null);
        });
        when(suggestionService.find(exercise)).thenAnswer(_ -> Optional.of(startedAt(suggestions.get(Math.min(started, suggestions.size()) - 1), lastStart, lastBase)));
        when(inputService.buildsRanFor(eq(exercise), any())).thenReturn(true);
        // The head of the tests repository is the commit of the latest saved change.
        when(inputService.testsHeadCommit(exercise)).thenAnswer(_ -> Optional.of(saved() ? SAVED : BASE_COMMIT));
        // No commit carries a change unless a test says so.
        when(policyService.lookUpCommitOfChange(eq(exercise), any())).thenReturn(new SandboxPolicyService.ChangeLookup(null, true));
        // The exercise is read again before each save; it is the same unless a test says otherwise.
        when(inputService.current(exercise)).thenReturn(exercise);
    }

    /** What releasing the exercise after a save does, e.g. the deferred processing of the saved change. */
    private Runnable leaseRelease = () -> {
    };

    /** The guard of the exercise of the service created last. */
    private ProgrammingExerciseMutationGuardService mutationGuard;

    private SandboxPolicySuggestionLoopService service(Executor executor) {
        mutationGuard = mock(ProgrammingExerciseMutationGuardService.class);
        when(mutationGuard.claimExternalMutation(EXERCISE_ID)).thenAnswer(_ -> new MutationLease(() -> leaseRelease.run(), true));
        SandboxPolicySuggestionLoopService service = new SandboxPolicySuggestionLoopService(suggestionService, policyService, inputService, mutationGuard, distributedDataProvider,
                jsonMapper, executor);
        service.useClockAndPause(clock, duration -> {
            whileWaiting.run();
            clock.advance(duration);
        });
        return service;
    }

    /** A suggestion; the service answers it as the one of the latest start, so each one is the one the application waits for. */
    private SandboxPolicySuggestionDTO suggestion(PolicySuggestionState state, int blockedInSolution, @Nullable SandboxPolicyChangeDTO change) {
        List<SandboxPolicySuggestionDTO.BuildDTO> builds = List.of(
                new SandboxPolicySuggestionDTO.BuildDTO(PolicySuggestionBuild.TEMPLATE, true, false, BASE_COMMIT, null, 2, 2, 0, List.of()),
                new SandboxPolicySuggestionDTO.BuildDTO(PolicySuggestionBuild.SOLUTION, true, false, BASE_COMMIT, null, 2, blockedInSolution, blockedInSolution, List.of()));
        return new SandboxPolicySuggestionDTO(state, ZonedDateTime.now(clock), BASE_COMMIT, false, builds, false, List.of(), List.of(), change, List.of(), null, List.of(),
                List.of());
    }

    /**
     * The suggestion as the service answers it for a start at the commit: its builds of {@link #BASE_COMMIT}, which every fixture builds, are those of that commit,
     * like the builds a round after a save reads, see {@link SandboxPolicySuggestionLoopService}.
     */
    private static SandboxPolicySuggestionDTO startedAt(SandboxPolicySuggestionDTO suggestion, ZonedDateTime startedAt, String baseCommitHash) {
        List<SandboxPolicySuggestionDTO.BuildDTO> builds = suggestion.builds().stream()
                .map(build -> BASE_COMMIT.equals(build.commitHash())
                        ? new SandboxPolicySuggestionDTO.BuildDTO(build.build(), build.available(), build.buildFailed(), baseCommitHash, build.completedAt(), build.testCases(),
                                build.failedTestCases(), build.blockedAccesses(), build.violations())
                        : build)
                .toList();
        return new SandboxPolicySuggestionDTO(suggestion.state(), startedAt, baseCommitHash, suggestion.outdated(), builds, suggestion.inputTruncated(), suggestion.tests(),
                suggestion.findings(), suggestion.change(), suggestion.assignmentChanges(), suggestion.failure(), suggestion.problems(), suggestion.warnings());
    }

    /** Whether the application saved a change, which every test lets create the commit {@link #SAVED}. */
    private boolean saved() {
        return mockingDetails(policyService).getInvocations().stream().anyMatch(invocation -> invocation.getMethod().getName().equals("saveAtUnchangedHead"));
    }

    private void theSuggestionsAre(SandboxPolicySuggestionDTO... answers) {
        suggestions.addAll(List.of(answers));
    }

    private static SandboxPolicyChangeDTO change() {
        SandboxPolicyDocumentDTO document = new SandboxPolicyDocumentDTO("SecurityPolicy.yaml", "JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ", "de.example", "Client", List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        return new SandboxPolicyChangeDTO(BASE_COMMIT, null, List.of(new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", document, List.of())), List.of());
    }

    @Test
    void finishesAtOnceWhenTheBuildsShowNoBlockedAccess() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 0, null));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.FINISHED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS);
        assertThat(loop.startedBy()).isEqualTo("instructor1");
        assertThat(loop.rounds()).singleElement().satisfies(round -> {
            assertThat(round.round()).isEqualTo(1);
            assertThat(round.changedPolicies()).isZero();
            assertThat(round.savedCommitHash()).isNull();
        });
        verify(policyService, never()).saveAtUnchangedHead(any(), any(), any());
    }

    @Test
    void doesNotFinishOnACleanBuildOfAnotherCommit() {
        // The latest solution build is clean, but it built an older commit; the head has not been built yet.
        SandboxPolicySuggestionDTO clean = suggestion(PolicySuggestionState.SUCCEEDED, 0, null);
        List<SandboxPolicySuggestionDTO.BuildDTO> olderBuilds = clean.builds().stream().map(build -> new SandboxPolicySuggestionDTO.BuildDTO(build.build(), build.available(),
                build.buildFailed(), "a".repeat(40), build.completedAt(), build.testCases(), build.failedTestCases(), build.blockedAccesses(), build.violations())).toList();
        theSuggestionsAre(new SandboxPolicySuggestionDTO(clean.state(), clean.startedAt(), BASE_COMMIT, false, olderBuilds, false, List.of(), List.of(), null, List.of(), null,
                List.of(), List.of()));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        // That build says nothing about the policies of the head, so the application does not report them as enough.
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NOTHING_TO_ALLOW);
    }

    @Test
    void countsNoBlockedAccessesForARoundWhoseSolutionBuildRanNoTests() {
        // The solution failed to compile, so its build counted no blocked access; the suggestion still changes a policy, which is saved.
        SandboxPolicySuggestionDTO failed = suggestion(PolicySuggestionState.SUCCEEDED, 0, change());
        List<SandboxPolicySuggestionDTO.BuildDTO> failedBuilds = failed.builds().stream()
                .map(build -> build.build() == PolicySuggestionBuild.SOLUTION
                        ? new SandboxPolicySuggestionDTO.BuildDTO(build.build(), true, true, BASE_COMMIT, build.completedAt(), 0, 0, 0, List.of())
                        : build)
                .toList();
        theSuggestionsAre(new SandboxPolicySuggestionDTO(failed.state(), failed.startedAt(), BASE_COMMIT, false, failedBuilds, false, failed.tests(), failed.findings(),
                failed.change(), failed.assignmentChanges(), failed.failure(), failed.problems(), failed.warnings()), suggestion(PolicySuggestionState.SUCCEEDED, 0, null));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenReturn(SAVED);
        when(inputService.testsHeadCommit(exercise)).thenReturn(Optional.of(SAVED));
        when(inputService.buildsRanFor(eq(exercise), any())).thenReturn(true);

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        // The round shows that nothing was counted rather than no blocked access.
        assertThat(loop.rounds().getFirst().blockedAccesses()).isNull();
        assertThat(loop.rounds().getFirst().savedCommitHash()).isEqualTo(SAVED);
    }

    @Test
    void keepsReportingWhileASaveTakesLongerThanAnApplicationMayBeSilent() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        service.useReportCheckInterval(Duration.ofMillis(5));
        AtomicReference<Optional<SandboxPolicySuggestionLoopDTO>> seenDuringTheSave = new AtomicReference<>();
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenAnswer(_ -> {
            // The save waits, e.g. for a repository copy of the exercise, for longer than an application may stay silent.
            ZonedDateTime until = ZonedDateTime.now(clock).plus(SandboxPolicySuggestionLoopService.INTERRUPTED_AFTER).plusMinutes(2);
            while (ZonedDateTime.now(clock).isBefore(until)) {
                clock.advance(Duration.ofSeconds(30));
                Thread.sleep(20);
            }
            // Another request reads the application meanwhile.
            seenDuringTheSave.set(service.find(exercise));
            return SAVED;
        });
        when(inputService.solutionBlocksNothingAt(exercise, SAVED)).thenReturn(true);

        SandboxPolicySuggestionLoopDTO loop = service.start(exercise, COURSE_ID, user, 3);

        assertThat(seenDuringTheSave.get()).hasValueSatisfying(running -> assertThat(running.state()).isEqualTo(PolicySuggestionLoopState.RUNNING));
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS);
    }

    @Test
    void keepsReportingWhileTheReleaseOfTheExerciseProcessesTheSavedChangeForLongerThanAnApplicationMayBeSilent() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        service.useReportCheckInterval(Duration.ofMillis(5));
        AtomicReference<Optional<SandboxPolicySuggestionLoopDTO>> seenDuringTheRelease = new AtomicReference<>();
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenReturn(SAVED);
        // With coordination, the release of the exercise runs the processing of the saved change, which may wait for the processing of another one.
        leaseRelease = () -> {
            ZonedDateTime until = ZonedDateTime.now(clock).plus(SandboxPolicySuggestionLoopService.INTERRUPTED_AFTER).plusMinutes(2);
            while (ZonedDateTime.now(clock).isBefore(until)) {
                clock.advance(Duration.ofSeconds(30));
                try {
                    Thread.sleep(20);
                }
                catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            seenDuringTheRelease.set(service.find(exercise));
        };
        when(inputService.solutionBlocksNothingAt(exercise, SAVED)).thenReturn(true);

        SandboxPolicySuggestionLoopDTO loop = service.start(exercise, COURSE_ID, user, 3);

        assertThat(seenDuringTheRelease.get()).hasValueSatisfying(running -> assertThat(running.state()).isEqualTo(PolicySuggestionLoopState.RUNNING));
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS);
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.savedCommitHash()).isEqualTo(SAVED));
    }

    @Test
    void recordsTheConfirmedCommitOfTheFirstSaveAlsoIfReleasingTheExerciseFails() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenReturn(SAVED);
        // The save confirmed its commit, but its reservation of the exercise was lost meanwhile, so the release fails.
        leaseRelease = () -> {
            throw new IllegalStateException("The completed exercise operation lost its reservation");
        };

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        // The change is in the tests repository, so the round names its commit rather than showing it as unsaved.
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.savedCommitHash()).isEqualTo(SAVED));
        verify(policyService, never()).lookUpCommitOfChange(eq(exercise), any());
    }

    @Test
    void recordsTheConfirmedCommitAlsoIfEveryReleaseFailsToProcessItAndTheRepositoryCannotBeRead() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenReturn(SAVED);
        // Each save confirms its commit, but the processing that the release of the exercise runs fails every time, and the repository cannot be read.
        leaseRelease = () -> {
            throw new InternalServerErrorAlertException("The sandbox change was saved, but the builds could not be started.", "sandboxConfiguration", "sandboxProcessingFailed");
        };
        when(policyService.lookUpCommitOfChange(eq(exercise), any())).thenReturn(new SandboxPolicyService.ChangeLookup(null, false));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.SAVE_FAILED);
        verify(policyService, times(SandboxPolicySuggestionLoopService.SAVE_ATTEMPTS)).saveAtUnchangedHead(eq(exercise), any(), eq(user));
        // The commit was confirmed, so the round names it, although the processing of the change never completed and nothing could be looked up.
        assertThat(loop.rounds()).singleElement().satisfies(round -> {
            assertThat(round.savedCommitHash()).isEqualTo(SAVED);
            assertThat(round.saveUnconfirmed()).isFalse();
        });
    }

    @Test
    void keepsItsSlotWhileALongSaveRunsAfterTheInstructorAskedItToStopAndRecordsTheSavedCommit() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        service.useReportCheckInterval(Duration.ofMillis(5));
        AtomicReference<Optional<SandboxPolicySuggestionLoopDTO>> seenDuringTheSave = new AtomicReference<>();
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenAnswer(_ -> {
            ZonedDateTime until = ZonedDateTime.now(clock).plus(SandboxPolicySuggestionLoopService.INTERRUPTED_AFTER).plusMinutes(2);
            boolean stopped = false;
            while (ZonedDateTime.now(clock).isBefore(until)) {
                clock.advance(Duration.ofSeconds(30));
                Thread.sleep(20);
                // The instructor asks it to stop while the save still runs.
                if (!stopped) {
                    service.stop(exercise, null);
                    stopped = true;
                }
            }
            seenDuringTheSave.set(service.find(exercise));
            return SAVED;
        });

        SandboxPolicySuggestionLoopDTO loop = service.start(exercise, COURSE_ID, user, 3);

        // It still had its slot, with the request to stop, when the save returned.
        assertThat(seenDuringTheSave.get()).hasValueSatisfying(running -> {
            assertThat(running.state()).isEqualTo(PolicySuggestionLoopState.RUNNING);
            assertThat(running.stopRequested()).isTrue();
        });
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.STOPPED_BY_INSTRUCTOR);
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.savedCommitHash()).isEqualTo(SAVED));
    }

    @Test
    void savesEachChangeWaitsForItsBuildsAndRepeatsUntilNothingIsLeftToAllow() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 2, change()), suggestion(PolicySuggestionState.SUCCEEDED, 1, null));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenReturn("c".repeat(40));
        // The builds of the saved commit finish after a while.
        when(inputService.buildsRanFor(exercise, "c".repeat(40))).thenReturn(false, false, true);

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.FINISHED);
        // The model holds that the access that Ares still blocks should stay blocked.
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NOTHING_TO_ALLOW);
        assertThat(loop.round()).isEqualTo(2);
        assertThat(loop.rounds()).hasSize(2);
        assertThat(loop.rounds().getFirst()).satisfies(round -> {
            assertThat(round.blockedAccesses()).isEqualTo(2);
            assertThat(round.changedPolicies()).isEqualTo(1);
            assertThat(round.savedCommitHash()).isEqualTo("c".repeat(40));
            assertThat(round.buildsFinishedAt()).isNotNull();
        });
        assertThat(loop.rounds().getLast().blockedAccesses()).isEqualTo(1);
        // The change is saved as the suggestion built it, with a message that names the round, by the instructor who started the application.
        ArgumentCaptor<SandboxPolicyChangeDTO> saved = ArgumentCaptor.forClass(SandboxPolicyChangeDTO.class);
        verify(policyService, times(1)).saveAtUnchangedHead(eq(exercise), saved.capture(), eq(user));
        assertThat(saved.getValue().policies()).isEqualTo(change().policies());
        assertThat(saved.getValue().baseCommitHash()).isEqualTo(BASE_COMMIT);
        assertThat(saved.getValue().commitMessage()).contains("automatic round 1 of 3");
        // The first round reads the latest builds; the round after the save reads the builds of the saved commit, not a later build of another one.
        verify(suggestionService, times(1)).start(exercise, COURSE_ID, 3L, false);
        verify(suggestionService, times(1)).start(exercise, COURSE_ID, 3L, true);
    }

    @Test
    void endsWithoutAnotherSuggestionOnceTheSolutionBuildOfTheSavedCommitBlocksNothing() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 2, change()));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenReturn(SAVED);
        when(inputService.solutionBlocksNothingAt(exercise, SAVED)).thenReturn(true);

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.FINISHED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS);
        assertThat(loop.rounds()).singleElement().satisfies(round -> {
            assertThat(round.savedCommitHash()).isEqualTo(SAVED);
            assertThat(round.buildsFinishedAt()).isNotNull();
        });
        // The builds answer what a further suggestion would ask the language model.
        verify(suggestionService, times(1)).start(eq(exercise), eq(COURSE_ID), eq(3L), anyBoolean());
    }

    @Test
    void stopsAtTheRoundLimitAfterCheckingTheLastSavedChange() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 3, change()));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenReturn("c".repeat(40));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 2);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.STOPPED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.ROUND_LIMIT);
        // Two saved changes and one suggestion that checks the last of them, whose change is not saved.
        verify(policyService, times(2)).saveAtUnchangedHead(eq(exercise), any(), eq(user));
        assertThat(loop.rounds()).hasSize(3);
        assertThat(loop.rounds().getLast().savedCommitHash()).isNull();
    }

    @Test
    void leavesASuggestionWithWarningsToTheReviewOfTheInstructorInsteadOfSavingIt() {
        SandboxPolicySuggestionDTO plain = suggestion(PolicySuggestionState.SUCCEEDED, 3, change());
        theSuggestionsAre(new SandboxPolicySuggestionDTO(plain.state(), plain.startedAt(), plain.baseCommitHash(), false, plain.builds(), false, List.of(), List.of(),
                plain.change(), List.of(), null, List.of(), List.of("de.example.SortingTest: The command \"bash\" starts a shell.")));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.STOPPED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.REVIEW_NEEDED);
        assertThat(saved()).isFalse();
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.savedCommitHash()).isNull());
    }

    @Test
    void stopsWhenTheTestsRepositoryChangedElsewhere() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user)))
                .thenThrow(new ConflictException("The tests repository changed", "sandbox", "sandboxSuggestionOutdated"));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.STOPPED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.REPOSITORY_CHANGED);
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.savedCommitHash()).isNull());
    }

    @Test
    void waitsForAnotherSaveOfTheExerciseInsteadOfFailing() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()), suggestion(PolicySuggestionState.SUCCEEDED, 0, null));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user)))
                .thenThrow(new ConflictException("An exercise save is running", "hyperionExerciseGeneration", "exerciseSaveRunning")).thenReturn("c".repeat(40));
        // The builds of the saved commit show no blocked access.
        when(inputService.solutionBlocksNothingAt(exercise, "c".repeat(40))).thenReturn(true);

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS);
        verify(policyService, times(2)).saveAtUnchangedHead(eq(exercise), any(), eq(user));
    }

    @Test
    void stopsWhenTheBuildsOfASavedChangeDoNotFinish() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenReturn("c".repeat(40));
        when(inputService.buildsRanFor(exercise, "c".repeat(40))).thenReturn(false);

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.STOPPED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.BUILDS_TIMED_OUT);
        assertThat(clock.elapsed()).isGreaterThan(SandboxPolicySuggestionLoopService.BUILDS_TIMEOUT);
        verify(suggestionService, times(1)).start(eq(exercise), eq(COURSE_ID), eq(3L), anyBoolean());
    }

    @Test
    void failsWithTheFailureOfASuggestion() {
        SandboxPolicySuggestionDTO failed = new SandboxPolicySuggestionDTO(PolicySuggestionState.FAILED, ZonedDateTime.now(clock), BASE_COMMIT, false, List.of(), false, List.of(),
                List.of(), null, List.of(), PolicySuggestionFailure.MODEL_FAILED, List.of(), List.of());
        theSuggestionsAre(failed);

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.FAILED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.SUGGESTION_FAILED);
        assertThat(loop.failure()).isEqualTo(PolicySuggestionFailure.MODEL_FAILED);
        verify(policyService, never()).saveAtUnchangedHead(any(), any(), any());
        // The language model did not answer, so the round asked it again before it gave up.
        verify(suggestionService, times(SandboxPolicySuggestionLoopService.MODEL_ATTEMPTS)).start(eq(exercise), eq(COURSE_ID), eq(3L), anyBoolean());
    }

    @Test
    void asksTheLanguageModelAgainAfterAWhileWhenItDidNotAnswer() {
        SandboxPolicySuggestionDTO unanswered = new SandboxPolicySuggestionDTO(PolicySuggestionState.FAILED, ZonedDateTime.now(clock), BASE_COMMIT, false, List.of(), false,
                List.of(), List.of(), null, List.of(), PolicySuggestionFailure.MODEL_FAILED, List.of(), List.of());
        theSuggestionsAre(unanswered, suggestion(PolicySuggestionState.SUCCEEDED, 0, null));
        ZonedDateTime before = ZonedDateTime.now(clock);

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS);
        verify(suggestionService, times(2)).start(eq(exercise), eq(COURSE_ID), eq(3L), anyBoolean());
        assertThat(ZonedDateTime.now(clock)).isAfterOrEqualTo(before.plus(SandboxPolicySuggestionLoopService.MODEL_RETRY_DELAY));
    }

    @Test
    void aLongWaitForAnotherSuggestionDoesNotShortenTheOwnSuggestion() {
        Duration wait = Duration.ofMinutes(18);
        ZonedDateTime begin = ZonedDateTime.now(clock);
        // An instructor's suggestion runs for 18 minutes; the own suggestion then also takes 18 minutes, within the limit of the suggestion service.
        // Stubbed without calling the mocks, whose answers of the set-up would count a start and read a suggestion.
        doAnswer(_ -> {
            if (ZonedDateTime.now(clock).isBefore(begin.plus(wait))) {
                throw new ConflictException("A suggestion is running", "sandbox", "sandboxSuggestionRunning");
            }
            started++;
            lastStart = ZonedDateTime.now(clock);
            lastBase = BASE_COMMIT;
            return suggestion(PolicySuggestionState.COLLECTING, 0, null);
        }).when(suggestionService).start(eq(exercise), eq(COURSE_ID), anyLong(), anyBoolean());
        doAnswer(_ -> Optional.ofNullable(lastStart)
                .map(start -> startedAt(
                        suggestion(ZonedDateTime.now(clock).isBefore(start.plus(wait)) ? PolicySuggestionState.ASKING_MODEL : PolicySuggestionState.SUCCEEDED, 0, null), start,
                        lastBase)))
                .when(suggestionService).find(exercise);

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS);
        assertThat(loop.failure()).isNull();
        assertThat(clock.elapsed()).isGreaterThanOrEqualTo(wait.multipliedBy(2));
    }

    @Test
    void doesNotAskAgainForAnAnswerThatTheChecksRefused() {
        theSuggestionsAre(new SandboxPolicySuggestionDTO(PolicySuggestionState.FAILED, ZonedDateTime.now(clock), BASE_COMMIT, false, List.of(), false, List.of(), List.of(), null,
                List.of(), PolicySuggestionFailure.INVALID_ANSWER, List.of(), List.of()));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.failure()).isEqualTo(PolicySuggestionFailure.INVALID_ANSWER);
        verify(suggestionService, times(1)).start(eq(exercise), eq(COURSE_ID), eq(3L), anyBoolean());
    }

    @Test
    void waitsForARunningSuggestionUntilItHasEnded() {
        theSuggestionsAre(suggestion(PolicySuggestionState.ASKING_MODEL, 0, null));
        // The suggestion ends while the application waits for it.
        whileWaiting = () -> suggestions.set(0, suggestion(PolicySuggestionState.SUCCEEDED, 0, null));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS);
    }

    @Test
    void stopsBeforeItsNextStepWhenTheInstructorAsksItTo() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()), suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenReturn("c".repeat(40));
        when(inputService.buildsRanFor(exercise, "c".repeat(40))).thenReturn(false);
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        // The instructor asks it to stop while it waits for the builds of the first saved change.
        whileWaiting = () -> service.stop(exercise, null);

        SandboxPolicySuggestionLoopDTO loop = service.start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.STOPPED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.STOPPED_BY_INSTRUCTOR);
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.savedCommitHash()).isEqualTo("c".repeat(40)));
        verify(suggestionService, times(1)).start(eq(exercise), eq(COURSE_ID), eq(3L), anyBoolean());
        verify(policyService, times(1)).saveAtUnchangedHead(eq(exercise), any(), eq(user));
    }

    @Test
    void endsWhenSomeonePushedWhileItWaitedForTheBuilds() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenReturn(SAVED);
        when(inputService.solutionBlocksNothingAt(exercise, SAVED)).thenReturn(true);
        // Another instructor pushed after the saved change was processed, while its builds ran, so its clean builds say nothing about the head.
        when(inputService.testsHeadCommit(exercise)).thenReturn(Optional.of(SAVED), Optional.of("d".repeat(40)));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.STOPPED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.REPOSITORY_CHANGED);
        assertThat(loop.rounds()).singleElement().satisfies(round -> {
            assertThat(round.savedCommitHash()).isEqualTo(SAVED);
            assertThat(round.buildsFinishedAt()).isNotNull();
        });
    }

    @Test
    void stopsWhenTheInstructorAskedItToWhileTheSuggestionRan() {
        theSuggestionsAre(suggestion(PolicySuggestionState.ASKING_MODEL, 0, null));
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        // The instructor asks it to stop, and the suggestion ends before the application reports again.
        whileWaiting = () -> {
            service.stop(exercise, null);
            suggestions.set(0, suggestion(PolicySuggestionState.SUCCEEDED, 1, null));
        };

        SandboxPolicySuggestionLoopDTO loop = service.start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.STOPPED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.STOPPED_BY_INSTRUCTOR);
    }

    @Test
    void doesNotAskTheLanguageModelAgainOnceTheInstructorAskedItToStop() {
        theSuggestionsAre(new SandboxPolicySuggestionDTO(PolicySuggestionState.FAILED, ZonedDateTime.now(clock), BASE_COMMIT, false, List.of(), false, List.of(), List.of(), null,
                List.of(), PolicySuggestionFailure.MODEL_FAILED, List.of(), List.of()));
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        // The request to stop arrives at the end of the wait before the next request, after the application last reported.
        int[] pauses = { 0 };
        service.useClockAndPause(clock, duration -> {
            pauses[0]++;
            clock.advance(pauses[0] == 1 ? Duration.ofSeconds(61) : Duration.ofSeconds(59));
            if (pauses[0] == 2) {
                service.stop(exercise, null);
            }
        });

        SandboxPolicySuggestionLoopDTO loop = service.start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.STOPPED_BY_INSTRUCTOR);
        verify(suggestionService, times(1)).start(eq(exercise), eq(COURSE_ID), eq(3L), anyBoolean());
    }

    @Test
    void savesNothingWhenTheInstructorAsksItToStopWhileItClaimsTheExercise() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        SandboxPolicySuggestionLoopService[] service = new SandboxPolicySuggestionLoopService[1];
        ProgrammingExerciseMutationGuardService releasingGuard = mock(ProgrammingExerciseMutationGuardService.class);
        when(releasingGuard.claimExternalMutation(EXERCISE_ID)).thenAnswer(_ -> {
            service[0].stop(exercise, null);
            return new MutationLease(() -> {
            }, false);
        });
        service[0] = new SandboxPolicySuggestionLoopService(suggestionService, policyService, inputService, releasingGuard, distributedDataProvider, jsonMapper, Runnable::run);
        service[0].useClockAndPause(clock, clock::advance);

        SandboxPolicySuggestionLoopDTO loop = service[0].start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.STOPPED_BY_INSTRUCTOR);
        verify(policyService, never()).saveAtUnchangedHead(any(), any(), any());
    }

    @Test
    void aBuildResultThatTheLookupFoundOnlyAfterTheDeadlineDoesNotCount() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenReturn(SAVED);
        // The lookup that starts right before the deadline takes until after it.
        when(inputService.buildsRanFor(exercise, SAVED)).thenAnswer(_ -> {
            boolean late = clock.elapsed().plus(SandboxPolicySuggestionLoopService.POLL_INTERVAL).compareTo(SandboxPolicySuggestionLoopService.BUILDS_TIMEOUT) > 0;
            if (late) {
                clock.advance(SandboxPolicySuggestionLoopService.POLL_INTERVAL.multipliedBy(2));
            }
            return late;
        });

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.BUILDS_TIMED_OUT);
    }

    @Test
    void aSaveThatTakesLongerThanTheLifetimeOfTheEntryDoesNotEndTheApplication() {
        // The map of the applications, whose entries expire after the lifetime unless the application renews them.
        DistributedMap<String, String> loops = spy(
                distributedDataProvider.<String, String>getExpiringMap("sandboxPolicySuggestionLoops", SandboxPolicySuggestionLoopService.TIME_TO_LIVE));
        distributedDataProvider = spy(distributedDataProvider);
        doReturn(loops).when(distributedDataProvider).getExpiringMap(eq("sandboxPolicySuggestionLoops"), any());
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()), suggestion(PolicySuggestionState.SUCCEEDED, 0, null));
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        // The save takes longer than the whole lifetime of an entry.
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenAnswer(_ -> {
            clock.advance(SandboxPolicySuggestionLoopService.TIME_TO_LIVE.plusHours(1));
            return SAVED;
        });

        SandboxPolicySuggestionLoopDTO loop = service.start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.FINISHED);
        // Every report after the save renewed the lifetime of the entry, so it lives on from then.
        ArgumentCaptor<Duration> renewed = ArgumentCaptor.forClass(Duration.class);
        verify(loops, atLeast(3)).refreshTimeToLive(eq(String.valueOf(EXERCISE_ID)), renewed.capture());
        assertThat(renewed.getAllValues()).containsOnly(SandboxPolicySuggestionLoopService.TIME_TO_LIVE);
    }

    @Test
    void aRunningApplicationOutlivesItsLongestAdmittedRun() {
        Duration longest = SandboxPolicySuggestionLoopService.LONGEST_ROUND.multipliedBy(SandboxPolicySuggestionLoopService.MAX_ROUNDS + 1L);
        assertThat(SandboxPolicySuggestionLoopService.TIME_TO_LIVE).isGreaterThan(longest);
        // A round that asks the model three times, each until its suggestion counts as interrupted, and waits for its builds as long as it may.
        assertThat(SandboxPolicySuggestionLoopService.LONGEST_ROUND).isGreaterThan(SandboxPolicySuggestionLoopService.SUGGESTION_TIMEOUT
                .multipliedBy(SandboxPolicySuggestionLoopService.MODEL_ATTEMPTS).plus(SandboxPolicySuggestionLoopService.BUILDS_TIMEOUT));
    }

    @Test
    void refusesASecondApplicationWhileOneRunsAndReportsOneThatStoppedReportingAsInterrupted() {
        SandboxPolicySuggestionLoopService service = service(queued::add);
        SandboxPolicySuggestionLoopDTO first = service.start(exercise, COURSE_ID, user, 3);
        assertThat(first.state()).isEqualTo(PolicySuggestionLoopState.RUNNING);
        assertThat(service.isRunning(exercise)).isTrue();

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> service.start(exercise, COURSE_ID, user, 3));

        // The worker never runs it, e.g. because its node stopped: it no longer counts as running, and another one may start.
        clock.advance(SandboxPolicySuggestionLoopService.INTERRUPTED_AFTER.plusMinutes(1));
        assertThat(service.find(exercise)).hasValueSatisfying(loop -> {
            assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.FAILED);
            assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.INTERRUPTED);
        });
        assertThat(service.isRunning(exercise)).isFalse();
        assertThat(service.start(exercise, COURSE_ID, user, 1).maxRounds()).isEqualTo(1);
    }

    @Test
    void aQueuedApplicationThatCountsAsInterruptedSavesNothingWhenItsWorkerStartsLate() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        SandboxPolicySuggestionLoopService service = service(queued::add);
        service.start(exercise, COURSE_ID, user, 3);
        clock.advance(SandboxPolicySuggestionLoopService.INTERRUPTED_AFTER.plusMinutes(1));
        assertThat(service.find(exercise)).hasValueSatisfying(loop -> assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.INTERRUPTED));

        // Both workers were busy for long; the queued application starts only now.
        queued.remove().run();

        verify(suggestionService, never()).start(any(), anyLong(), anyLong(), anyBoolean());
        verify(policyService, never()).saveAtUnchangedHead(any(), any(), any());
        assertThat(service.find(exercise)).hasValueSatisfying(loop -> assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.INTERRUPTED));
    }

    @Test
    void savesNothingOnceTheSolutionBuildShowsNoBlockedAccessWhateverTheSuggestionWouldChange() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 0, change()));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.FINISHED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS);
        verify(policyService, never()).saveAtUnchangedHead(any(), any(), any());
    }

    @Test
    void savesNothingWhenTheInstructorAsksItToStopWhileItWaitsForAnotherSave() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user)))
                .thenThrow(new ConflictException("An exercise save is running", "hyperionExerciseGeneration", "exerciseSaveRunning")).thenReturn("c".repeat(40));
        // The instructor asks it to stop while it waits for the other save; the lease is free again before its next report.
        whileWaiting = () -> service.stop(exercise, null);

        SandboxPolicySuggestionLoopDTO loop = service.start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.STOPPED_BY_INSTRUCTOR);
        verify(policyService, times(1)).saveAtUnchangedHead(eq(exercise), any(), eq(user));
    }

    @Test
    void endsWhenTheNextRoundIsNotMadeForTheSavedCommit() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()), suggestion(PolicySuggestionState.SUCCEEDED, 0, null));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenReturn(SAVED);
        // Someone pushed to the tests repository after the builds of the saved change, so the next suggestion is made for that push.
        doAnswer(_ -> Optional.of(startedAt(suggestions.get(Math.min(started, suggestions.size()) - 1), lastStart, started > 1 ? "d".repeat(40) : BASE_COMMIT)))
                .when(suggestionService).find(exercise);

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.REPOSITORY_CHANGED);
    }

    @Test
    void waitsForASuggestionThatAnInstructorStartedJustBefore() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 0, null));
        when(suggestionService.start(eq(exercise), eq(COURSE_ID), anyLong(), anyBoolean()))
                .thenThrow(new ConflictException("A policy suggestion for this exercise is already running.", "sandboxConfiguration", "sandboxSuggestionRunning")).thenAnswer(_ -> {
                    started++;
                    lastStart = ZonedDateTime.now(clock);
                    return suggestion(PolicySuggestionState.COLLECTING, 0, null);
                });

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS);
        verify(suggestionService, times(2)).start(eq(exercise), eq(COURSE_ID), eq(3L), anyBoolean());
    }

    @Test
    void recordsTheCommitOfItsChangeWhenAPushedChangeCannotBeCompleted() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenThrow(
                new InternalServerErrorAlertException("The sandbox change was saved, but the builds could not be started.", "sandboxConfiguration", "sandboxProcessingFailed"));
        // Another push moved the head after the change was pushed; the commit of the change is found by its fingerprint.
        when(inputService.testsHeadCommit(exercise)).thenReturn(Optional.of("d".repeat(40)));
        when(policyService.lookUpCommitOfChange(eq(exercise), any())).thenReturn(new SandboxPolicyService.ChangeLookup(SAVED, true));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.SAVE_FAILED);
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.savedCommitHash()).isEqualTo(SAVED));
        // The same request is sent again, which resumes the processing, before the application gives up.
        verify(policyService, times(SandboxPolicySuggestionLoopService.SAVE_ATTEMPTS)).saveAtUnchangedHead(eq(exercise), any(), eq(user));
        // The commit is looked up for the change that was sent, with the message that names the round.
        ArgumentCaptor<SandboxPolicyChangeDTO> looked = ArgumentCaptor.forClass(SandboxPolicyChangeDTO.class);
        verify(policyService).lookUpCommitOfChange(eq(exercise), looked.capture());
        assertThat(looked.getValue().commitMessage()).contains("automatic round 1 of 3");
    }

    @Test
    void recordsTheCommitOfItsChangeWhenAFailedPushStillReachedTheRepository() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        // The push reaches the repository, but its acknowledgement and the read that would confirm it fail, so the save reports a failed push.
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user)))
                .thenThrow(new InternalServerErrorAlertException("Could not push the sandbox change to the tests repository.", "sandboxConfiguration", "sandboxPushFailed"));
        when(inputService.testsHeadCommit(exercise)).thenReturn(Optional.of("d".repeat(40)));
        when(policyService.lookUpCommitOfChange(eq(exercise), any())).thenReturn(new SandboxPolicyService.ChangeLookup(SAVED, true));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.SAVE_FAILED);
        // A commit carries the change, so the round names it, and the same request is sent again, which would resume it.
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.savedCommitHash()).isEqualTo(SAVED));
        verify(policyService, times(SandboxPolicySuggestionLoopService.SAVE_ATTEMPTS)).saveAtUnchangedHead(eq(exercise), any(), eq(user));
    }

    @Test
    void keepsTheSaveOfAFailedPushOpenWhileTheRepositoryCannotBeRead() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        // The push may have reached the repository, but the repository can be read neither to confirm it nor to find its commit.
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user)))
                .thenThrow(new InternalServerErrorAlertException("Could not push the sandbox change to the tests repository.", "sandboxConfiguration", "sandboxPushFailed"));
        when(policyService.lookUpCommitOfChange(eq(exercise), any())).thenReturn(new SandboxPolicyService.ChangeLookup(null, false));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        // The same change is sent again while its status is unknown, and the round says that it may be saved rather than that it was not.
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.SAVE_FAILED);
        verify(policyService, times(SandboxPolicySuggestionLoopService.SAVE_ATTEMPTS)).saveAtUnchangedHead(eq(exercise), any(), eq(user));
        assertThat(loop.rounds()).singleElement().satisfies(round -> {
            assertThat(round.savedCommitHash()).isNull();
            assertThat(round.saveUnconfirmed()).isTrue();
        });
    }

    @Test
    void replaysTheSkippedTestCaseDiscoveryAfterEachSaveAlsoAfterARetryOfAProcessedChange() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        // The first attempt starts the builds but cannot read its commit; the retry finds the change processed and takes no boundary of its own.
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user)))
                .thenThrow(new InternalServerErrorAlertException("The sandbox change was saved, but it could not be read.", "sandboxConfiguration", "sandboxPolicySavedButNotRead"))
                .thenReturn(SAVED);
        when(inputService.solutionBlocksNothingAt(exercise, SAVED)).thenReturn(true);
        // A build result that arrives while the application holds the exercise skips its discovery, which runs once the lease is released.
        List<Runnable> afterRelease = new ArrayList<>();
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        doAnswer(invocation -> afterRelease.add(invocation.getArgument(1))).when(mutationGuard).afterExternalMutation(eq(EXERCISE_ID), any());
        leaseRelease = () -> {
            List<Runnable> actions = List.copyOf(afterRelease);
            afterRelease.clear();
            actions.forEach(Runnable::run);
        };

        service.start(exercise, COURSE_ID, user, 3);

        // Each lease, also the one of the retry, replays the skipped discovery once it is released.
        InOrder order = inOrder(policyService);
        order.verify(policyService).saveAtUnchangedHead(eq(exercise), any(), eq(user));
        order.verify(policyService).replaySkippedTestCaseDiscovery(exercise);
        order.verify(policyService).saveAtUnchangedHead(eq(exercise), any(), eq(user));
        order.verify(policyService).replaySkippedTestCaseDiscovery(exercise);
    }

    @Test
    void savesNothingOnceTheCourseEndedWhileItWaited() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        // The exercise the application was started with still has an open course, but its end date was moved into the past since.
        when(inputService.courseEnded(exercise)).thenReturn(true);

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.SAVE_FAILED);
        verify(policyService, never()).saveAtUnchangedHead(any(), any(), any());
    }

    @Test
    void savesTheExerciseAsItIsStoredNowOnceTheCourseWasExtendedWhileItWaited() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        // The course of the exercise the application was started with has ended since, but its end date was moved into the future meanwhile.
        ProgrammingExercise extended = mock(ProgrammingExercise.class);
        when(extended.getId()).thenReturn(EXERCISE_ID);
        when(inputService.current(exercise)).thenReturn(extended);
        when(inputService.courseEnded(exercise)).thenReturn(true);
        when(policyService.saveAtUnchangedHead(eq(extended), any(), eq(user))).thenReturn(SAVED);
        when(inputService.solutionBlocksNothingAt(exercise, SAVED)).thenReturn(true);

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        // The save checks the date of the course it is given, so it is given the exercise with the extended course.
        verify(policyService).saveAtUnchangedHead(eq(extended), any(), eq(user));
        verify(policyService, never()).saveAtUnchangedHead(eq(exercise), any(), any());
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS);
    }

    @Test
    void endsAsStoppedWhenTheInstructorStopsItWhileItReadsTheBuildsOfItsLastSave() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenReturn(SAVED);
        // The instructor stops the application while it reads whether the builds of the saved commit still block an access, which they no longer do.
        when(inputService.solutionBlocksNothingAt(exercise, SAVED)).thenAnswer(_ -> {
            assertThat(service.stop(exercise, null)).hasValueSatisfying(running -> assertThat(running.stopRequested()).isTrue());
            return true;
        });

        SandboxPolicySuggestionLoopDTO loop = service.start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.STOPPED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.STOPPED_BY_INSTRUCTOR);
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.savedCommitHash()).isEqualTo(SAVED));
    }

    @Test
    void keepsTheCommitThatTheRecoveryOfAFailedPushFoundWhenItIsStoppedBeforeTheRetry() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user)))
                .thenThrow(new InternalServerErrorAlertException("Could not push the sandbox change to the tests repository.", "sandboxConfiguration", "sandboxPushFailed"));
        // The recovery finds the commit of the change; afterwards the repository cannot be read any more.
        when(policyService.lookUpCommitOfChange(eq(exercise), any())).thenReturn(new SandboxPolicyService.ChangeLookup(SAVED, true),
                new SandboxPolicyService.ChangeLookup(null, false));
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        // The instructor asks it to stop while it waits for the retry.
        whileWaiting = () -> service.stop(exercise, null);

        SandboxPolicySuggestionLoopDTO loop = service.start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.STOPPED_BY_INSTRUCTOR);
        // The commit the recovery found is named rather than lost to the lookup that failed.
        assertThat(loop.rounds()).singleElement().satisfies(round -> {
            assertThat(round.savedCommitHash()).isEqualTo(SAVED);
            assertThat(round.saveUnconfirmed()).isFalse();
        });
        verify(policyService, times(1)).saveAtUnchangedHead(eq(exercise), any(), eq(user));
    }

    @Test
    void doesNotRetryAFailedPushThatNoCommitCarries() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user)))
                .thenThrow(new InternalServerErrorAlertException("Could not push the sandbox change to the tests repository.", "sandboxConfiguration", "sandboxPushFailed"));
        when(policyService.lookUpCommitOfChange(eq(exercise), any())).thenReturn(new SandboxPolicyService.ChangeLookup(null, true));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.SAVE_FAILED);
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.savedCommitHash()).isNull());
        verify(policyService, times(1)).saveAtUnchangedHead(eq(exercise), any(), eq(user));
    }

    @Test
    void namesNoCommitWhenTheCommitOfAPushedChangeCannotBeFound() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenThrow(
                new InternalServerErrorAlertException("The sandbox change was saved, but the builds could not be started.", "sandboxConfiguration", "sandboxProcessingFailed"));
        // The head belongs to another push, and no commit carries the fingerprint of the change.
        when(inputService.testsHeadCommit(exercise)).thenReturn(Optional.of("d".repeat(40)));
        when(policyService.lookUpCommitOfChange(eq(exercise), any())).thenReturn(new SandboxPolicyService.ChangeLookup(null, true));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.SAVE_FAILED);
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.savedCommitHash()).isNull());
    }

    @Test
    void recordsThePushedCommitWhenTheRetryOfAPushedChangeIsRefused() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        // The first attempt pushes the change, but its processing fails; another instructor then changes a policy, so the retry is refused.
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenThrow(
                new InternalServerErrorAlertException("The sandbox change was saved, but the builds could not be started.", "sandboxConfiguration", "sandboxProcessingFailed"))
                .thenThrow(new ConflictException("A policy changed", "sandbox", "sandboxPolicyChanged"));
        when(inputService.testsHeadCommit(exercise)).thenReturn(Optional.of("d".repeat(40)));
        when(policyService.lookUpCommitOfChange(eq(exercise), any())).thenReturn(new SandboxPolicyService.ChangeLookup(SAVED, true));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.REPOSITORY_CHANGED);
        // The change is in the tests repository, so the round names its commit rather than showing it as unsaved.
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.savedCommitHash()).isEqualTo(SAVED));
        verify(policyService, times(2)).saveAtUnchangedHead(eq(exercise), any(), eq(user));
    }

    @Test
    void recordsThePushedCommitWhenTheInstructorStopsItWhileItResumesASave() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        // The first attempt pushes the change, but its processing fails; the instructor asks it to stop before the next attempt resumes it.
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenThrow(
                new InternalServerErrorAlertException("The sandbox change was saved, but the builds could not be started.", "sandboxConfiguration", "sandboxProcessingFailed"));
        when(inputService.testsHeadCommit(exercise)).thenReturn(Optional.of(SAVED));
        when(policyService.lookUpCommitOfChange(eq(exercise), any())).thenReturn(new SandboxPolicyService.ChangeLookup(SAVED, true));
        whileWaiting = () -> service.stop(exercise, null);

        SandboxPolicySuggestionLoopDTO loop = service.start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.STOPPED_BY_INSTRUCTOR);
        // The change is in the tests repository, so the round names its commit rather than showing it as unsaved.
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.savedCommitHash()).isEqualTo(SAVED));
        verify(policyService, times(1)).saveAtUnchangedHead(eq(exercise), any(), eq(user));
    }

    @Test
    void recordsThePushedCommitWhenItIsInterruptedWhileItWaitsToResumeASave() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        // The first attempt pushes the change, but its processing fails; the application is interrupted while it waits for the next attempt.
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenThrow(
                new InternalServerErrorAlertException("The sandbox change was saved, but the builds could not be started.", "sandboxConfiguration", "sandboxProcessingFailed"));
        when(policyService.lookUpCommitOfChange(eq(exercise), any())).thenReturn(new SandboxPolicyService.ChangeLookup(SAVED, true));
        service.useClockAndPause(clock, _ -> {
            throw new InterruptedException("The server shuts down");
        });

        SandboxPolicySuggestionLoopDTO loop;
        try {
            loop = service.start(exercise, COURSE_ID, user, 3);
        }
        finally {
            // The application keeps the interruption for the thread that ran it, which is the one of this test.
            Thread.interrupted();
        }

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.INTERRUPTED);
        // The change is in the tests repository, so the round names its commit rather than showing it as unsaved.
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.savedCommitHash()).isEqualTo(SAVED));
    }

    @Test
    void endsWhenAResumedSaveFindsThatTheRepositoryMovedOn() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        // The first attempt pushes the change, but its processing fails; the second one resumes it after another push moved the head.
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenThrow(
                new InternalServerErrorAlertException("The sandbox change was saved, but the builds could not be started.", "sandboxConfiguration", "sandboxProcessingFailed"))
                .thenReturn(SAVED);
        when(inputService.testsHeadCommit(exercise)).thenReturn(Optional.of("d".repeat(40)));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.STOPPED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.REPOSITORY_CHANGED);
        assertThat(loop.rounds()).singleElement().satisfies(round -> {
            assertThat(round.savedCommitHash()).isEqualTo(SAVED);
            assertThat(round.buildsFinishedAt()).isNull();
        });
        // It does not wait for builds that the resumed processing did not start.
        verify(inputService, never()).buildsRanFor(eq(exercise), any());
    }

    @Test
    void endsWhenTheFirstSaveFindsThatTheRepositoryMovedOn() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        // The save succeeds at once, but another push moved the head before its processing ran, which then skipped the saved commit.
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenReturn(SAVED);
        when(inputService.testsHeadCommit(exercise)).thenReturn(Optional.of("d".repeat(40)));

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.STOPPED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.REPOSITORY_CHANGED);
        assertThat(loop.rounds()).singleElement().satisfies(round -> {
            assertThat(round.savedCommitHash()).isEqualTo(SAVED);
            assertThat(round.buildsFinishedAt()).isNull();
        });
        // It does not wait for builds that the processing did not start.
        verify(inputService, never()).buildsRanFor(eq(exercise), any());
    }

    @Test
    void waitsForTheBuildsWhenAResumedSaveFindsItsCommitAtTheHead() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 1, change()));
        when(policyService.saveAtUnchangedHead(eq(exercise), any(), eq(user))).thenThrow(
                new InternalServerErrorAlertException("The sandbox change was saved, but the builds could not be started.", "sandboxConfiguration", "sandboxProcessingFailed"))
                .thenReturn(SAVED);
        when(inputService.testsHeadCommit(exercise)).thenReturn(Optional.of(SAVED));
        when(inputService.solutionBlocksNothingAt(exercise, SAVED)).thenReturn(true);

        SandboxPolicySuggestionLoopDTO loop = service(Runnable::run).start(exercise, COURSE_ID, user, 3);

        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS);
        assertThat(loop.rounds()).singleElement().satisfies(round -> assertThat(round.buildsFinishedAt()).isNotNull());
        verify(inputService).buildsRanFor(exercise, SAVED);
    }

    @Test
    void doesNotStopAnotherApplicationThanTheOneTheInstructorSaw() {
        SandboxPolicySuggestionLoopService service = service(queued::add);
        SandboxPolicySuggestionLoopDTO running = service.start(exercise, COURSE_ID, user, 3);

        assertThat(service.stop(exercise, running.startedAt().minusMinutes(5))).hasValueSatisfying(loop -> assertThat(loop.stopRequested()).isFalse());
        assertThat(service.stop(exercise, running.startedAt())).hasValueSatisfying(loop -> assertThat(loop.stopRequested()).isTrue());
    }

    @Test
    void aStartThatFindsNoFreeWorkerPutsTheEndedApplicationBack() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 0, null));
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        SandboxPolicySuggestionLoopDTO ended = service.start(exercise, COURSE_ID, user, 3);
        SandboxPolicySuggestionLoopService busy = service(_ -> {
            throw new TaskRejectedException("The queue is full");
        });

        assertThatExceptionOfType(ServiceUnavailableAlertException.class).isThrownBy(() -> busy.start(exercise, COURSE_ID, user, 3));

        assertThat(busy.find(exercise)).contains(ended);
    }

    @Test
    void aStartThatFindsNoFreeWorkerGivesBackItsSlotAlsoAfterARequestToStopChangedIt() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 0, null));
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        SandboxPolicySuggestionLoopDTO ended = service.start(exercise, COURSE_ID, user, 3);
        SandboxPolicySuggestionLoopService[] busy = new SandboxPolicySuggestionLoopService[1];
        // The instructor asks the new application to stop before the executor refuses it, which changes its stored state.
        busy[0] = service(_ -> {
            assertThat(busy[0].stop(exercise, null)).hasValueSatisfying(loop -> assertThat(loop.stopRequested()).isTrue());
            throw new TaskRejectedException("The queue is full");
        });

        assertThatExceptionOfType(ServiceUnavailableAlertException.class).isThrownBy(() -> busy[0].start(exercise, COURSE_ID, user, 3));

        // No worker ends the refused application, so it does not keep the slot; the application before it is back.
        assertThat(busy[0].find(exercise)).contains(ended);
        assertThat(busy[0].isRunning(exercise)).isFalse();
    }

    @Test
    void twoStartsThatFindNoFreeWorkerKeepTheEndedApplicationAlsoIfTheyInterleave() throws Exception {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 0, null));
        SandboxPolicySuggestionLoopDTO ended = service(Runnable::run).start(exercise, COURSE_ID, user, 3);
        DistributedMap<String, String> loops = spy(
                distributedDataProvider.<String, String>getExpiringMap("sandboxPolicySuggestionLoops", SandboxPolicySuggestionLoopService.TIME_TO_LIVE));
        distributedDataProvider = spy(distributedDataProvider);
        doReturn(loops).when(distributedDataProvider).getExpiringMap(eq("sandboxPolicySuggestionLoops"), any());
        CountDownLatch firstChangesTheSlot = new CountDownLatch(1);
        CountDownLatch secondClaimed = new CountDownLatch(1);
        CountDownLatch firstEnded = new CountDownLatch(1);
        SandboxPolicySuggestionLoopService first = service(_ -> {
            throw new TaskRejectedException("The queue is full");
        });
        // The second start takes the slot and then waits for a worker until the first start has ended, which the executor then refuses.
        SandboxPolicySuggestionLoopService second = service(_ -> {
            secondClaimed.countDown();
            awaitLatch(firstEnded);
            throw new TaskRejectedException("The queue is full");
        });
        Thread[] firstThread = new Thread[1];
        // The first start pauses where it changes the slot of the ended application, until the second start has taken the slot, or for a while if the second
        // start waits for the lock under which slots are taken.
        Answer<Object> pauseFirst = invocation -> {
            if (Thread.currentThread() != firstThread[0] || firstChangesTheSlot.getCount() == 0) {
                return invocation.callRealMethod();
            }
            boolean removal = "remove".equals(invocation.getMethod().getName());
            Object changed = removal ? invocation.callRealMethod() : null;
            firstChangesTheSlot.countDown();
            secondClaimed.await(1, TimeUnit.SECONDS);
            return removal ? changed : invocation.callRealMethod();
        };
        doAnswer(pauseFirst).when(loops).remove(eq(String.valueOf(EXERCISE_ID)), any());
        doAnswer(pauseFirst).when(loops).replace(eq(String.valueOf(EXERCISE_ID)), any(), any());
        AtomicReference<Throwable> firstFailure = new AtomicReference<>();
        // The reference is set before the thread starts, so that its first step already finds it.
        firstThread[0] = Thread.ofPlatform().unstarted(() -> {
            try {
                first.start(exercise, COURSE_ID, user, 3);
            }
            catch (RuntimeException e) {
                firstFailure.set(e);
            }
            finally {
                firstEnded.countDown();
            }
        });
        firstThread[0].start();
        assertThat(firstChangesTheSlot.await(10, TimeUnit.SECONDS)).isTrue();

        assertThatExceptionOfType(RuntimeException.class).isThrownBy(() -> second.start(exercise, COURSE_ID, user, 3));
        firstThread[0].join(Duration.ofSeconds(10));

        // Neither start got a worker, so the rounds and saved commits of the ended application stay.
        assertThat(firstFailure.get()).isNotNull();
        assertThat(first.find(exercise)).contains(ended);
    }

    @Test
    void aStartThatTakesTheSlotWhileARefusedStartGivesItBackKeepsTheEndedApplication() throws Exception {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 0, null));
        SandboxPolicySuggestionLoopDTO ended = service(Runnable::run).start(exercise, COURSE_ID, user, 3);
        DistributedMap<String, String> loops = spy(
                distributedDataProvider.<String, String>getExpiringMap("sandboxPolicySuggestionLoops", SandboxPolicySuggestionLoopService.TIME_TO_LIVE));
        distributedDataProvider = spy(distributedDataProvider);
        doReturn(loops).when(distributedDataProvider).getExpiringMap(eq("sandboxPolicySuggestionLoops"), any());
        CountDownLatch firstGivesBack = new CountDownLatch(1);
        CountDownLatch secondReady = new CountDownLatch(1);
        CountDownLatch firstEnded = new CountDownLatch(1);
        SandboxPolicySuggestionLoopService first = service(_ -> {
            throw new TaskRejectedException("The queue is full");
        });
        // The second start, if it takes the slot, waits for a worker until the first start has ended, which the executor then refuses.
        SandboxPolicySuggestionLoopService second = service(_ -> {
            secondReady.countDown();
            awaitLatch(firstEnded);
            throw new TaskRejectedException("The queue is full");
        });
        Thread[] firstThread = new Thread[1];
        int[] firstReplacements = { 0 };
        // The first start pauses while it gives the slot back, after it took the slot by its first replacement, until the second start has tried to take it, or
        // for a while if the second start waits for the lock under which slots are taken.
        Answer<Object> pauseFirst = invocation -> {
            boolean removal = "remove".equals(invocation.getMethod().getName());
            boolean givingBack = Thread.currentThread() == firstThread[0] && firstGivesBack.getCount() > 0 && (removal || ++firstReplacements[0] > 1);
            if (!givingBack) {
                return invocation.callRealMethod();
            }
            Object changed = removal ? invocation.callRealMethod() : null;
            firstGivesBack.countDown();
            secondReady.await(1, TimeUnit.SECONDS);
            return removal ? changed : invocation.callRealMethod();
        };
        doAnswer(pauseFirst).when(loops).remove(eq(String.valueOf(EXERCISE_ID)), any());
        doAnswer(pauseFirst).when(loops).replace(eq(String.valueOf(EXERCISE_ID)), any(), any());
        // The reference is set before the thread starts, so that its first step already finds it.
        firstThread[0] = Thread.ofPlatform().unstarted(() -> {
            try {
                first.start(exercise, COURSE_ID, user, 3);
            }
            catch (RuntimeException e) {
                // Refused, as expected.
            }
            finally {
                firstEnded.countDown();
            }
        });
        firstThread[0].start();
        assertThat(firstGivesBack.await(10, TimeUnit.SECONDS)).isTrue();
        Thread secondThread = Thread.ofPlatform().start(() -> {
            try {
                second.start(exercise, COURSE_ID, user, 3);
            }
            catch (RuntimeException e) {
                // Refused, either because the slot was taken or because no worker was free.
            }
            finally {
                secondReady.countDown();
            }
        });
        firstThread[0].join(Duration.ofSeconds(10));
        secondThread.join(Duration.ofSeconds(10));

        // Neither start got a worker, so the rounds and saved commits of the ended application stay.
        assertThat(first.find(exercise)).contains(ended);
    }

    @Test
    void anAdmittedStartDoesNotKeepTheExpiryOfTheEndedApplicationItReplaces() throws Exception {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 0, null));
        service(Runnable::run).start(exercise, COURSE_ID, user, 3);
        // The ended application has almost no time left, less than the worker of the next start needs to store its state for the first time.
        DistributedMap<String, String> loops = distributedDataProvider.getExpiringMap("sandboxPolicySuggestionLoops", SandboxPolicySuggestionLoopService.TIME_TO_LIVE);
        String key = String.valueOf(EXERCISE_ID);
        loops.put(key, loops.get(key), Duration.ofMillis(300));
        SandboxPolicySuggestionLoopService service = service(queued::add);

        service.start(exercise, COURSE_ID, user, 3);
        Thread.sleep(700);

        // The queued application still has its slot when its worker starts.
        assertThat(service.find(exercise)).hasValueSatisfying(loop -> assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.RUNNING));
    }

    @Test
    void aStartThatTakesTheSlotWhileARefusedStartGivesItBackKeepsItsOwnLifetime() throws Exception {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 0, null));
        service(Runnable::run).start(exercise, COURSE_ID, user, 3);
        // The ended application has almost no time left, which the refused start puts back for it.
        clock.advance(SandboxPolicySuggestionLoopService.TIME_TO_LIVE.minusMillis(300));
        DistributedMap<String, String> loops = spy(
                distributedDataProvider.<String, String>getExpiringMap("sandboxPolicySuggestionLoops", SandboxPolicySuggestionLoopService.TIME_TO_LIVE));
        distributedDataProvider = spy(distributedDataProvider);
        doReturn(loops).when(distributedDataProvider).getExpiringMap(eq("sandboxPolicySuggestionLoops"), any());
        CountDownLatch firstRestored = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        SandboxPolicySuggestionLoopService first = service(_ -> {
            throw new TaskRejectedException("The queue is full");
        });
        SandboxPolicySuggestionLoopService second = service(queued::add);
        Thread[] firstThread = new Thread[1];
        int[] firstRefreshes = { 0 };
        // The first start pauses after it put the ended application back, before it sets that application's lifetime, until the second start is done or has
        // waited a while for the slot.
        doAnswer(invocation -> {
            if (Thread.currentThread() == firstThread[0] && ++firstRefreshes[0] == 2) {
                firstRestored.countDown();
                secondStarted.await(1, TimeUnit.SECONDS);
            }
            return invocation.callRealMethod();
        }).when(loops).refreshTimeToLive(eq(String.valueOf(EXERCISE_ID)), any());
        // The reference is set before the thread starts, so that its first step already finds it.
        firstThread[0] = Thread.ofPlatform().unstarted(() -> {
            try {
                first.start(exercise, COURSE_ID, user, 3);
            }
            catch (RuntimeException e) {
                // Refused, as expected.
            }
        });
        firstThread[0].start();
        assertThat(firstRestored.await(10, TimeUnit.SECONDS)).isTrue();
        Thread secondThread = Thread.ofPlatform().start(() -> {
            try {
                second.start(exercise, COURSE_ID, user, 3);
            }
            finally {
                secondStarted.countDown();
            }
        });
        firstThread[0].join(Duration.ofSeconds(10));
        secondThread.join(Duration.ofSeconds(10));
        Thread.sleep(700);

        // The queued application still has its slot when its worker starts.
        assertThat(second.find(exercise)).hasValueSatisfying(loop -> assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.RUNNING));
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Test
    void savesAtLeastOneAndAtMostFiveChanges() {
        SandboxPolicySuggestionLoopService service = service(queued::add);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> service.start(exercise, COURSE_ID, user, 0));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> service.start(exercise, COURSE_ID, user, SandboxPolicySuggestionLoopService.MAX_ROUNDS + 1));
        assertThat(service.find(exercise)).isEmpty();
    }

    @Test
    void doesNotStopAnApplicationThatHasEnded() {
        theSuggestionsAre(suggestion(PolicySuggestionState.SUCCEEDED, 0, null));
        SandboxPolicySuggestionLoopService service = service(Runnable::run);
        service.start(exercise, COURSE_ID, user, 3);

        assertThat(service.stop(exercise, null)).hasValueSatisfying(loop -> {
            assertThat(loop.stopRequested()).isFalse();
            assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS);
        });
    }

    /** A clock that a test moves forward, as the pauses of the application do. */
    private static final class MutableClock extends Clock {

        private final Instant start;

        // A report thread reads it while the thread of a save advances it.
        private volatile Instant now;

        private MutableClock(Instant start) {
            this.start = start;
            this.now = start;
        }

        private void advance(Duration duration) {
            now = now.plus(duration);
        }

        private Duration elapsed() {
            return Duration.between(start, now);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
