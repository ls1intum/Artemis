package de.tum.cit.aet.artemis.localci.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.assessment.service.FeedbackMessageService;
import de.tum.cit.aet.artemis.buildagent.dto.BuildResult;
import de.tum.cit.aet.artemis.buildagent.dto.LocalCIJobDTO;
import de.tum.cit.aet.artemis.buildagent.dto.LocalCITestJobDTO;
import de.tum.cit.aet.artemis.communication.service.WebsocketMessagingService;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.hyperion.api.HyperionExerciseMutationApi;
import de.tum.cit.aet.artemis.hyperion.api.dtos.ExerciseSaveReleasedEvent;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.GenerationLiveSaveService;
import de.tum.cit.aet.artemis.localci.service.ProgrammingExerciseFeedbackCreationService.MergedBuildRun;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCaseType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.StaticCodeAnalysisCategoryRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseTaskService;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestCaseTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;

class ProgrammingExerciseResultRevisionTest {

    private final ProgrammingExerciseTestRepository exercises = mock(ProgrammingExerciseTestRepository.class);

    private final ProgrammingExerciseBuildConfigRepository configs = mock(ProgrammingExerciseBuildConfigRepository.class);

    private final ProgrammingExerciseTestCaseTestRepository cases = mock(ProgrammingExerciseTestCaseTestRepository.class);

    private final ProgrammingExerciseTaskService tasks = mock(ProgrammingExerciseTaskService.class);

    private final GitService git = mock(GitService.class);

    private final LocalVCRepositoryUri solutionUri = mock(LocalVCRepositoryUri.class);

    private final LocalVCRepositoryUri testsUri = mock(LocalVCRepositoryUri.class);

    private final GenerationLiveSaveService saves = new GenerationLiveSaveService(new LocalDataProviderService(), true);

    private final AtomicReference<String> solutionHead = new AtomicReference<>("generated-solution");

    private final AtomicReference<String> testsHead = new AtomicReference<>("generated-tests");

    private ProgrammingExerciseFeedbackCreationService service;

    private final LocalDataProviderService dataProvider = new LocalDataProviderService();

    private ProgrammingExercise current;

    private ProgrammingExercise stale;

    private ProgrammingExerciseTestCase generated;

    private ProgrammingExerciseTestCase old;

    @BeforeEach
    void setUp() {
        current = mock(ProgrammingExercise.class);
        stale = new ProgrammingExercise();
        stale.setId(1L);
        stale.setProgrammingLanguage(ProgrammingLanguage.JAVA);
        stale.setProblemStatement("stale instructions");
        when(current.getId()).thenReturn(1L);
        when(current.getProgrammingLanguage()).thenReturn(ProgrammingLanguage.JAVA);
        when(current.getProblemStatement()).thenReturn("Instructor's latest instructions");
        when(current.getRepositoryURI(RepositoryType.SOLUTION)).thenReturn(solutionUri);
        when(current.getRepositoryURI(RepositoryType.TESTS)).thenReturn(testsUri);
        when(exercises.findByIdWithTemplateAndSolutionParticipationElseThrow(1L)).thenReturn(current);
        ProgrammingExerciseBuildConfig config = new ProgrammingExerciseBuildConfig();
        config.setBranch("main");
        when(configs.getProgrammingExerciseBuildConfigElseThrow(1L)).thenReturn(config);
        when(git.getLastCommitHash(solutionUri, "main")).thenAnswer(_ -> solutionHead.get());
        when(git.getLastCommitHash(testsUri, "main")).thenAnswer(_ -> testsHead.get());
        generated = new ProgrammingExerciseTestCase().testName("generatedTest").active(true).visibility(Visibility.ALWAYS).weight(3.0).exercise(current);
        generated.setId(1L);
        old = new ProgrammingExerciseTestCase().testName("oldTest").active(false).visibility(Visibility.ALWAYS).weight(1.0).exercise(current);
        old.setId(2L);
        when(cases.findByExerciseId(1L)).thenReturn(Set.of(generated, old));
        doAnswer(call -> {
            Set<ProgrammingExerciseTestCase> savedCases = call.getArgument(0);
            for (ProgrammingExerciseTestCase saved : savedCases) {
                if (generated.getId().equals(saved.getId())) {
                    generated.setActive(saved.isActive());
                }
                if (old.getId().equals(saved.getId())) {
                    old.setActive(saved.isActive());
                }
            }
            return List.of();
        }).when(cases).saveAll(any());
        service = new ProgrammingExerciseFeedbackCreationService(cases, mock(WebsocketMessagingService.class), tasks, exercises, mock(StaticCodeAnalysisCategoryRepository.class),
                mock(FeedbackMessageService.class), Optional.of(new HyperionExerciseMutationApi(saves)), git, configs, dataProvider, "main");
    }

    private BuildResult result(String solution, String tests, String test) {
        var jobs = test == null ? List.<LocalCIJobDTO>of() : List.of(new LocalCIJobDTO(List.of(), List.of(new LocalCITestJobDTO(test, List.of()))));
        return new BuildResult("main", solution, tests, false, null, jobs, List.of(), List.of(), false, 0);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void delayedOldSolutionResultCannotReplaceSavedOrUndoneSuite(boolean undo) {
        if (undo) {
            solutionHead.set("restored-solution");
            testsHead.set("restored-tests");
        }
        service.extractTestCasesFromResultAndBroadcastUpdates(result("old-solution", "old-tests", "oldTest"), stale);
        service.extractTestCasesFromResultAndBroadcastUpdates(result("old-solution", testsHead.get(), null), stale);
        assertThat(generated.isActive()).isTrue();
        assertThat(old.isActive()).isFalse();
        assertThat(generated.getWeight()).isEqualTo(3.0);
        verifyNoInteractions(tasks);
        verify(cases, never()).saveAll(any());
        verify(exercises, never()).save(any());
    }

    @org.junit.jupiter.api.Test
    void ordinaryWriterDefersCanonicalDiscoveryButNextCurrentBuildReconciles() {
        try (var writer = saves.reserveWrite(1L)) {
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
            assertThat(generated.isActive()).isTrue();
            assertThat(old.isActive()).isFalse();
            verifyNoInteractions(tasks);
            writer.verify();
        }
        service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
        verify(exercises).save(same(current));
    }

    @org.junit.jupiter.api.Test
    void discoverySkippedWhileAWriterHeldTheBoundaryIsReplayedAfterItsRelease() {
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        try (var writer = saves.reserveWrite(1L)) {
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
            assertThat(old.isActive()).isFalse();
            writer.verify();
        }

        // No further build of the current heads follows, e.g. because the writer's push was rejected; its release replays the discovery.
        service.replaySkippedTestCaseDiscovery(1L);
        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
        verify(exercises).save(same(current));

        // The result is replayed only once.
        service.replaySkippedTestCaseDiscovery(1L);
        verify(cases, times(1)).saveAll(any());
    }

    @org.junit.jupiter.api.Test
    void aFailedResultKeptWhileTheSaveWaitedIsNotReplayedOverTheSuiteTheSaveAccepted() {
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        try (var writer = saves.reserveWrite(1L)) {
            saves.expectTestCaseSynchronization(1L, solutionHead.get(), testsHead.get());
            // A failed build of the saved revisions is kept, as the save waits for a successful one, which then synchronizes the suite.
            var failed = new BuildResult("main", solutionHead.get(), testsHead.get(), false, ZonedDateTime.now().minusMinutes(1),
                    result(solutionHead.get(), testsHead.get(), "generatedTest").jobs(), List.of(), List.of(), false, 1);
            service.extractTestCasesFromResultAndBroadcastUpdates(failed, stale);
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
            assertThat(saves.testCaseSynchronizationCompleted(1L, solutionHead.get(), testsHead.get())).isTrue();
            writer.verify();
        }

        // The release replays nothing, so the suite of the successful build stays.
        service.replaySkippedTestCaseDiscovery(1L);

        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
        verify(cases, times(1)).saveAll(any());
    }

    @org.junit.jupiter.api.Test
    void aReplayedResultThatRanBeforeTheAcceptedOneDiscoversNothing() {
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
        // A failed result that ran before was kept anyway, e.g. by a node that read the acceptance before it was recorded and kept the result afterwards.
        var failed = new BuildResult("main", solutionHead.get(), testsHead.get(), false, ZonedDateTime.now().minusMinutes(1),
                result(solutionHead.get(), testsHead.get(), "generatedTest").jobs(), List.of(), List.of(), false, 1);
        dataProvider.<String, BuildResult>getExpiringMap("skippedTestCaseDiscovery", Duration.ofHours(1)).put("1/" + solutionHead.get() + "/" + testsHead.get(), failed);

        service.replaySkippedTestCaseDiscovery(1L);

        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
        verify(cases, times(1)).saveAll(any());
    }

    @org.junit.jupiter.api.Test
    void aDelayedOlderResultOfTheSameRevisionsDoesNotReplaceTheKeptNewerOne() {
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        try (var writer = saves.reserveWrite(1L)) {
            // The newer result of the revisions is kept first; an older failed build of the same revisions arrives afterwards.
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
            var older = new BuildResult("main", solutionHead.get(), testsHead.get(), false, ZonedDateTime.now().minusMinutes(1),
                    result(solutionHead.get(), testsHead.get(), "generatedTest").jobs(), List.of(), List.of(), false, 1);
            service.extractTestCasesFromResultAndBroadcastUpdates(older, stale);
            writer.verify();
        }

        service.replaySkippedTestCaseDiscovery(1L);

        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
    }

    @org.junit.jupiter.api.Test
    void aFailedResultThatRanBeforeTheAcceptedOneIsNotKept() {
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        try (var writer = saves.reserveWrite(1L)) {
            saves.expectTestCaseSynchronization(1L, solutionHead.get(), testsHead.get());
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
            // A delayed failed build of the same revisions that ran before the accepted one arrives afterwards.
            var failed = new BuildResult("main", solutionHead.get(), testsHead.get(), false, ZonedDateTime.now().minusMinutes(1),
                    result(solutionHead.get(), testsHead.get(), "generatedTest").jobs(), List.of(), List.of(), false, 1);
            service.extractTestCasesFromResultAndBroadcastUpdates(failed, stale);
            writer.verify();
        }

        service.replaySkippedTestCaseDiscovery(1L);

        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
        verify(cases, times(1)).saveAll(any());
    }

    @org.junit.jupiter.api.Test
    void replayedDiscoveryChangesNothingOnceANewerPushSupersededTheResult() {
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        try (var writer = saves.reserveWrite(1L)) {
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
            writer.verify();
        }
        testsHead.set("newer-tests");

        service.replaySkippedTestCaseDiscovery(1L);

        assertThat(generated.isActive()).isTrue();
        assertThat(old.isActive()).isFalse();
        verify(cases, never()).saveAll(any());
    }

    @org.junit.jupiter.api.Test
    void aDelayedOlderResultDoesNotReplaceTheKeptCurrentResult() {
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        try (var writer = saves.reserveWrite(1L)) {
            // The result of the current heads arrives first, a delayed result of older revisions afterwards, both while the writer holds the boundary.
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
            service.extractTestCasesFromResultAndBroadcastUpdates(result("old-solution", "old-tests", "generatedTest"), stale);
            writer.verify();
        }

        service.replaySkippedTestCaseDiscovery(1L);

        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
        verify(cases, times(1)).saveAll(any());
    }

    @org.junit.jupiter.api.Test
    void aResultKeptAfterTheWriterReplayedIsDiscoveredWithoutAnotherRelease() {
        // The writer holds the boundary when the result asks to synchronize, but releases it and replays the empty map before the result is kept.
        HyperionExerciseMutationApi api = mock(HyperionExerciseMutationApi.class);
        when(api.isCoordinationEnabled()).thenReturn(true);
        when(api.isSaveInProgress(1L)).thenReturn(false);
        AtomicBoolean held = new AtomicBoolean(true);
        when(api.synchronizeTestCases(eq(1L), anyString(), anyString(), anyBoolean(), any()))
                .thenAnswer(call -> !held.getAndSet(false) && call.getArgument(4, BooleanSupplier.class).getAsBoolean());
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        var coordinated = new ProgrammingExerciseFeedbackCreationService(cases, mock(WebsocketMessagingService.class), tasks, exercises,
                mock(StaticCodeAnalysisCategoryRepository.class), mock(FeedbackMessageService.class), Optional.of(api), git, configs, new LocalDataProviderService(), "main");

        coordinated.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);

        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
        verify(cases, times(1)).saveAll(any());
    }

    @org.junit.jupiter.api.Test
    void aResultKeptWhileOnlyASharedReaderHoldsTheBoundaryIsDiscoveredRightAway() {
        // The writer holds the boundary when the result asks to synchronize. It then releases it and replays the empty map, and a repository copy claims a
        // shared reader before the result is kept.
        HyperionExerciseMutationApi api = spy(new HyperionExerciseMutationApi(saves));
        AtomicReference<String> reader = new AtomicReference<>();
        doAnswer(call -> {
            reader.set(saves.claimReader(1L));
            return false;
        }).doCallRealMethod().when(api).synchronizeTestCases(eq(1L), anyString(), anyString(), anyBoolean(), any());
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        var coordinated = new ProgrammingExerciseFeedbackCreationService(cases, mock(WebsocketMessagingService.class), tasks, exercises,
                mock(StaticCodeAnalysisCategoryRepository.class), mock(FeedbackMessageService.class), Optional.of(api), git, configs, new LocalDataProviderService(), "main");
        try {
            coordinated.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
        }
        finally {
            saves.releaseReader(1L, reader.get());
        }

        // The shared reader does not count as a save, so the call replays the kept result itself.
        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
        verify(cases, times(1)).saveAll(any());
    }

    @org.junit.jupiter.api.Test
    void aResultKeptWhileAnotherWriterHoldsTheBoundaryIsDiscoveredOnceThatWriterReleasesIt() {
        // A rejected sandbox save holds the boundary when the result asks to synchronize. It then releases it and replays the empty map, and a timeline update
        // claims the boundary before the result is kept. The timeline update registers no replay and starts no build.
        AtomicReference<ProgrammingExerciseFeedbackCreationService> listener = new AtomicReference<>();
        var releasing = new GenerationLiveSaveService(new LocalDataProviderService(), true,
                event -> listener.get().replaySkippedTestCaseDiscoveryAfterRelease((ExerciseSaveReleasedEvent) event));
        HyperionExerciseMutationApi api = spy(new HyperionExerciseMutationApi(releasing));
        AtomicReference<String> timelineUpdate = new AtomicReference<>();
        doAnswer(call -> {
            timelineUpdate.set(api.claimExternalMutationSlot(1L));
            return false;
        }).doCallRealMethod().when(api).synchronizeTestCases(eq(1L), anyString(), anyString(), anyBoolean(), any());
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        var coordinated = new ProgrammingExerciseFeedbackCreationService(cases, mock(WebsocketMessagingService.class), tasks, exercises,
                mock(StaticCodeAnalysisCategoryRepository.class), mock(FeedbackMessageService.class), Optional.of(api), git, configs, new LocalDataProviderService(), "main");
        listener.set(coordinated);

        coordinated.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
        assertThat(old.isActive()).isFalse();

        api.clearExternalMutationSlot(1L, timelineUpdate.get());

        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
        verify(cases, times(1)).saveAll(any());
    }

    @org.junit.jupiter.api.Test
    void onlyAWriterCountsAsASaveInProgress() {
        HyperionExerciseMutationApi api = new HyperionExerciseMutationApi(saves);
        try (var writer = saves.reserveWrite(1L)) {
            assertThat(api.isSaveInProgress(1L)).isTrue();
            writer.verify();
        }
        String reader = saves.claimReader(1L);
        try {
            assertThat(api.isSaveInProgress(1L)).isFalse();
        }
        finally {
            saves.releaseReader(1L, reader);
        }
        assertThat(api.isSaveInProgress(1L)).isFalse();
    }

    @org.junit.jupiter.api.Test
    void replayComparesTheRevisionsAlsoIfTheExerciseWasReleasedMeanwhile() {
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        try (var writer = saves.reserveWrite(1L)) {
            service.extractTestCasesFromResultAndBroadcastUpdates(result("old-solution", "old-tests", "oldTest"), stale);
            writer.verify();
        }
        stale.setReleaseDate(ZonedDateTime.now().minusMinutes(1));

        service.replaySkippedTestCaseDiscovery(1L);

        assertThat(generated.isActive()).isTrue();
        assertThat(old.isActive()).isFalse();
        verify(cases, never()).saveAll(any());
    }

    @org.junit.jupiter.api.Test
    void aResultKeptBeforeTheReleaseDoesNotReplaceTheSuiteOfALaterResultDiscoveredAfterIt() {
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        var earlier = new BuildResult("main", solutionHead.get(), testsHead.get(), false, ZonedDateTime.now().minusMinutes(1),
                result(solutionHead.get(), testsHead.get(), "oldTest").jobs(), List.of(), List.of(), false, 0);
        try (var writer = saves.reserveWrite(1L)) {
            service.extractTestCasesFromResultAndBroadcastUpdates(earlier, stale);
            writer.verify();
            // The exercise is released while the writer holds the boundary, and a later result of the same revisions is discovered without it.
            stale.setReleaseDate(ZonedDateTime.now().minusSeconds(1));
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "generatedTest"), stale);
        }
        assertThat(generated.isActive()).isTrue();
        assertThat(old.isActive()).isFalse();

        service.replaySkippedTestCaseDiscovery(1L);

        assertThat(generated.isActive()).isTrue();
        assertThat(old.isActive()).isFalse();
    }

    @org.junit.jupiter.api.Test
    void aKeptResultWhoseReplayFailsIsReplayedByTheNextRelease() {
        when(exercises.findByIdElseThrow(1L)).thenThrow(new IllegalStateException("The database is not reachable")).thenReturn(stale);
        try (var writer = saves.reserveWrite(1L)) {
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
            writer.verify();
        }

        assertThatThrownBy(() -> service.replaySkippedTestCaseDiscovery(1L)).isInstanceOf(IllegalStateException.class);
        assertThat(old.isActive()).isFalse();

        service.replaySkippedTestCaseDiscovery(1L);
        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
    }

    @org.junit.jupiter.api.Test
    void aKeptResultStaysKeptWhileASaveHoldsTheBoundaryAgainDuringItsReplay() {
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        try (var writer = saves.reserveWrite(1L)) {
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
            writer.verify();
        }
        try (var writer = saves.reserveWrite(1L)) {
            service.replaySkippedTestCaseDiscovery(1L);
            assertThat(old.isActive()).isFalse();
            writer.verify();
        }

        service.replaySkippedTestCaseDiscovery(1L);
        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
    }

    @org.junit.jupiter.api.Test
    void aLaterFailedResultOfTheSameRevisionsDoesNotReplaceTheSuiteOfASuccessfulOne() {
        var successful = new BuildResult("main", solutionHead.get(), testsHead.get(), true, ZonedDateTime.now().minusMinutes(2),
                result(solutionHead.get(), testsHead.get(), "oldTest").jobs(), List.of(), List.of(), false, 0);
        service.extractTestCasesFromResultAndBroadcastUpdates(successful, stale);
        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();

        // A flaky test fails a later build of the same revisions, whose report lacks oldTest.
        var failed = new BuildResult("main", solutionHead.get(), testsHead.get(), false, ZonedDateTime.now().minusMinutes(1),
                result(solutionHead.get(), testsHead.get(), "generatedTest").jobs(), List.of(), List.of(), false, 1);
        service.extractTestCasesFromResultAndBroadcastUpdates(failed, stale);

        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
    }

    @org.junit.jupiter.api.Test
    void aDiscoveryWhoseTaskUpdateFailedUpdatesTheTasksWhenItIsReplayed() {
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        try (var writer = saves.reserveWrite(1L)) {
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
            writer.verify();
        }
        doThrow(new IllegalStateException("The problem statement could not be read")).doNothing().when(tasks).updateTasksFromProblemStatement(any());

        // The test cases are saved, but the tasks are not updated to them.
        assertThatThrownBy(() -> service.replaySkippedTestCaseDiscovery(1L)).isInstanceOf(IllegalStateException.class);
        assertThat(old.isActive()).isTrue();

        // The kept result is replayed again; its test cases are saved already, and the tasks are updated now, once.
        service.replaySkippedTestCaseDiscovery(1L);
        verify(tasks, times(2)).updateTasksFromProblemStatement(any());
        verify(cases, times(1)).saveAll(any());
        service.replaySkippedTestCaseDiscovery(1L);
        verify(tasks, times(2)).updateTasksFromProblemStatement(any());
    }

    @org.junit.jupiter.api.Test
    void aSupersededResultIsNotKeptForReplay() {
        when(exercises.findByIdElseThrow(1L)).thenReturn(stale);
        service.extractTestCasesFromResultAndBroadcastUpdates(result("old-solution", "old-tests", "oldTest"), stale);

        service.replaySkippedTestCaseDiscovery(1L);

        verify(exercises, never()).findByIdElseThrow(1L);
        verify(cases, never()).saveAll(any());
    }

    @org.junit.jupiter.api.Test
    void releasedExerciseRetainsOrdinaryDiscoveryWithoutCoordinationOrHeadReads() {
        stale.setReleaseDate(ZonedDateTime.now().minusDays(1));
        try (var writer = saves.reserveWrite(1L)) {
            service.extractTestCasesFromResultAndBroadcastUpdates(result("old-solution", "old-tests", "oldTest"), stale);
            writer.verify();
        }
        assertThat(old.isActive()).isTrue();
        verifyNoInteractions(git, configs);
        verify(exercises).save(same(stale));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void failedExpectedBuildDoesNotConsumeSaveOrUndoPermit(boolean undo) {
        if (undo) {
            solutionHead.set("restored-solution");
            testsHead.set("restored-tests");
        }
        try (var writer = saves.reserveWrite(1L)) {
            saves.expectTestCaseSynchronization(1L, solutionHead.get(), testsHead.get());
            var failed = new BuildResult("main", solutionHead.get(), testsHead.get(), false, null, List.of(), List.of(), List.of(), false, 1);
            service.extractTestCasesFromResultAndBroadcastUpdates(failed, stale);
            assertThat(saves.testCaseSynchronizationCompleted(1L, solutionHead.get(), testsHead.get())).isFalse();
            assertThat(generated.isActive()).isTrue();
            assertThat(old.isActive()).isFalse();
            verify(cases, never()).saveAll(any());
            verify(exercises, never()).save(any());
            verifyNoInteractions(tasks);
            writer.verify();
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
            assertThat(saves.testCaseSynchronizationCompleted(1L, solutionHead.get(), testsHead.get())).isTrue();
            assertThat(old.isActive()).isTrue();
            assertThat(generated.isActive()).isFalse();
            verify(exercises).save(same(current));
            writer.verify();
        }
    }

    @ParameterizedTest
    @CsvSource({ "true,1,true,true", "true,0,true,true", "false,1,false,true", "true,0,false,false", "false,,false,true" })
    void expectedSynchronizationRequiresCleanExitAndPassingReports(boolean rawSuccess, Integer exitCode, boolean failedTests, boolean passingTests) {
        var failures = failedTests ? List.of(new LocalCITestJobDTO("failedTest", List.of())) : List.<LocalCITestJobDTO>of();
        var passes = passingTests ? List.of(new LocalCITestJobDTO("oldTest", List.of())) : List.<LocalCITestJobDTO>of();
        var build = new BuildResult("main", solutionHead.get(), testsHead.get(), rawSuccess, null, List.of(new LocalCIJobDTO(failures, passes)), List.of(), List.of(), false,
                exitCode);
        try (var writer = saves.reserveWrite(1L)) {
            saves.expectTestCaseSynchronization(1L, solutionHead.get(), testsHead.get());
            service.extractTestCasesFromResultAndBroadcastUpdates(build, stale);
            assertThat(saves.testCaseSynchronizationCompleted(1L, solutionHead.get(), testsHead.get())).isFalse();
            assertThat(generated.isActive()).isTrue();
            assertThat(old.isActive()).isFalse();
            verifyNoInteractions(tasks);
            verify(cases, never()).saveAll(any());
            verify(exercises, never()).save(any());
            writer.verify();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void parserShapedAllPassingReportCompletesExpectedSynchronizationRegardlessOfLegacyFlag(boolean rawSuccess) {
        var tests = java.util.stream.IntStream.range(0, 15).mapToObj(i -> new LocalCITestJobDTO("reportedTest" + i, List.of())).toList();
        var build = new BuildResult("main", solutionHead.get(), testsHead.get(), rawSuccess, null, List.of(new LocalCIJobDTO(List.of(), tests)), List.of(), List.of(), false, 0);
        try (var writer = saves.reserveWrite(1L)) {
            saves.expectTestCaseSynchronization(1L, solutionHead.get(), testsHead.get());
            service.extractTestCasesFromResultAndBroadcastUpdates(build, stale);
            assertThat(saves.testCaseSynchronizationCompleted(1L, solutionHead.get(), testsHead.get())).isTrue();
            verify(exercises).save(same(current));
            writer.verify();
        }
    }

    @org.junit.jupiter.api.Test
    void failedOrdinaryDraftBuildStillDiscoversReportedTests() {
        var reported = result(solutionHead.get(), testsHead.get(), "oldTest");
        var failed = new BuildResult("main", solutionHead.get(), testsHead.get(), false, null, reported.jobs(), List.of(), List.of(), false, 1);
        service.extractTestCasesFromResultAndBroadcastUpdates(failed, stale);
        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
        verify(exercises).save(same(current));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void expectedSaveAndUndoResultsCanDiscoverCurrentTestsUsingFreshMetadata(boolean undo) {
        if (undo) {
            solutionHead.set("restored-solution");
            testsHead.set("restored-tests");
        }
        try (var writer = saves.reserveWrite(1L)) {
            saves.expectTestCaseSynchronization(1L, solutionHead.get(), testsHead.get());
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale);
            assertThat(saves.testCaseSynchronizationCompleted(1L, solutionHead.get(), testsHead.get())).isTrue();
            writer.verify();
        }
        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
        verify(tasks).updateTasksFromProblemStatement(same(current));
        verify(tasks).replaceTestNamesWithIds(same(current));
        verify(exercises).save(same(current));
        assertThat(current.getProblemStatement()).isEqualTo("Instructor's latest instructions");
        verify(exercises, never()).save(same(stale));
    }

    @Test
    void multiContainerBuildCompletesTheExpectedSynchronizationOnlyOnceEveryContainerReported() {
        try (var writer = saves.reserveWrite(1L)) {
            saves.expectTestCaseSynchronization(1L, solutionHead.get(), testsHead.get());
            // each container reports only its share of the test cases
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "firstContainerTest"), stale, false);
            assertThat(saves.testCaseSynchronizationCompleted(1L, solutionHead.get(), testsHead.get())).as("one container's share does not complete it").isFalse();
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "secondContainerTest"), stale, false);
            assertThat(saves.testCaseSynchronizationCompleted(1L, solutionHead.get(), testsHead.get())).isFalse();

            service.reconcileTestCasesOfMergedSolutionBuild(Set.of("generatedTest", "firstContainerTest", "secondContainerTest"), stale,
                    new MergedBuildRun(solutionHead.get(), testsHead.get(), true), true);
            assertThat(saves.testCaseSynchronizationCompleted(1L, solutionHead.get(), testsHead.get())).as("the finalization completes it").isTrue();
            writer.verify();
        }
        ArgumentCaptor<Set<ProgrammingExerciseTestCase>> saved = ArgumentCaptor.captor();
        verify(cases, atLeastOnce()).saveAll(saved.capture());
        assertThat(saved.getAllValues().stream().flatMap(Set::stream).map(ProgrammingExerciseTestCase::getTestName)).as("every container's test cases are registered")
                .contains("firstContainerTest", "secondContainerTest");
        assertThat(generated.isActive()).isTrue();
    }

    @Test
    void mergedSolutionBuildOfSupersededRevisionsCannotDeactivateTheCurrentSuite() {
        service.reconcileTestCasesOfMergedSolutionBuild(Set.of("oldTest"), stale, new MergedBuildRun("old-solution", "old-tests", true), true);
        assertThat(generated.isActive()).isTrue();
        assertThat(old.isActive()).isFalse();
        verify(cases, never()).saveAll(any());

        service.reconcileTestCasesOfMergedSolutionBuild(Set.of("oldTest"), stale, new MergedBuildRun(solutionHead.get(), testsHead.get(), true), true);
        assertThat(old.isActive()).as("a build of the current revisions reconciles").isTrue();
        assertThat(generated.isActive()).isFalse();
        verify(exercises).save(same(current));
    }

    @Test
    void mergedSolutionBuildWithUnknownRevisionsLeavesTheTestCasesAlone() {
        service.reconcileTestCasesOfMergedSolutionBuild(Set.of("oldTest"), stale, null, true);
        assertThat(generated.isActive()).isTrue();
        assertThat(old.isActive()).isFalse();
        verify(cases, never()).saveAll(any());
    }

    @Test
    void mergedSolutionBuildOfAReleasedExerciseReconcilesWithoutCoordination() {
        stale.setReleaseDate(ZonedDateTime.now().minusDays(1));
        service.reconcileTestCasesOfMergedSolutionBuild(Set.of("oldTest"), stale, null, true);
        assertThat(old.isActive()).isTrue();
        assertThat(generated.isActive()).isFalse();
        verifyNoInteractions(git, configs);
    }

    @Test
    void aNewFailingTestOfOneContainerKeepsTheMergedBuildFromCompletingTheExpectedSynchronization() {
        try (var writer = saves.reserveWrite(1L)) {
            saves.expectTestCaseSynchronization(1L, solutionHead.get(), testsHead.get());
            service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "passingTest"), stale, false);
            var failing = new BuildResult("main", solutionHead.get(), testsHead.get(), false, null,
                    List.of(new LocalCIJobDTO(List.of(new LocalCITestJobDTO("newFailingTest", List.of("expected true"))), List.of())), List.of(), List.of(), false, 0);
            service.extractTestCasesFromResultAndBroadcastUpdates(failing, stale, false);

            // the merged feedback lacks the unknown failing test, but the group's jobs record that a container did not run clean
            service.reconcileTestCasesOfMergedSolutionBuild(Set.of("generatedTest", "passingTest"), stale, new MergedBuildRun(solutionHead.get(), testsHead.get(), false), false);
            assertThat(saves.testCaseSynchronizationCompleted(1L, solutionHead.get(), testsHead.get())).isFalse();
            writer.verify();
        }
        ArgumentCaptor<Set<ProgrammingExerciseTestCase>> saved = ArgumentCaptor.captor();
        verify(cases, atLeastOnce()).saveAll(saved.capture());
        assertThat(saved.getAllValues().stream().flatMap(Set::stream).map(ProgrammingExerciseTestCase::getTestName)).contains("passingTest").doesNotContain("newFailingTest");
    }

    @Test
    void aContainerOfAMultiContainerBuildDoesNotDeactivateTheTestsOfItsSiblings() {
        service.extractTestCasesFromResultAndBroadcastUpdates(result(solutionHead.get(), testsHead.get(), "oldTest"), stale, false);
        assertThat(old.isActive()).as("the reported test reappears").isTrue();
        assertThat(generated.isActive()).as("a sibling may report the absent test").isTrue();
    }

    @Test
    void aTestReappearingInAMergedSolutionBuildKeepsItsStoredType() {
        old.setType(ProgrammingExerciseTestCaseType.STRUCTURAL);

        service.reconcileTestCasesOfMergedSolutionBuild(Set.of("generatedTest", "oldTest"), stale, new MergedBuildRun(solutionHead.get(), testsHead.get(), true), true);

        ArgumentCaptor<Set<ProgrammingExerciseTestCase>> saved = ArgumentCaptor.captor();
        verify(cases).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(1);
        ProgrammingExerciseTestCase reappeared = saved.getValue().iterator().next();
        assertThat(reappeared.getTestName()).isEqualTo("oldTest");
        assertThat(reappeared.isActive()).isTrue();
        assertThat(reappeared.getType()).isEqualTo(ProgrammingExerciseTestCaseType.STRUCTURAL);
    }
}
