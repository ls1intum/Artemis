package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration;

import static de.tum.cit.aet.artemis.hyperion.web.HyperionWebsocketTopics.EXERCISE_GENERATION_JOB;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.hyperion.config.GenerationShutdownGuard;
import de.tum.cit.aet.artemis.hyperion.config.HyperionAgentProperties;
import de.tum.cit.aet.artemis.hyperion.config.HyperionAsyncConfiguration;
import de.tum.cit.aet.artemis.hyperion.domain.ExerciseRefinementScope;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationEventDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationFileChangeDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationRetainedArtifactsDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseRefinementPreviewDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GenerationMode;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationActivity;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationOutput;
import de.tum.cit.aet.artemis.hyperion.protocol.GradingContext;
import de.tum.cit.aet.artemis.hyperion.protocol.SpecFidelityReport;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.AgentLoopResult;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.HyperionGenerationSettings;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.ProviderUsageSink;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.agent.GenerationFileUpdate;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.history.GenerationRunJournalService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.GenerationTokenUsageService.GenerationUsage;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.GenerationGrading;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.GenerationIncompleteException;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.GenerationPersistenceService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.GenerationReviewService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.profile.GenerationRequestService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.variant.GenerationVariantService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.worker.GenerationSeedService.Seed;
import de.tum.cit.aet.artemis.hyperion.service.websocket.HyperionWebsocketService;
import de.tum.cit.aet.artemis.programming.domain.AuxiliaryRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import io.micrometer.observation.ObservationRegistry;

class GenerationTaskServiceTest {

    private final de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository buildConfigRepository = org.mockito.Mockito
            .mock(de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository.class);

    private final GenerationRequestService requests = new GenerationRequestService(buildConfigRepository, org.mockito.Mockito.mock(), org.mockito.Mockito.mock(),
            org.mockito.Mockito.mock());

    private static final long EXERCISE_ID = 55L;

    private static final String JOB_ID = "job-1";

    private enum PostSaveStop {
        HEARTBEAT_BEFORE_BASELINE, OWNERSHIP_BEFORE_BASELINE, HEARTBEAT_BEFORE_SUCCESS
    }

    private GenerationOrchestrationService orchestrator;

    private GenerationPersistenceService persistenceService;

    private GenerationReviewService reviewService;

    private HyperionWebsocketService websocket;

    private GenerationJobService jobService;

    private ProgrammingExerciseTestRepository programmingExerciseRepository;

    private de.tum.cit.aet.artemis.programming.repository.AuxiliaryRepositoryRepository auxiliaryRepositoryRepository;

    private HyperionGenerationBudgetService generationBudgetService;

    private GenerationRunJournalService journal;

    private TaskScheduler taskScheduler;

    private GenerationTaskService taskService;

    private User user;

    private ProgrammingExercise exercise;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.when(buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(org.mockito.ArgumentMatchers.anyLong()))
                .thenReturn(new de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig());
        orchestrator = mock(GenerationOrchestrationService.class);
        persistenceService = mock(GenerationPersistenceService.class);
        reviewService = mock(GenerationReviewService.class);
        websocket = mock(HyperionWebsocketService.class);
        jobService = mock(GenerationJobService.class);
        programmingExerciseRepository = mock(ProgrammingExerciseTestRepository.class);
        auxiliaryRepositoryRepository = mock(de.tum.cit.aet.artemis.programming.repository.AuxiliaryRepositoryRepository.class);
        when(auxiliaryRepositoryRepository.findByExerciseId(any())).thenReturn(List.of());
        generationBudgetService = mock(HyperionGenerationBudgetService.class);
        journal = mock(GenerationRunJournalService.class);
        taskScheduler = mock(TaskScheduler.class);

        ScheduledFuture<?> scheduledFuture = mock(ScheduledFuture.class);
        org.mockito.Mockito.doReturn(scheduledFuture).when(taskScheduler).schedule(any(Runnable.class), any(java.time.Instant.class));
        org.mockito.Mockito.doReturn(scheduledFuture).when(taskScheduler).scheduleWithFixedDelay(any(Runnable.class), any(java.time.Duration.class));

        taskService = new GenerationTaskService(requests, orchestrator, persistenceService, reviewService, websocket, jobService, programmingExerciseRepository,
                auxiliaryRepositoryRepository, generationBudgetService, journal, taskScheduler, ObservationRegistry.NOOP, java.time.Duration.ofMinutes(30), 250_000,
                java.time.Duration.ofSeconds(15));

        user = new User();
        user.setLogin("instructor1");
        exercise = new ProgrammingExercise();
        exercise.setId(EXERCISE_ID);
        exercise.setProgrammingLanguage(ProgrammingLanguage.JAVA);
        exercise.setProjectType(de.tum.cit.aet.artemis.programming.domain.ProjectType.GRADLE_GRADLE);
        exercise.setReleaseDate(ZonedDateTime.now().plusDays(1));
        when(programmingExerciseRepository.findWithAllParticipationsById(EXERCISE_ID)).thenReturn(Optional.of(exercise));
        when(jobService.isActiveJob(EXERCISE_ID, JOB_ID)).thenReturn(true);
        when(jobService.isOwnedActiveJob(EXERCISE_ID, JOB_ID)).thenReturn(true);
        when(jobService.enterNonCancellablePhase(EXERCISE_ID, JOB_ID)).thenReturn(true);
        when(jobService.recordEvent(anyLong(), anyString(), any(), anyBoolean())).thenReturn(true);
        when(jobService.recordFileUpdate(anyLong(), anyString(), any())).thenReturn(true);
        when(jobService.tokenUsageSink(any(), any(), any(), any(), any())).thenReturn(response -> {
        });
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any()))
                .thenReturn(new GenerationPersistenceService.PersistResult(Map.of(), Map.of(RepositoryType.SOLUTION, "solution-commit"), exercise.getProblemStatement(),
                        exercise.getTitle(), "main", true, 17L, GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY));
        org.mockito.Mockito.doAnswer(invocation -> ((GenerationPersistenceService.PersistResult) invocation.getArgument(3)).savedExerciseVersionId()).when(journal)
                .afterMutation(anyString(), any(), any(), any());
    }

    private GenerationTaskService variantTask(GenerationVariantService variants) {
        return new GenerationTaskService(requests, orchestrator, persistenceService, reviewService, websocket, jobService, programmingExerciseRepository,
                auxiliaryRepositoryRepository, generationBudgetService, journal, taskScheduler, ObservationRegistry.NOOP, java.time.Duration.ofMinutes(30), 250_000,
                java.time.Duration.ofSeconds(15), new GenerationShutdownGuard(), HyperionAgentProperties.DEFAULT_CACHED_INPUT_TOKEN_WEIGHT, variants, null);
    }

    private GenerationStartedEvent variantEvent() {
        return new GenerationStartedEvent(JOB_ID, user, exercise, "Change the domain", GenerationMode.ADAPT, exercise.getProblemStatement(), exercise.getTitle(), null, "budget",
                null, null, new GenerationVariantPreparation(999L, org.mockito.Mockito.mock(GenerationVariantPreparation.SourceSnapshot.class), null));
    }

    @Test
    void variantUsesTheSameWorkerAndPersistenceAndPlacesOnlyAfterVerification() {
        var variants = mock(GenerationVariantService.class);
        when(jobService.allowCancellationAfterPreparation(EXERCISE_ID, JOB_ID)).thenReturn(true);
        when(programmingExerciseRepository.isUnreleasedAndWithoutStudentParticipations(EXERCISE_ID)).thenReturn(true);
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));
        GenerationStartedEvent event = variantEvent();

        variantTask(variants).runAsync(event);

        var order = org.mockito.Mockito.inOrder(variants, jobService, orchestrator, persistenceService);
        order.verify(variants).prepareInfrastructure(event);
        order.verify(jobService).allowCancellationAfterPreparation(EXERCISE_ID, JOB_ID);
        order.verify(orchestrator).generate(any(), eq(event), any(), any(), any(), any(), any());
        order.verify(persistenceService).persist(any(), eq(user), any(), any(), any(), eq(JOB_ID), eq(GenerationMode.ADAPT), any(), any());
        order.verify(variants).place(eq(event), any());
        assertThat(sentEvents().getLast().completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.SUCCESS);
    }

    @Test
    void variantPreparationFailureNeverStartsTheWorkerAndStillReleasesItsSource() {
        var variants = mock(GenerationVariantService.class);
        GenerationStartedEvent event = variantEvent();
        org.mockito.Mockito.doThrow(new IllegalStateException("copy failed")).when(variants).prepareInfrastructure(event);

        variantTask(variants).runAsync(event);

        verify(orchestrator, never()).generate(any(), any(), any(), any(), any(), any(), any());
        verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
        assertThat(sentEvents().getLast().type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
    }

    @Test
    void variantPlacementFailureReportsSavedPartialOutputRatherThanAnUnchangedExercise() {
        var variants = mock(GenerationVariantService.class);
        when(jobService.allowCancellationAfterPreparation(EXERCISE_ID, JOB_ID)).thenReturn(true);
        when(programmingExerciseRepository.isUnreleasedAndWithoutStudentParticipations(EXERCISE_ID)).thenReturn(true);
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));
        when(variants.place(any(), any())).thenThrow(new IllegalStateException("placement failed"));

        variantTask(variants).runAsync(variantEvent());

        assertThat(sentEvents().getLast().completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.PARTIAL);
        assertThat(sentEvents().getLast().message()).contains("variant was saved", "placement did not complete");
    }

    @ParameterizedTest
    @EnumSource(GenerationMode.class)
    void datelessDraftCanReachPersistence(GenerationMode mode) {
        exercise.setReleaseDate(null);
        when(programmingExerciseRepository.isUnreleasedAndWithoutStudentParticipations(EXERCISE_ID)).thenReturn(true);
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));
        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", mode));
        verify(persistenceService).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        assertThat(sentEvents().getLast().completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.SUCCESS);
    }

    @Test
    void reloadedExerciseWithAuxiliaryRepositoryStopsBeforeOrchestration() {
        // Auxiliary repositories are queried explicitly rather than through the reloaded entity's lazy collection, which cannot be initialized on a detached instance.
        ProgrammingExercise reloadedExercise = new ProgrammingExercise();
        reloadedExercise.setId(EXERCISE_ID);
        reloadedExercise.setProgrammingLanguage(ProgrammingLanguage.JAVA);
        reloadedExercise.setProjectType(de.tum.cit.aet.artemis.programming.domain.ProjectType.GRADLE_GRADLE);
        reloadedExercise.setReleaseDate(ZonedDateTime.now().plusDays(1));
        when(programmingExerciseRepository.findWithAllParticipationsById(EXERCISE_ID)).thenReturn(Optional.of(reloadedExercise));
        when(auxiliaryRepositoryRepository.findByExerciseId(EXERCISE_ID)).thenReturn(List.of(new AuxiliaryRepository()));

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        verify(orchestrator, never()).generate(any(), any(), any(), any(), any(), any(), any());
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        assertThat(sentEvents().getLast().type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
    }

    private GenerationOutcome outcomeWith(AgentLoopResult.Status status, VerificationResult verification) {
        return outcomeWith(status, verification, SpecFidelityReport.empty());
    }

    private GenerationOutcome outcomeWith(AgentLoopResult.Status status, VerificationResult verification, SpecFidelityReport specFidelityReport) {
        return outcomeWith(status, verification, specFidelityReport, Map.of(), "", "");
    }

    private GenerationOutcome outcomeWith(AgentLoopResult.Status status, VerificationResult verification, SpecFidelityReport review,
            Map<RepositoryType, Map<String, String>> repositories, String statement, String spec) {
        var seed = new Seed(new WorkspaceSnapshot(List.of()), Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY);
        if (verification == null && repositories.isEmpty() && statement.isEmpty() && spec.isEmpty()) {
            return GenerationOutcome.stopped(seed, status == AgentLoopResult.Status.CANCELLED, "Run failed");
        }
        var files = new ArrayList<WorkspaceFile>();
        repositories.forEach((role, contents) -> contents
                .forEach((path, content) -> files.add(new WorkspaceFile(role.name().toLowerCase(Locale.ROOT) + "/" + path, content.getBytes(StandardCharsets.UTF_8), false))));
        if (!statement.isEmpty()) {
            files.add(new WorkspaceFile("problem-statement.md", statement.getBytes(StandardCharsets.UTF_8), false));
        }
        if (!spec.isEmpty()) {
            files.add(new WorkspaceFile("SPEC.md", spec.getBytes(StandardCharsets.UTF_8), false));
        }
        var snapshot = new WorkspaceSnapshot(files);
        var verdict = verification == null ? new VerificationResult(false, false, false, 0, List.of("Run failed before verification")) : verification;
        var output = new GenerationOutput(snapshot, verdict, verdict.mechanicallyVerified() ? snapshot.sha256() : null, review, "RUN_FAILED", null,
                GenerationOutput.AccountingState.INCOMPLETE, "default");
        return GenerationOutcome.received(output, seed, status == AgentLoopResult.Status.CANCELLED);
    }

    private GenerationOutcome outcomeWithTermination(VerificationResult verification, ExerciseGenerationEventDTO.TerminationReason reason) {
        var snapshot = new WorkspaceSnapshot(List.of());
        return GenerationOutcome.received(
                new GenerationOutput(snapshot, verification, verification.mechanicallyVerified() ? snapshot.sha256() : null, SpecFidelityReport.empty(), reason.name(), null,
                        GenerationOutput.AccountingState.INCOMPLETE, "default"),
                new Seed(snapshot, Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY), false);
    }

    private void run(GenerationMode mode, GenerationOutcome outcome) {
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenReturn(outcome);
        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", mode));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void refinementMustBeApprovedBeforeTheOriginalJobCanClaimTheSave(boolean approved) {
        var event = new GenerationStartedEvent(JOB_ID, user, exercise, "Simplify the text", GenerationMode.ADAPT, exercise.getProblemStatement(), exercise.getTitle(),
                Instant.now().plusSeconds(60), null, null, null, null, ExerciseRefinementScope.STATEMENT);
        var outcome = outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()), SpecFidelityReport.empty(), Map.of(), "Revised", "");
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenReturn(outcome);
        when(jobService.awaitApproval(eq(event), any(), any(), any())).thenAnswer(invocation -> {
            var proposal = invocation.getArgument(1, ExerciseRefinementPreviewDTO.class);
            assertThat(proposal.changes()).singleElement().satisfies(change -> assertThat(change.after()).isEqualTo("Revised"));
            invocation.getArgument(2, Runnable.class).run();
            verify(jobService, never()).enterNonCancellablePhase(EXERCISE_ID, JOB_ID);
            return approved;
        });
        taskService.runAsync(event);
        verify(jobService).awaitApproval(eq(event), any(), any(), any());
        verify(persistenceService, times(approved ? 1 : 0)).persist(any(), eq(user), eq(outcome), any(), any(), eq(JOB_ID), eq(GenerationMode.ADAPT), any(), any());
        assertThat(sentEvents()).anyMatch(sent -> sent.activity() != null && "approval".equals(sent.activity().step()));
        assertThat(sentEvents().getLast().type()).isEqualTo(approved ? ExerciseGenerationEventDTO.Type.DONE : ExerciseGenerationEventDTO.Type.CANCELLED);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void pendingApprovalFreesTheOnlyGenerationSlotUntilDecision(boolean cancelled) throws Exception {
        var guard = new GenerationShutdownGuard();
        var config = new HyperionAsyncConfiguration();
        var generations = (ThreadPoolTaskExecutor) config.hyperionGenerationExecutor(1, guard, Duration.ofSeconds(5));
        var approvals = config.hyperionApprovalExecutor(1, guard, Duration.ofSeconds(5));
        taskService = taskWithApprovals(guard, approvals);
        var pending = new CountDownLatch(1);
        var decision = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        var event = scopedRevision();
        var outcome = verifiedRevision();
        var other = new ProgrammingExercise();
        other.setId(EXERCISE_ID + 1);
        other.setProgrammingLanguage(ProgrammingLanguage.JAVA);
        other.setProjectType(exercise.getProjectType());
        var next = new GenerationStartedEvent("job-2", user, other, "Second exercise", GenerationMode.GENERATE);
        when(jobService.isActiveJob(other.getId(), next.jobId())).thenReturn(true);
        when(programmingExerciseRepository.findWithAllParticipationsById(other.getId())).thenReturn(Optional.of(other));
        var deadline = mock(ScheduledFuture.class);
        var heartbeat = mock(ScheduledFuture.class);
        Mockito.doReturn(deadline, mock(ScheduledFuture.class)).when(taskScheduler).schedule(any(Runnable.class), any(Instant.class));
        Mockito.doReturn(heartbeat, mock(ScheduledFuture.class)).when(taskScheduler).scheduleWithFixedDelay(any(Runnable.class), any(Duration.class));
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenReturn(outcome, outcomeWith(AgentLoopResult.Status.ERROR, null));
        when(jobService.awaitApproval(eq(event), any(), any(), any())).thenAnswer(invocation -> {
            assertThat(invocation.getArgument(1, ExerciseRefinementPreviewDTO.class).expiresAt()).isEqualTo(event.deadlineAt());
            invocation.getArgument(2, Runnable.class).run();
            pending.countDown();
            return decision.await(20, TimeUnit.SECONDS) && !invocation.getArgument(3, BooleanSupplier.class).getAsBoolean();
        });
        Mockito.doAnswer(invocation -> {
            finished.countDown();
            return null;
        }).when(generationBudgetService).releaseReservation("budget");
        try {
            var generation = generations.submit(() -> taskService.runAsync(event));
            assertThat(pending.await(5, TimeUnit.SECONDS)).isTrue();
            generation.get(5, TimeUnit.SECONDS);
            await().atMost(Duration.ofSeconds(5)).until(() -> generations.getActiveCount() == 0);
            generations.submit(() -> taskService.runAsync(next)).get(5, TimeUnit.SECONDS);
            verify(orchestrator).generate(eq(other), any(), any(), any(), any(), any(), any());
            verify(jobService, never()).clearJob(EXERCISE_ID, JOB_ID);
            verify(jobService, never()).enterNonCancellablePhase(EXERCISE_ID, JOB_ID);
            verify(generationBudgetService, never()).releaseReservation("budget");
            verify(deadline, never()).cancel(false);
            verify(heartbeat, never()).cancel(false);

            when(jobService.isCancelled(JOB_ID)).thenReturn(cancelled);
            decision.countDown();
            assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
            verify(persistenceService, times(cancelled ? 0 : 1)).persist(any(), eq(user), eq(outcome), any(), any(), eq(JOB_ID), eq(GenerationMode.ADAPT), any(), any());
            verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
            verify(jobService).sealTokenAccountingOnWorkerExit(EXERCISE_ID, JOB_ID);
            verify(generationBudgetService).releaseReservation("budget");
            verify(deadline).cancel(false);
            verify(heartbeat).cancel(false);
        }
        finally {
            decision.countDown();
            approvals.shutdown();
            generations.shutdown();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void approvalRejectionKeepsTheProposalInlineUnlessShuttingDown(boolean shuttingDown) throws Exception {
        var guard = new GenerationShutdownGuard();
        var approvals = new HyperionAsyncConfiguration().hyperionApprovalExecutor(1, guard, Duration.ofSeconds(5));
        taskService = taskWithApprovals(guard, approvals);
        var event = scopedRevision();
        var caller = Thread.currentThread();
        var release = new CountDownLatch(1);
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenReturn(verifiedRevision());
        when(jobService.awaitApproval(eq(event), any(), any(), any())).thenAnswer(invocation -> {
            assertThat(Thread.currentThread()).isSameAs(caller);
            invocation.getArgument(2, Runnable.class).run();
            return false;
        });
        try {
            if (shuttingDown) {
                approvals.shutdown();
            }
            else {
                approvals.submit(() -> release.await(10, TimeUnit.SECONDS));
            }
            taskService.runAsync(event);
            verify(jobService, times(shuttingDown ? 0 : 1)).awaitApproval(eq(event), any(), any(), any());
            verify(jobService, never()).enterNonCancellablePhase(EXERCISE_ID, JOB_ID);
            verify(jobService).retainArtifacts(eq(EXERCISE_ID), eq(JOB_ID), eq(user.getLogin()), any());
            verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
            verify(generationBudgetService).releaseReservation("budget");
            assertThat(sentEvents().getLast().type()).isEqualTo(ExerciseGenerationEventDTO.Type.CANCELLED);
        }
        finally {
            release.countDown();
            approvals.shutdown();
        }
    }

    private GenerationStartedEvent scopedRevision() {
        return new GenerationStartedEvent(JOB_ID, user, exercise, "Clarify", GenerationMode.ADAPT, exercise.getProblemStatement(), exercise.getTitle(),
                Instant.now().plusSeconds(60), "budget", null, null, null, ExerciseRefinementScope.STATEMENT);
    }

    private GenerationOutcome verifiedRevision() {
        return outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()), SpecFidelityReport.empty(), Map.of(), "Revised", "");
    }

    private GenerationTaskService taskWithApprovals(GenerationShutdownGuard guard, ThreadPoolTaskExecutor approvals) {
        return new GenerationTaskService(requests, orchestrator, persistenceService, reviewService, websocket, jobService, programmingExerciseRepository,
                auxiliaryRepositoryRepository, generationBudgetService, journal, taskScheduler, ObservationRegistry.NOOP, Duration.ofMinutes(30), 250_000, Duration.ofSeconds(15),
                guard, HyperionAgentProperties.DEFAULT_CACHED_INPUT_TOKEN_WEIGHT, null, approvals);
    }

    @Test
    void originalSourceBriefIsForwardedToOrchestration() {
        GenerationOutcome outcome = GenerationOutcome.stopped(
                new Seed(new WorkspaceSnapshot(List.of()), Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY), false, "Run stopped");
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenReturn(outcome);
        GenerationStartedEvent event = new GenerationStartedEvent(JOB_ID, user, exercise, "resolved instruction", GenerationMode.GENERATE, exercise.getProblemStatement(),
                exercise.getTitle(), null, null, "original instructor brief");

        taskService.runAsync(event);

        verify(orchestrator).generate(eq(exercise), eq(event), any(), any(), any(), any(), any());
    }

    private static ChatResponse responseWithTokens(long promptTokens, long completionTokens) {
        return responseWithTokens(promptTokens, completionTokens, null);
    }

    private static ChatResponse responseWithTokens(long promptTokens, long completionTokens, @Nullable Long cachedInputTokens) {
        Usage usage = mock(Usage.class);
        when(usage.getPromptTokens()).thenReturn((int) promptTokens);
        when(usage.getCompletionTokens()).thenReturn((int) completionTokens);
        when(usage.getCacheReadInputTokens()).thenReturn(cachedInputTokens);
        ChatResponseMetadata metadata = mock(ChatResponseMetadata.class);
        when(metadata.getUsage()).thenReturn(usage);
        ChatResponse response = mock(ChatResponse.class);
        when(response.getMetadata()).thenReturn(metadata);
        return response;
    }

    /** The events pushed to the live client, in order. */
    private List<ExerciseGenerationEventDTO> sentEvents() {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(websocket, org.mockito.Mockito.atLeastOnce()).send(eq("instructor1"), eq(EXERCISE_GENERATION_JOB.at(JOB_ID)), captor.capture());
        return captor.getAllValues().stream().filter(ExerciseGenerationEventDTO.class::isInstance).map(ExerciseGenerationEventDTO.class::cast).toList();
    }

    @Test
    void mixedProgressAndFileChanges_arePushedInProductionOrderOnTheSameStream() {
        GenerationOutcome outcome = outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()));
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            @SuppressWarnings("unchecked")
            Consumer<String> progress = invocation.getArgument(3);
            @SuppressWarnings("unchecked")
            Consumer<GenerationFileUpdate> fileChangeSink = invocation.getArgument(4);
            progress.accept("planning files");
            fileChangeSink.accept(new GenerationFileUpdate(new ExerciseGenerationFileChangeDTO(ExerciseGenerationFileChangeDTO.TYPE, "solution/src/Counter.java",
                    ExerciseGenerationFileChangeDTO.REPOSITORY_SOLUTION, ExerciseGenerationFileChangeDTO.ACTION_EDIT, 1, Instant.now()), "class Counter {}"));
            progress.accept("running verifier");
            return outcome;
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(websocket, Mockito.atLeastOnce()).send(eq("instructor1"), eq(EXERCISE_GENERATION_JOB.at(JOB_ID)), captor.capture());
        assertThat(captor.getAllValues()).extracting(message -> {
            if (message instanceof ExerciseGenerationEventDTO event) {
                return event.type().name();
            }
            if (message instanceof ExerciseGenerationFileChangeDTO) {
                return "FILE_CHANGE";
            }
            return message.getClass().getSimpleName();
        }).containsSubsequence("STARTED", "PROGRESS", "FILE_CHANGE", "PROGRESS", "PROGRESS", "DONE");
    }

    @Test
    void rejectedFileChange_isNotBroadcast() {
        ExerciseGenerationFileChangeDTO fileChange = ExerciseGenerationFileChangeDTO.of("solution/src/Counter.java", ExerciseGenerationFileChangeDTO.ACTION_EDIT, 1);
        when(jobService.recordFileUpdate(eq(EXERCISE_ID), eq(JOB_ID), any())).thenReturn(false);
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            @SuppressWarnings("unchecked")
            Consumer<GenerationFileUpdate> fileChangeSink = invocation.getArgument(4);
            fileChangeSink.accept(new GenerationFileUpdate(fileChange, "class Counter {}"));
            return GenerationOutcome.stopped(new Seed(new WorkspaceSnapshot(List.of()), Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY),
                    true, "Run stopped");
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(websocket, Mockito.atLeastOnce()).send(eq("instructor1"), eq(EXERCISE_GENERATION_JOB.at(JOB_ID)), captor.capture());
        assertThat(captor.getAllValues()).doesNotContain(fileChange);
        verify(jobService).recordFileUpdate(eq(EXERCISE_ID), eq(JOB_ID), any());
    }

    @Test
    void exerciseConvertedToFutureExamDuringGenerationIsNotSaved() {
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            var exam = new de.tum.cit.aet.artemis.exam.domain.Exam();
            exam.setStartDate(ZonedDateTime.now().plusDays(2));
            var group = new de.tum.cit.aet.artemis.exam.domain.ExerciseGroup();
            group.setExam(exam);
            exercise.setExerciseGroup(group);
            return outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()));
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "Create a stack exercise", GenerationMode.GENERATE));

        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        verify(journal, never()).beforeMutation(anyString(), any(), any(), any(), anyString());
        assertThat(sentEvents().getLast().type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
    }

    @Test
    void mechanicallyVerifiedRun_persistsExactlyOnce() {
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any())).thenAnswer(invocation -> {
            Runnable beforeDurableMutation = invocation.getArgument(8);
            beforeDurableMutation.run();
            return new GenerationPersistenceService.PersistResult(Map.of(), Map.of(RepositoryType.SOLUTION, "solution-commit"), exercise.getProblemStatement(), exercise.getTitle(),
                    "main", true, null, GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY);
        });
        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));

        verify(jobService).enterNonCancellablePhase(EXERCISE_ID, JOB_ID);
        var order = Mockito.inOrder(orchestrator, persistenceService);
        order.verify(persistenceService).persist(eq(exercise), eq(user), any(GenerationOutcome.class), any(), any(), eq(JOB_ID), eq(GenerationMode.GENERATE), any(), any());
        verify(journal).beforeMutation(eq(JOB_ID), any(), eq(user), any(), any());
        verify(journal).afterMutation(eq(JOB_ID), any(), eq(user), any());
        verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
        List<ExerciseGenerationEventDTO> events = sentEvents();
        assertThat(events.stream().map(ExerciseGenerationEventDTO::type)).startsWith(ExerciseGenerationEventDTO.Type.STARTED).endsWith(ExerciseGenerationEventDTO.Type.DONE);
        ExerciseGenerationEventDTO terminal = events.getLast();
        assertThat(terminal.completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.SUCCESS);
        assertThat(terminal.verdict().mechanicallyVerified()).isTrue();
        assertThat(terminal.liveExerciseChanged()).isTrue();
        assertThat(terminal.savedRepositoryCommits()).containsExactlyEntriesOf(Map.of("solution", "solution-commit"));
        assertThat(events).anyMatch(event -> event.type() == ExerciseGenerationEventDTO.Type.PROGRESS);
    }

    @Test
    void mechanicallyVerifiedRun_recordsTheCapturedSpecDocumentAsSoonAsTheOutcomeLands() {
        GenerationOutcome outcome = outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()), SpecFidelityReport.empty(), Map.of(), "",
                "## Rules\n- R1: computes");

        run(GenerationMode.GENERATE, outcome);

        verify(jobService).recordSpecDocument(EXERCISE_ID, JOB_ID, "## Rules\n- R1: computes");
    }

    @Test
    void run_withoutACapturedSpecDocument_neverRecordsOne() {
        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.CANCELLED, null));

        verify(jobService, never()).recordSpecDocument(anyLong(), anyString(), any());
    }

    @Test
    void unsavedRunThatProducedFiles_retainsThemForInspectionWithoutTouchingTheExercise() {
        GenerationOutcome outcome = outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(false, true, false, 0, List.of()), SpecFidelityReport.empty(),
                Map.of(RepositoryType.SOLUTION, Map.of("src/Stack.java", "class Stack {}")), "# Bounded stack", "## Rules\n- R1: push then pop");

        run(GenerationMode.GENERATE, outcome);

        ArgumentCaptor<ExerciseGenerationRetainedArtifactsDTO> retained = ArgumentCaptor.forClass(ExerciseGenerationRetainedArtifactsDTO.class);
        verify(jobService).retainArtifacts(eq(EXERCISE_ID), eq(JOB_ID), eq(user.getLogin()), retained.capture());
        assertThat(retained.getValue().files()).singleElement().satisfies(file -> assertThat(file.path()).isEqualTo("src/Stack.java"));
        assertThat(retained.getValue().problemStatement()).isEqualTo("# Bounded stack");
        assertThat(retained.getValue().specDocument()).contains("push then pop");
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        assertThat(sentEvents().getLast().type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(sentEvents().getLast().liveExerciseChanged()).isNotEqualTo(Boolean.TRUE);
    }

    @Test
    void sealingFailureAfterASuccessfulSave_stillReleasesTheSlotAndBudget() {
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any()))
                .thenReturn(new GenerationPersistenceService.PersistResult(Map.of(), Map.of(RepositoryType.SOLUTION, "solution-commit"), exercise.getProblemStatement(),
                        exercise.getTitle(), "main", true, null, GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY));
        Mockito.doThrow(new IllegalStateException("accounting store unavailable")).when(jobService).sealTokenAccountingOnWorkerExit(EXERCISE_ID, JOB_ID);
        GenerationOutcome outcome = outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()), SpecFidelityReport.empty(),
                Map.of(RepositoryType.SOLUTION, Map.of("src/Stack.java", "class Stack {}")), "# Bounded stack", "");

        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> run(GenerationMode.GENERATE, outcome)).withMessage("accounting store unavailable");

        verify(persistenceService).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
        verify(generationBudgetService).releaseReservation(null);
    }

    @Test
    void savedRunWithoutAVersionCannotSupplyTeachingEvidence() {
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any()))
                .thenReturn(new GenerationPersistenceService.PersistResult(Map.of(), Map.of(RepositoryType.SOLUTION, "solution-commit"), exercise.getProblemStatement(),
                        exercise.getTitle(), "main", true, null, GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY));
        GenerationOutcome outcome = outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()), SpecFidelityReport.empty(),
                Map.of(RepositoryType.SOLUTION, Map.of("src/Stack.java", "class Stack {}")), "# Bounded stack", "");

        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenReturn(outcome);
        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "resolved", GenerationMode.GENERATE, null, null, null, null, "Bounded stack"));

        verify(jobService, never()).retainArtifacts(anyLong(), anyString(), anyString(), any());
    }

    @Test
    void advisoryRetentionFailureCannotChangeTheSavedOutcome() {
        var outcome = outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 1, List.of()), SpecFidelityReport.empty(), Map.of(), "# Stack", "");
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenReturn(outcome);
        Mockito.doThrow(new IllegalStateException("store unavailable")).when(jobService).retainArtifacts(anyLong(), anyString(), anyString(), any());

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "resolved", GenerationMode.GENERATE, null, null, null, null, "Bounded stack"));

        verify(jobService).retainArtifacts(eq(EXERCISE_ID), eq(JOB_ID), eq(user.getLogin()), any());
        assertThat(sentEvents().getLast().completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.SUCCESS);
    }

    @Test
    void teachingEvidenceUsesTheFinalVersionAndOnlyVisibleAssessedTemplateFailures() {
        var files = new ArrayList<WorkspaceFile>();
        String statement = "[task][Bounded push](testPush,testHidden,testZero,testUnknown,testMissingFailure)";
        files.add(new WorkspaceFile("problem-statement.md", statement.getBytes(StandardCharsets.UTF_8), false));
        files.add(new WorkspaceFile("test-plan.json", """
                {"tests":[
                    {"name":"testPush","seam":"S2","seamWeightTier":2,"visibility":"ALWAYS"},
                    {"name":"testHidden","seam":"S2","seamWeightTier":2,"visibility":"AFTER_DUE_DATE"},
                    {"name":"testZero","seamWeightTier":0,"purpose":"PRESERVATION","visibility":"ALWAYS"},
                    {"name":"testMissingFailure","seam":"S2","seamWeightTier":1,"visibility":"ALWAYS"}
                ]}
                """.getBytes(StandardCharsets.UTF_8), false));
        var snapshot = new WorkspaceSnapshot(files);
        var failures = List.of("testPush", "testHidden", "testZero", "testUnknown").stream().map(name -> new VerificationResult.TestFailureEvidence(name, "private")).toList();
        var output = new GenerationOutput(snapshot, new VerificationResult(true, true, true, 5, List.of(), failures), snapshot.sha256(), SpecFidelityReport.empty(), "RUN_FAILED",
                null, GenerationOutput.AccountingState.INCOMPLETE, "default");
        var outcome = GenerationOutcome.received(output,
                new Seed(new WorkspaceSnapshot(List.of()), Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY), false);
        var assessed = new GenerationGrading.Grading(1.0, Visibility.ALWAYS, null);
        var saved = new GenerationGrading.Snapshot(Map.of("testPush", assessed, "testHidden", new GenerationGrading.Grading(2.0, Visibility.AFTER_DUE_DATE, null), "testZero",
                new GenerationGrading.Grading(0.0, Visibility.ALWAYS, null), "testMissingFailure", assessed));
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any()))
                .thenReturn(new GenerationPersistenceService.PersistResult(Map.of(), Map.of(RepositoryType.SOLUTION, "solution-commit"), "[task][Bounded push](<testid>1</testid>)",
                        exercise.getTitle(), "main", true, 17L, GenerationGrading.Snapshot.EMPTY, saved));
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenReturn(outcome);

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "resolved", GenerationMode.GENERATE, null, null, null, null, "Students implement bounded push."));

        var retained = ArgumentCaptor.forClass(ExerciseGenerationRetainedArtifactsDTO.class);
        verify(jobService).retainArtifacts(eq(EXERCISE_ID), eq(JOB_ID), eq(user.getLogin()), retained.capture());
        assertThat(retained.getValue().problemStatement()).isEqualTo(statement);
        assertThat(retained.getValue().savedExerciseVersionId()).isEqualTo(sentEvents().getLast().savedExerciseVersionId()).isEqualTo(17L);
        assertThat(retained.getValue().assessedTests()).containsExactlyEntriesOf(Map.of("testPush", "S2"));
    }

    @Test
    void unsavedRunThatProducedNothing_retainsNothing() {
        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.CANCELLED, null));

        verify(jobService, never()).retainArtifacts(anyLong(), anyString(), anyString(), any());
    }

    @Test
    void heartbeatFailure_doesNotSuppressLaterHeartbeatAttempts() {
        ArgumentCaptor<Runnable> heartbeat = ArgumentCaptor.forClass(Runnable.class);
        when(jobService.heartbeat(EXERCISE_ID, JOB_ID)).thenThrow(new IllegalStateException("cluster temporarily unavailable")).thenReturn(true);
        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.CANCELLED, null));
        verify(taskScheduler).scheduleWithFixedDelay(heartbeat.capture(), any(java.time.Duration.class));

        assertThatCode(heartbeat.getValue()::run).doesNotThrowAnyException();
        assertThatCode(heartbeat.getValue()::run).doesNotThrowAnyException();

        verify(jobService, Mockito.times(2)).heartbeat(EXERCISE_ID, JOB_ID);
        verify(jobService).requestSystemCancellation(eq(EXERCISE_ID), eq(JOB_ID), argThat(message -> message.contains("lost ownership")));
    }

    @Test
    void heartbeatOwnershipValidationException_abortsBeforePersistenceOrReviewAttachment() {
        ArgumentCaptor<Runnable> heartbeat = ArgumentCaptor.forClass(Runnable.class);
        when(jobService.heartbeat(EXERCISE_ID, JOB_ID)).thenThrow(new IllegalStateException("cluster temporarily unavailable"));
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            verify(taskScheduler).scheduleWithFixedDelay(heartbeat.capture(), any(java.time.Duration.class));
            heartbeat.getValue().run();
            BooleanSupplier shouldCancel = invocation.getArgument(2);
            assertThat(shouldCancel.getAsBoolean()).isTrue();
            return GenerationOutcome.stopped(new Seed(new WorkspaceSnapshot(List.of()), Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY),
                    true, "Run stopped");
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.CANCELLED);
        assertThat(terminal.message()).contains("lost ownership");
        verify(jobService).requestSystemCancellation(eq(EXERCISE_ID), eq(JOB_ID), argThat(message -> message.contains("lost ownership")));
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        verify(reviewService, never()).attachFindings(any(), any(), any());
        verify(journal, never()).afterMutation(anyString(), any(), any(), any());
    }

    @Test
    void persistenceOwnershipValidationException_abortsWithoutReviewAttachment() {
        when(jobService.isOwnedActiveJob(EXERCISE_ID, JOB_ID)).thenThrow(new IllegalStateException("cluster temporarily unavailable"));
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any())).thenAnswer(invocation -> {
            BooleanSupplier stillOwnsMutationSlot = invocation.getArgument(7);
            assertThat(stillOwnsMutationSlot.getAsBoolean()).isFalse();
            throw new IllegalStateException("ownership guard closed");
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(terminal.message()).contains("ownership");
        verify(jobService).requestSystemCancellation(eq(EXERCISE_ID), eq(JOB_ID), argThat(message -> message.contains("lost ownership")));
        verify(reviewService, never()).attachFindings(any(), any(), any());
        verify(journal, never()).afterMutation(anyString(), any(), any(), any());
    }

    @Test
    void incompletePersistenceWithOwnershipLoss_reportsPartialAndSkipsReviewAttachment() {
        ArgumentCaptor<Runnable> heartbeat = ArgumentCaptor.forClass(Runnable.class);
        when(jobService.heartbeat(EXERCISE_ID, JOB_ID)).thenThrow(new IllegalStateException("cluster temporarily unavailable"));
        when(programmingExerciseRepository.isUnreleasedAndWithoutStudentParticipations(EXERCISE_ID)).thenReturn(true);
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            verify(taskScheduler).scheduleWithFixedDelay(heartbeat.capture(), any(java.time.Duration.class));
            return outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()));
        });
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any())).thenAnswer(invocation -> {
            BooleanSupplier stillOwnsMutationSlot = invocation.getArgument(7);
            assertThat(stillOwnsMutationSlot.getAsBoolean()).isTrue();
            Runnable beforeDurableMutation = invocation.getArgument(8);
            beforeDurableMutation.run();
            heartbeat.getValue().run();
            throw new GenerationIncompleteException("live save did not complete", new IllegalStateException());
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.DONE);
        assertThat(terminal.completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.PARTIAL);
        assertThat(terminal.liveExerciseChanged()).isTrue();
        assertThat(terminal.message()).contains("Saving did not complete", "manual review is required");
        verify(journal, never()).afterMutation(anyString(), any(), any(), any());
        verify(reviewService, never()).attachFindings(any(), any(), any());
        verify(journal).beforeMutation(eq(JOB_ID), any(), eq(user), any(), any());
    }

    @ParameterizedTest(name = "post-save continuation stops at {0}")
    @EnumSource(PostSaveStop.class)
    void postSaveContinuationLoss_stopsLaterSideEffectsAndRequiresManualReview(PostSaveStop stop) {
        ArgumentCaptor<Runnable> heartbeat = ArgumentCaptor.forClass(Runnable.class);
        ArgumentCaptor<Runnable> deadline = ArgumentCaptor.forClass(Runnable.class);
        when(programmingExerciseRepository.isUnreleasedAndWithoutStudentParticipations(EXERCISE_ID)).thenReturn(true);
        if (stop == PostSaveStop.OWNERSHIP_BEFORE_BASELINE) {
            when(jobService.isOwnedActiveJob(EXERCISE_ID, JOB_ID)).thenReturn(true, false);
        }
        if (stop == PostSaveStop.HEARTBEAT_BEFORE_BASELINE || stop == PostSaveStop.HEARTBEAT_BEFORE_SUCCESS) {
            when(jobService.heartbeat(EXERCISE_ID, JOB_ID)).thenThrow(new IllegalStateException("cluster temporarily unavailable"));
        }
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            verify(taskScheduler).schedule(deadline.capture(), any(java.time.Instant.class));
            verify(taskScheduler).scheduleWithFixedDelay(heartbeat.capture(), any(java.time.Duration.class));
            return outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()));
        });
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any())).thenAnswer(invocation -> {
            BooleanSupplier stillOwnsMutationSlot = invocation.getArgument(7);
            assertThat(stillOwnsMutationSlot.getAsBoolean()).isTrue();
            if (stop == PostSaveStop.HEARTBEAT_BEFORE_BASELINE) {
                heartbeat.getValue().run();
            }
            return new GenerationPersistenceService.PersistResult(Map.of(), Map.of(), exercise.getProblemStatement(), exercise.getTitle(), "main", true, null,
                    GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY);
        });
        org.mockito.Mockito.doAnswer(invocation -> ((GenerationPersistenceService.PersistResult) invocation.getArgument(3)).savedExerciseVersionId()).when(journal)
                .afterMutation(anyString(), any(), any(), any());
        when(reviewService.attachFindings(any(), any(), any())).thenAnswer(invocation -> {
            if (stop == PostSaveStop.HEARTBEAT_BEFORE_SUCCESS) {
                heartbeat.getValue().run();
            }
            return 0;
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.DONE);
        assertThat(terminal.completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.PARTIAL);
        assertThat(terminal.liveExerciseChanged()).isTrue();
        assertThat(terminal.message()).contains("save may already have completed", "manual review is required");
        switch (stop) {
            case HEARTBEAT_BEFORE_BASELINE, OWNERSHIP_BEFORE_BASELINE -> {
                verify(journal, never()).afterMutation(anyString(), any(), any(), any());
                verify(reviewService, never()).attachFindings(any(), any(), any());
            }
            case HEARTBEAT_BEFORE_SUCCESS -> {
                verify(journal).afterMutation(eq(JOB_ID), any(), eq(user), any());
                verify(reviewService).attachFindings(any(), any(), any());
            }
        }
    }

    @Test
    void mechanicallyVerifiedRun_usesStartTimeProblemStatementAndTitleAsPersistenceGuard() {
        exercise.setProblemStatement("Original problem statement");
        exercise.setTitle("Original title");
        GenerationStartedEvent event = new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.ADAPT);
        exercise.setProblemStatement("Manual edit while Hyperion was running");
        exercise.setTitle("Manual title edit while Hyperion was running");
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any()))
                .thenReturn(new GenerationPersistenceService.PersistResult(Map.of(RepositoryType.SOLUTION, "head-sha"), Map.of(RepositoryType.SOLUTION, "post-head-sha"),
                        "Persisted statement", "Persisted title", "release", true, null, GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY));
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));

        taskService.runAsync(event);

        verify(persistenceService).persist(eq(exercise), eq(user), any(GenerationOutcome.class), eq("Original problem statement"), eq("Original title"), eq(JOB_ID),
                eq(GenerationMode.ADAPT), any(), any());
        verify(journal).afterMutation(eq(JOB_ID), any(), eq(user), any());
        assertThat(sentEvents().getLast().message()).contains("adapted and saved").doesNotContain("generated and saved");
    }

    @Test
    void mechanicallyVerifiedRun_describesAdvisoryReviewNotesInPlainLanguage() {
        SpecFidelityReport report = new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.MISSING_WORKED_EXAMPLE, "rollback interaction",
                "A worked example would clarify how rollback preserves the previous state.")));
        when(reviewService.attachFindings(any(), any(), any(), anyLong(), anyMap())).thenReturn(1);

        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()), report));

        assertThat(sentEvents().getLast().completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.SUCCESS);
        assertThat(sentEvents().getLast().liveExerciseChanged()).isTrue();
        assertThat(sentEvents().getLast().message()).contains("1 review note was added").doesNotContain("spec-fidelity").doesNotContain("note(s)");
        verify(persistenceService).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        verify(reviewService).attachFindings(eq(exercise), eq(user), eq(report), eq(17L), eq(Map.of(RepositoryType.SOLUTION, "solution-commit")));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value = SpecFidelityReport.Kind.class, names = { "QUALITY_REVIEW_UNAVAILABLE", "EXECUTABLE_WEAK_TEST_ORACLE",
            "EXECUTABLE_EVIDENCE_UNAVAILABLE" })
    void mechanicallyVerifiedRunWithBlockingQualityFinding_persistsLiveForInstructorReview(SpecFidelityReport.Kind kind) {
        SpecFidelityReport report = new SpecFidelityReport(
                List.of(new SpecFidelityReport.Finding(kind, "Assessment requires review", "Executed grading defect or missing quality evidence.")));
        when(reviewService.attachFindings(any(), any(), any(), anyLong(), anyMap())).thenReturn(1);

        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()), report));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.NEEDS_REVIEW);
        assertThat(terminal.liveExerciseChanged()).isTrue();
        assertThat(terminal.savedExerciseVersionId()).isEqualTo(17L);
        assertThat(terminal.message()).contains("saved", "instructor review", "1 review note");
        verify(persistenceService).persist(any(), any(), any(), any(), any(), eq(JOB_ID), eq(GenerationMode.GENERATE), any(), any());
        verify(journal).afterMutation(eq(JOB_ID), any(), eq(user), any());
        verify(reviewService).attachFindings(eq(exercise), eq(user), eq(report), eq(17L), eq(Map.of(RepositoryType.SOLUTION, "solution-commit")));
    }

    @Test
    void blockingReviewWithoutExactSavedVersionKeepsExerciseVisibleAndDoesNotAttachToLatestVersion() {
        SpecFidelityReport report = SpecFidelityReport.qualityReviewUnavailable("The reviewer returned no usable verdict.");
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any()))
                .thenReturn(new GenerationPersistenceService.PersistResult(Map.of(), Map.of(RepositoryType.SOLUTION, "solution-commit"), exercise.getProblemStatement(),
                        exercise.getTitle(), "main", true, null, GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY));

        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()), report));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.NEEDS_REVIEW);
        assertThat(terminal.liveExerciseChanged()).isTrue();
        assertThat(terminal.message()).contains("saved", "Review notes could not be attached", "inspect the generated exercise manually");
        verify(reviewService, never()).attachFindings(any(), any(), any());
        verify(reviewService, never()).attachFindings(any(), any(), any(), anyLong(), anyMap());
    }

    @Test
    void mechanicallyVerifiedRun_whenIncompletePersistWasFullyCompensated_reportsErrorAfterInvalidatingPreviousBaseline() {
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any())).thenAnswer(invocation -> {
            Runnable beforeDurableMutation = invocation.getArgument(8);
            beforeDurableMutation.run();
            throw new GenerationIncompleteException("already-committed repositories were reverted", new RuntimeException(), false, Map.of());
        });

        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(terminal.message()).contains("could not be saved", "All changes were reverted");
        verify(jobService, never()).retainIncompleteGenerationSlot(anyLong(), anyString());
        verify(generationBudgetService).releaseReservation(null);
        assertThat(terminal.completionStatus()).isNull();
        assertThat(terminal.verdict()).isNull();
        assertThat(terminal.liveExerciseChanged()).isNull();
        assertThat(terminal.savedRepositoryCommits()).isNull();
        assertThat(terminal.savedExerciseVersionId()).isNull();
        verify(journal).beforeMutation(eq(JOB_ID), any(), eq(user), any(), any());
    }

    @Test
    void incompleteFinalizationReportsTheExactSavedRepositoryCommits() {
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any())).thenAnswer(invocation -> {
            Runnable beforeDurableMutation = invocation.getArgument(8);
            beforeDurableMutation.run();
            throw new GenerationIncompleteException("version failed", new RuntimeException(), true,
                    Map.of(RepositoryType.SOLUTION, "solution-commit", RepositoryType.TESTS, "tests-commit"));
        });

        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.PARTIAL);
        assertThat(terminal.liveExerciseChanged()).isTrue();
        assertThat(terminal.savedRepositoryCommits()).containsExactlyInAnyOrderEntriesOf(Map.of("solution", "solution-commit", "tests", "tests-commit"));
        verify(jobService).retainIncompleteGenerationSlot(EXERCISE_ID, JOB_ID);
        verify(jobService, never()).clearJob(EXERCISE_ID, JOB_ID);
        verify(generationBudgetService).releaseReservation(null);
        verify(journal).beforeMutation(eq(JOB_ID), any(), eq(user), any(), any());
    }

    @Test
    void noOpPersist_reportsHonestlyWithoutRecordingABaselineOrAttachingReviewFindings() {
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any())).thenAnswer(invocation -> {
            // A no-op persist never reaches a durable mutation, so it never invokes the callback; the sibling branch that does is covered by
            // mechanicallyVerifiedRun_persistsExactlyOnce.
            Runnable beforeDurableMutation = invocation.getArgument(8);
            assertThat(beforeDurableMutation).isNotNull();
            return new GenerationPersistenceService.PersistResult(Map.of(), Map.of(), exercise.getProblemStatement(), exercise.getTitle(), "main", false, null,
                    GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY);
        });

        run(GenerationMode.ADAPT, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.DONE);
        assertThat(terminal.completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.SUCCESS);
        assertThat(terminal.liveExerciseChanged()).isFalse();
        assertThat(terminal.message()).contains("No changes were needed");
        assertThat(terminal.savedRepositoryCommits()).isNullOrEmpty();
        verify(journal, never()).afterMutation(anyString(), any(), any(), any());
        verify(journal, never()).beforeMutation(anyString(), any(), any(), any(), any());
        verify(reviewService, never()).attachFindings(any(), any(), any());
    }

    @Test
    void noOpPersist_preservesBlockingReviewVerdictAndAttachesFindingsToTheCurrentExercise() {
        SpecFidelityReport report = SpecFidelityReport.qualityReviewUnavailable("The reviewer returned no usable verdict.");
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any())).thenReturn(new GenerationPersistenceService.PersistResult(Map.of(),
                Map.of(), exercise.getProblemStatement(), exercise.getTitle(), "main", false, null, GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY));
        when(reviewService.attachFindings(exercise, user, report)).thenReturn(1);

        run(GenerationMode.ADAPT, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()), report));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.DONE);
        assertThat(terminal.completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.NEEDS_REVIEW);
        assertThat(terminal.liveExerciseChanged()).isFalse();
        assertThat(terminal.message()).contains("No changes were needed", "instructor review", "1 review note");
        verify(reviewService).attachFindings(exercise, user, report);
        verify(journal, never()).afterMutation(anyString(), any(), any(), any());
    }

    @Test
    void testPlanOnlyPersistIsReportedAsALiveChangeWhenItCreatesAnExerciseVersion() {
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any())).thenReturn(new GenerationPersistenceService.PersistResult(Map.of(),
                Map.of(), exercise.getProblemStatement(), exercise.getTitle(), "main", false, 23L, GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY));

        run(GenerationMode.ADAPT, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.SUCCESS);
        assertThat(terminal.liveExerciseChanged()).isTrue();
        assertThat(terminal.savedExerciseVersionId()).isEqualTo(23L);
        assertThat(terminal.message()).contains("adapted and saved").doesNotContain("No changes were needed");
        verify(journal).afterMutation(eq(JOB_ID), any(), eq(user), any());
    }

    @Test
    void mechanicallyVerifiedRun_whenRecoveryRecordFails_reportsPartialInsteadOfClaimingSuccess() {
        org.mockito.Mockito.doThrow(new GenerationIncompleteException("version link failed", new IllegalStateException())).when(journal).afterMutation(anyString(), any(), any(),
                any());

        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.PARTIAL);
        assertThat(terminal.liveExerciseChanged()).isTrue();
        assertThat(terminal.message()).contains("save may already have completed", "manual review");
    }

    @Test
    void gradingConflictExplainsHowToPrepareAFreshProposal() {
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any())).thenThrow(new GenerationGrading.GradingConflictException());
        run(GenerationMode.ADAPT, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));
        var terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(terminal.message()).contains("Grading changed", "Nothing was saved", "request a new revision");
    }

    @Test
    void mechanicallyVerifiedRun_whenSavingFailsBeforeLiveMutation_reportsErrorWithoutClaimingMutation() {
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any())).thenThrow(new IllegalStateException("metadata changed"));

        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(terminal.message()).contains("passed verification", "could not be saved", "Nothing was changed").doesNotContain("metadata changed");
        verify(reviewService, never()).attachFindings(any(), any(), any());
    }

    @Test
    void mechanicallyVerifiedAdaptRun_recordsExactPersistedMetadataWithoutARacyReload() {
        ProgrammingExercise exerciseToPersist = new ProgrammingExercise();
        exerciseToPersist.setId(EXERCISE_ID);
        exerciseToPersist.setReleaseDate(ZonedDateTime.now().plusDays(1));
        exerciseToPersist.setProblemStatement("Original problem statement");
        exerciseToPersist.setTitle("Original title");

        when(programmingExerciseRepository.findWithAllParticipationsById(EXERCISE_ID)).thenReturn(Optional.of(exercise), Optional.of(exerciseToPersist));
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any()))
                .thenReturn(new GenerationPersistenceService.PersistResult(Map.of(RepositoryType.SOLUTION, "head-sha"), Map.of(RepositoryType.SOLUTION, "post-head-sha"),
                        "Exact persisted statement", "Exact persisted title", "release", true, null, GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY));
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.ADAPT));

        verify(persistenceService).persist(eq(exerciseToPersist), eq(user), any(GenerationOutcome.class), any(), any(), eq(JOB_ID), eq(GenerationMode.ADAPT), any(), any());
        verify(journal).afterMutation(eq(JOB_ID), any(), eq(user), any());
        verify(reviewService).attachFindings(eq(exerciseToPersist), eq(user), any());
    }

    @Test
    void mechanicallyVerifiedRun_doesNotReportFailureAfterPersistenceSucceeded() {
        when(programmingExerciseRepository.findWithAllParticipationsById(EXERCISE_ID)).thenReturn(Optional.of(exercise), Optional.of(exercise));
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any())).thenReturn(new GenerationPersistenceService.PersistResult(Map.of(),
                Map.of(), exercise.getProblemStatement(), exercise.getTitle(), "main", true, null, GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY));

        run(GenerationMode.ADAPT, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));

        verify(journal).afterMutation(eq(JOB_ID), any(), eq(user), any());
        assertThat(sentEvents().getLast().type()).isEqualTo(ExerciseGenerationEventDTO.Type.DONE);
    }

    @Test
    void mechanicallyRejectedRun_emitsErrorAndPersistsNothing() {
        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(false, false, true, 3, List.of("solution failed"))));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(terminal.message()).contains("did not pass mechanical verification", "Nothing was saved", "solution failed");
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        verify(jobService, never()).enterNonCancellablePhase(EXERCISE_ID, JOB_ID);
    }

    @Test
    void completedRun_thatLostOwnershipBeforePersistence_emitsErrorAndDoesNotSave() {
        when(jobService.enterNonCancellablePhase(EXERCISE_ID, JOB_ID)).thenReturn(false);

        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(terminal.message()).contains("job ownership was lost");
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        verify(reviewService, never()).attachFindings(any(), any(), any());
        verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
    }

    @Test
    void completedRun_thatWasAlreadyCancelledWhenEnteringTheNonCancellablePhase_reportsCancelledAndDoesNotSave() {
        // enterNonCancellablePhase returns false for two reasons; when the job-map lock resolved a cancel-first race the run is cancelled, not a save failure.
        when(jobService.enterNonCancellablePhase(EXERCISE_ID, JOB_ID)).thenReturn(false);
        when(jobService.isCancelled(JOB_ID)).thenReturn(true);

        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.CANCELLED);
        assertThat(terminal.message()).contains("cancelled", "Nothing was changed");
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        verify(reviewService, never()).attachFindings(any(), any(), any());
        verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
    }

    @Test
    void staleAsyncWorkerStart_emitsCancelledWithoutReloadingOrDispatchingWorker() {
        when(jobService.isActiveJob(EXERCISE_ID, JOB_ID)).thenReturn(false);

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.CANCELLED);
        assertThat(terminal.message()).contains("superseded or expired");
        assertThat(terminal.terminationReason()).isEqualTo(ExerciseGenerationEventDTO.TerminationReason.NOT_STARTED);
        verify(programmingExerciseRepository, never()).findWithAllParticipationsById(EXERCISE_ID);
        verify(orchestrator, never()).generate(any(), any(), any(), any(), any(), any(), any());
        verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
    }

    @Test
    void admissionDeadlineExpiredBeforeAsyncWorkerStarts_emitsCancelledWithoutReloadingOrDispatchingWorker() {
        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE, exercise.getProblemStatement(), exercise.getTitle(),
                java.time.Instant.now().minusSeconds(1)));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.CANCELLED);
        assertThat(terminal.message()).contains("time limit");
        assertThat(terminal.terminationReason()).isEqualTo(ExerciseGenerationEventDTO.TerminationReason.DEADLINE_EXCEEDED);
        verify(programmingExerciseRepository, never()).findWithAllParticipationsById(EXERCISE_ID);
        verify(orchestrator, never()).generate(any(), any(), any(), any(), any(), any(), any());
        verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
    }

    @Test
    void budgetExhaustedMechanicallyRejectedRun_emitsErrorAndDestroysSession() {
        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.BUDGET_EXHAUSTED, new VerificationResult(false, false, true, 3, List.of("template passed a graded test"))));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(terminal.message()).contains("Nothing was saved", "template passed a graded test");
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
    }

    @Test
    void verifiedAdaptationWithBlockingScopeFinding_savesCanonicalVersionForInstructorReview() {
        SpecFidelityReport report = new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.UNREQUESTED_ADAPTATION_CHANGE,
                "solution removed displayName", "The feedback required preserving displayName.")));
        when(reviewService.attachFindings(any(), any(), any(), anyLong(), anyMap())).thenReturn(1);

        run(GenerationMode.ADAPT, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()), report));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.NEEDS_REVIEW);
        assertThat(terminal.verdict().mechanicallyVerified()).isTrue();
        assertThat(terminal.liveExerciseChanged()).isTrue();
        assertThat(terminal.message()).contains("adapted and saved", "instructor review", "1 review note");
        verify(persistenceService).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        verify(reviewService).attachFindings(eq(exercise), eq(user), eq(report), eq(17L), eq(Map.of(RepositoryType.SOLUTION, "solution-commit")));
    }

    @Test
    void rejectedAdaptationWithScopeFinding_reportsVerificationFailureAsPrimaryReason() {
        SpecFidelityReport report = new SpecFidelityReport(
                List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.UNREQUESTED_ADAPTATION_CHANGE, "solution added reset()", "The feedback did not request reset().")));
        run(GenerationMode.ADAPT, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(false, false, true, 3, List.of("solution failed")), report));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(terminal.message()).contains("did not pass mechanical verification", "solution failed", "Nothing was saved");
    }

    @Test
    void cancelledRun_emitsCancelled_andPersistsNothing() {
        run(GenerationMode.GENERATE, GenerationOutcome.stopped(
                new Seed(new WorkspaceSnapshot(List.of()), Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY), true, "Run stopped"));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.CANCELLED);
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        verify(reviewService, never()).attachFindings(any(), any(), any());
        verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
    }

    @Test
    void deadlineExceeded_stopsCooperativelyAndDiscardsOnlyWhenNoVerifiedCandidateExists() {
        ArgumentCaptor<Runnable> deadline = ArgumentCaptor.forClass(Runnable.class);
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            BooleanSupplier shouldCancel = invocation.getArgument(2);
            verify(taskScheduler).schedule(deadline.capture(), any(java.time.Instant.class));
            assertThat(shouldCancel.getAsBoolean()).isFalse();
            deadline.getValue().run();
            assertThat(shouldCancel.getAsBoolean()).isTrue();
            return GenerationOutcome.stopped(new Seed(new WorkspaceSnapshot(List.of()), Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY),
                    true, "Run stopped");
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.CANCELLED);
        assertThat(terminal.message()).contains("time limit");
        // The deadline stops the run cooperatively but never force-cancels the job, which would discard a verified checkpoint.
        verify(jobService, never()).requestSystemCancellation(eq(EXERCISE_ID), eq(JOB_ID), anyString());
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
    }

    @Test
    void scopedRevisionDoesNotAnnounceSavingWhenTheDeadlineEndsWithoutApproval() {
        var event = new GenerationStartedEvent(JOB_ID, user, exercise, "Simplify the text", GenerationMode.ADAPT, exercise.getProblemStatement(), exercise.getTitle(),
                Instant.now().plusSeconds(60), null, null, null, null, ExerciseRefinementScope.STATEMENT);
        var deadline = ArgumentCaptor.forClass(Runnable.class);
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            verify(taskScheduler).schedule(deadline.capture(), any(Instant.class));
            deadline.getValue().run();
            return outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()), SpecFidelityReport.empty(), Map.of(), "Revised", "");
        });

        taskService.runAsync(event);

        assertThat(sentEvents()).noneMatch(sent -> sent.message() != null && sent.message().contains("keeping and saving"));
        assertThat(sentEvents().getLast().type()).isEqualTo(ExerciseGenerationEventDTO.Type.CANCELLED);
        verify(jobService, never()).enterNonCancellablePhase(EXERCISE_ID, JOB_ID);
    }

    @Test
    void deadlineExceeded_mechanicallyVerifiedCandidate_isSavedInsteadOfDiscarded() {
        // The deadline stops further model work, but a candidate that already passed verification is paid for and persisting it costs no further provider calls.
        ArgumentCaptor<Runnable> deadline = ArgumentCaptor.forClass(Runnable.class);
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            BooleanSupplier shouldCancel = invocation.getArgument(2);
            verify(taskScheduler).schedule(deadline.capture(), any(java.time.Instant.class));
            assertThat(shouldCancel.getAsBoolean()).isFalse();
            deadline.getValue().run();
            assertThat(shouldCancel.getAsBoolean()).isTrue();
            return outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 1, List.of()));
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        verify(jobService, never()).requestSystemCancellation(eq(EXERCISE_ID), eq(JOB_ID), anyString());
        verify(persistenceService).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        assertThat(sentEvents()).anyMatch(event -> event.message() != null && event.message().contains("time budget was reached; keeping and saving"));
        assertThat(sentEvents().getLast().type()).isNotEqualTo(ExerciseGenerationEventDTO.Type.CANCELLED);
    }

    @Test
    void exerciseBecomingIneligibleDuringPersistence_closesTheMutationGuard() {
        when(jobService.isOwnedActiveJob(EXERCISE_ID, JOB_ID)).thenReturn(true);
        when(programmingExerciseRepository.isUnreleasedAndWithoutStudentParticipations(EXERCISE_ID)).thenReturn(true, false);
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));
        when(persistenceService.persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any())).thenAnswer(invocation -> {
            BooleanSupplier mutationGuard = invocation.getArgument(7);
            assertThat(mutationGuard.getAsBoolean()).isTrue();
            Runnable beforeDurableMutation = invocation.getArgument(8);
            beforeDurableMutation.run();
            assertThat(mutationGuard.getAsBoolean()).isFalse();
            throw new GenerationIncompleteException("exercise became ineligible while saving", new IllegalStateException());
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        assertThat(sentEvents().getLast().completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.PARTIAL);
        verify(journal).beforeMutation(eq(JOB_ID), any(), eq(user), any(), any());
    }

    @Test
    void tokenBudgetExceeded_mechanicallyVerifiedCandidate_isSavedInsteadOfDiscarded() {
        // The budget stops further model calls, but saving a candidate that already passed verification consumes no provider tokens.
        taskService = new GenerationTaskService(requests, orchestrator, persistenceService, reviewService, websocket, jobService, programmingExerciseRepository,
                auxiliaryRepositoryRepository, generationBudgetService, journal, taskScheduler, ObservationRegistry.NOOP, java.time.Duration.ofMinutes(30), 10,
                java.time.Duration.ofSeconds(15));
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            @SuppressWarnings("unchecked")
            Consumer<ChatResponse> usageSink = invocation.getArgument(5);
            usageSink.accept(responseWithTokens(7, 3));
            return outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()));
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        verify(jobService, never()).requestSystemCancellation(eq(EXERCISE_ID), eq(JOB_ID), argThat(message -> message.contains("token budget")));
        verify(persistenceService).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        assertThat(sentEvents()).anyMatch(event -> event.message() != null && event.message().contains("token budget was reached; keeping and saving"));
        assertThat(sentEvents().getLast().type()).isNotEqualTo(ExerciseGenerationEventDTO.Type.CANCELLED);
    }

    @Test
    void tokenAccountingFailure_mechanicallyVerifiedCandidate_isSavedInsteadOfDiscarded() {
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            ProviderUsageSink usageSink = invocation.getArgument(5);
            usageSink.markUncertain();
            BooleanSupplier shouldStop = invocation.getArgument(2);
            assertThat(shouldStop.getAsBoolean()).isTrue();
            var snapshot = new WorkspaceSnapshot(List.of());
            var verification = new VerificationResult(true, true, true, 3, List.of());
            var output = new GenerationOutput(snapshot, verification, snapshot.sha256(), SpecFidelityReport.qualityReviewUnavailable("The provider failed during quality review."),
                    ExerciseGenerationEventDTO.TerminationReason.CANCELLED.name(), null, GenerationOutput.AccountingState.INCOMPLETE, "default");
            return GenerationOutcome.received(output, new Seed(snapshot, Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY), false);
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE, exercise.getProblemStatement(), exercise.getTitle(), null,
                "reservation-accounting-verified"));

        verify(jobService).markTokenAccountingIncomplete(JOB_ID);
        verify(jobService, never()).requestSystemCancellation(eq(EXERCISE_ID), eq(JOB_ID), anyString());
        verify(persistenceService).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        assertThat(sentEvents()).anyMatch(event -> event.message() != null && event.message().contains("keeping and saving the already-verified exercise"));
        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.DONE);
        assertThat(terminal.completionStatus()).isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.NEEDS_REVIEW);
        assertThat(terminal.terminationReason()).isEqualTo(ExerciseGenerationEventDTO.TerminationReason.REVIEW_UNAVAILABLE);
    }

    @Test
    void operatorCancellationDuringUncertainQualityReview_staysACancellation() {
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            ProviderUsageSink usageSink = invocation.getArgument(5);
            usageSink.markUncertain();
            when(jobService.isCancelled(JOB_ID)).thenReturn(true);
            when(jobService.enterNonCancellablePhase(EXERCISE_ID, JOB_ID)).thenReturn(false);
            var snapshot = new WorkspaceSnapshot(List.of());
            var verification = new VerificationResult(true, true, true, 3, List.of());
            var output = new GenerationOutput(snapshot, verification, snapshot.sha256(), SpecFidelityReport.qualityReviewUnavailable("The provider failed during quality review."),
                    ExerciseGenerationEventDTO.TerminationReason.CANCELLED.name(), null, GenerationOutput.AccountingState.INCOMPLETE, "default");
            return GenerationOutcome.received(output, new Seed(snapshot, Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY), false);
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.CANCELLED);
        assertThat(terminal.terminationReason()).isEqualTo(ExerciseGenerationEventDTO.TerminationReason.CANCELLED);
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
    }

    @Test
    void liveSpendOnAStreamedEvent_isTheSameBillableTotalTheBudgetGuardCharges() {
        // One number, two consumers: the bar the instructor watches and the guard that stops the run must be the same total, cached input discounted alike.
        taskService = new GenerationTaskService(requests, orchestrator, persistenceService, reviewService, websocket, jobService, programmingExerciseRepository,
                auxiliaryRepositoryRepository, generationBudgetService, journal, taskScheduler, ObservationRegistry.NOOP, java.time.Duration.ofMinutes(30), 700,
                java.time.Duration.ofSeconds(15));
        when(jobService.tokenUsageSink(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            Consumer<GenerationUsage> liveUsageSink = invocation.getArgument(4);
            return (Consumer<ChatResponse>) response -> liveUsageSink.accept(new GenerationUsage("model", 1000, 100, "pipeline", "provider-id", 800L, true, 0.00048));
        });
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            ProviderUsageSink usageSink = invocation.getArgument(5);
            usageSink.accept(responseWithTokens(1000, 100, 800L));
            GenerationProgressSink progress = invocation.getArgument(3);
            progress.activity("Thinking about the next step.", new GenerationActivity("artifacts", 1, 2, true, 1, 0, 0));
            return outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of()));
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        ExerciseGenerationEventDTO stamped = sentEvents().stream().filter(event -> event.activity() != null).findFirst().orElseThrow();
        // 200 uncached input plus half of 800 cache reads plus 100 output.
        assertThat(stamped.liveUsage().billableTokens()).isEqualTo(700);
        assertThat(stamped.liveUsage().tokenBudget()).isEqualTo(700);
        assertThat(stamped.liveUsage().inputTokens()).isEqualTo(1000);
        assertThat(stamped.liveUsage().cachedInputTokens()).isEqualTo(800);
        assertThat(stamped.liveUsage().modelCalls()).isEqualTo(1);
        // The same 700 is what the guard weighed against the 700-token bound.
        assertThat(sentEvents()).anyMatch(event -> event.message() != null && event.message().contains("token budget was reached; keeping and saving"));
    }

    @Test
    void liveSpendIsStampedOnPhaseBoundariesFromTheRunStart() {
        run(GenerationMode.GENERATE, outcomeWith(AgentLoopResult.Status.COMPLETED, new VerificationResult(true, true, true, 3, List.of())));

        ExerciseGenerationEventDTO firstPhase = sentEvents().stream().filter(event -> event.phase() != null).findFirst().orElseThrow();
        assertThat(firstPhase.liveUsage().tokenBudget()).isEqualTo(250_000);
        assertThat(firstPhase.liveUsage().billableTokens()).isZero();
        assertThat(firstPhase.liveUsage().costUsd()).isZero();
    }

    @Test
    void tokenBudgetExceeded_withoutAVerifiedCandidate_endsCancelledWithoutPersisting() {
        taskService = new GenerationTaskService(requests, orchestrator, persistenceService, reviewService, websocket, jobService, programmingExerciseRepository,
                auxiliaryRepositoryRepository, generationBudgetService, journal, taskScheduler, ObservationRegistry.NOOP, java.time.Duration.ofMinutes(30), 10,
                java.time.Duration.ofSeconds(15));
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            @SuppressWarnings("unchecked")
            Consumer<ChatResponse> usageSink = invocation.getArgument(5);
            usageSink.accept(responseWithTokens(7, 3));
            return outcomeWith(AgentLoopResult.Status.CANCELLED, null);
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.CANCELLED);
        assertThat(terminal.message()).contains("token budget");
        verify(jobService, never()).enterNonCancellablePhase(EXERCISE_ID, JOB_ID);
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
    }

    @Test
    void tokenAccountingFailure_reportsErrorRatherThanUserCancellationAndRetainsItsWorstCaseReservation() {
        when(jobService.tokenUsageSink(any(), any(), any(), any(), any())).thenReturn(response -> {
            throw new GenerationJobService.TokenUsageAccountingException();
        });
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            @SuppressWarnings("unchecked")
            Consumer<ChatResponse> usageSink = invocation.getArgument(5);
            usageSink.accept(responseWithTokens(7, 3));
            return outcomeWith(AgentLoopResult.Status.CANCELLED, new VerificationResult(false, false, false, 0, List.of()));
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE, exercise.getProblemStatement(), exercise.getTitle(), null,
                "reservation-accounting-failed"));

        assertThat(sentEvents().getLast().type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(sentEvents().getLast().terminationReason()).isEqualTo(ExerciseGenerationEventDTO.TerminationReason.RUN_FAILED);
        assertThat(sentEvents().getLast().message()).contains("Complete token accounting could not be verified");
        verify(jobService).markTokenAccountingIncomplete(JOB_ID);
        // The local stop flag already ends every further model call. A hard system cancellation would additionally mark the job cancelled, which is what used to destroy a
        // verified candidate the provider had already been paid for.
        verify(jobService, never()).requestSystemCancellation(eq(EXERCISE_ID), eq(JOB_ID), anyString());
        verify(generationBudgetService).retainReservationForBudgetWindow("reservation-accounting-failed");
        verify(generationBudgetService, never()).releaseReservation("reservation-accounting-failed");
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
    }

    @Test
    void workerExit_sealsAccountingBeforeReleasingTheJob_andNeverSealsUnconditionallyAsComplete() {
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(outcomeWith(AgentLoopResult.Status.ERROR, new VerificationResult(false, false, false, 0, List.of())));

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE, exercise.getProblemStatement(), exercise.getTitle(), null,
                "reservation-sealed"));

        InOrder order = inOrder(jobService);
        order.verify(jobService).sealTokenAccountingOnWorkerExit(EXERCISE_ID, JOB_ID);
        order.verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
    }

    @Test
    void tokenAccountingFailure_stillSealsOnWorkerExit_soTheAccountIsNeverLeftPendingForever() {
        when(jobService.tokenUsageSink(any(), any(), any(), any(), any())).thenReturn(response -> {
            throw new GenerationJobService.TokenUsageAccountingException();
        });
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            @SuppressWarnings("unchecked")
            Consumer<ChatResponse> usageSink = invocation.getArgument(5);
            usageSink.accept(responseWithTokens(7, 3));
            return outcomeWith(AgentLoopResult.Status.CANCELLED, new VerificationResult(false, false, false, 0, List.of()));
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE, exercise.getProblemStatement(), exercise.getTitle(), null,
                "reservation-accounting-failed"));

        verify(jobService).markTokenAccountingIncomplete(JOB_ID);
        verify(jobService).sealTokenAccountingOnWorkerExit(EXERCISE_ID, JOB_ID);
    }

    @Test
    void agentTurnsAndAttempts_arePushedToTheJobServiceFromTheRunSink() {
        // The counters reach the usage accumulator through the sink the orchestrator is handed, not the outcome it returns, so a run abandoned at a gate still reports them.
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            ProviderUsageSink usageSink = invocation.getArgument(5);
            usageSink.recordAttempt();
            usageSink.recordTurn();
            usageSink.recordTurn();
            return GenerationOutcome.stopped(new Seed(new WorkspaceSnapshot(List.of()), Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY),
                    false, "Run stopped");
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE, exercise.getProblemStatement(), exercise.getTitle(), null,
                "reservation-turns"));

        verify(jobService, times(2)).recordAgentTurn(JOB_ID);
        verify(jobService).recordAttempt(JOB_ID);
    }

    @Test
    void providerFailureWithoutUsageResponseRetainsTheWorstCaseReservation() {
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            ProviderUsageSink usageSink = invocation.getArgument(5);
            usageSink.markUncertain();
            return GenerationOutcome.stopped(new Seed(new WorkspaceSnapshot(List.of()), Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY),
                    false, "Run stopped");
        });

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE, exercise.getProblemStatement(), exercise.getTitle(), null,
                "reservation-provider-failed"));

        assertThat(sentEvents().getLast().type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(sentEvents().getLast().terminationReason()).isEqualTo(ExerciseGenerationEventDTO.TerminationReason.RUN_FAILED);
        assertThat(sentEvents().getLast().message()).contains("Complete token accounting could not be verified");
        verify(generationBudgetService).retainReservationForBudgetWindow("reservation-provider-failed");
        verify(generationBudgetService, never()).releaseReservation("reservation-provider-failed");
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
    }

    @Test
    void erroredRun_emitsError_andPersistsNothing() {
        run(GenerationMode.GENERATE, GenerationOutcome.stopped(
                new Seed(new WorkspaceSnapshot(List.of()), Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY), false, "Run stopped"));

        assertThat(sentEvents().getLast().type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        verify(reviewService, never()).attachFindings(any(), any(), any());
    }

    @Test
    void unverifiedTransportCandidate_reportsErrorAndPersistsNothing() {
        GenerationOutcome outcome = outcomeWith(AgentLoopResult.Status.ERROR, null, SpecFidelityReport.qualityReviewUnavailable("The partial candidate was not verified."),
                Map.of(RepositoryType.SOLUTION, Map.of("src/Library.java", "class Library {}")), "Improved statement", "");

        run(GenerationMode.GENERATE, outcome);

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(terminal.message()).contains("did not pass mechanical verification", "Nothing was saved");
        verify(persistenceService, never()).persist(any(), any(), any(), any(), any(), anyString(), any(), any(), any());
        verify(reviewService, never()).attachFindings(any(), any(), any());
    }

    @Test
    void deletedExercise_failsClosedWithError_withoutRunningTheOrchestrator() {
        when(programmingExerciseRepository.findWithAllParticipationsById(EXERCISE_ID)).thenReturn(Optional.empty());

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        assertThat(sentEvents().getLast().type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        verify(orchestrator, never()).generate(any(), any(), any(), any(), any(), any(), any());
        verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
    }

    @Test
    void cancellationBeforeAsyncWorkerStarts_emitsCancelledWithoutReloadingOrDispatchingWorker() {
        when(jobService.isCancelled(JOB_ID)).thenReturn(true);

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        assertThat(sentEvents().getLast().type()).isEqualTo(ExerciseGenerationEventDTO.Type.CANCELLED);
        verify(programmingExerciseRepository, never()).findWithAllParticipationsById(EXERCISE_ID);
        verify(orchestrator, never()).generate(any(), any(), any(), any(), any(), any(), any());
        verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
    }

    @Test
    void cleanup_releasesBudgetReservationEvenWhenClearJobFailsOnEarlyExit() {
        when(jobService.isActiveJob(EXERCISE_ID, JOB_ID)).thenReturn(false);
        Mockito.doThrow(new RuntimeException("clear failed")).when(jobService).clearJob(EXERCISE_ID, JOB_ID);

        assertThatThrownBy(() -> taskService.runAsync(
                new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE, exercise.getProblemStatement(), exercise.getTitle(), null, "reservation-1")))
                .isInstanceOf(RuntimeException.class).hasMessageContaining("clear failed");

        verify(generationBudgetService).releaseReservation("reservation-1");
    }

    @Test
    void cleanup_releasesBudgetReservationEvenWhenFinalClearJobFails() {
        Mockito.doThrow(new RuntimeException("clear failed")).when(jobService).clearJob(EXERCISE_ID, JOB_ID);
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenReturn(GenerationOutcome.stopped(
                new Seed(new WorkspaceSnapshot(List.of()), Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY), true, "Run stopped"));

        assertThatThrownBy(() -> taskService.runAsync(
                new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE, exercise.getProblemStatement(), exercise.getTitle(), null, "reservation-2")))
                .isInstanceOf(RuntimeException.class).hasMessageContaining("clear failed");

        verify(generationBudgetService).releaseReservation("reservation-2");
    }

    /** Whatever the attempt loop concluded must survive onto the terminal event for every value of the closed enum, since that status is all a later reader has. */
    @ParameterizedTest
    @EnumSource(ExerciseGenerationEventDTO.TerminationReason.class)
    void terminalEvent_carriesTheOutcomesTerminationReason(ExerciseGenerationEventDTO.TerminationReason reason) {
        run(GenerationMode.GENERATE, outcomeWithTermination(new VerificationResult(true, true, true, 3, List.of()), reason));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.DONE);
        assertThat(terminal.terminationReason()).isEqualTo(reason);
        assertThat(terminal.completionStatus()).as("the reason is orthogonal to what became of the result").isEqualTo(ExerciseGenerationEventDTO.CompletionStatus.SUCCESS);
    }

    @Test
    void errorTerminalEvent_carriesTheOutcomesTerminationReason() {
        run(GenerationMode.GENERATE, outcomeWithTermination(new VerificationResult(false, false, false, 0, List.of("the template passed every test")),
                ExerciseGenerationEventDTO.TerminationReason.MECHANICAL_REPAIR_EXHAUSTED));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(terminal.terminationReason()).isEqualTo(ExerciseGenerationEventDTO.TerminationReason.MECHANICAL_REPAIR_EXHAUSTED);
    }

    @Test
    void unexpectedFailureWhileHandlingTheOutcome_reportsTheRunAsFailed() {
        when(jobService.enterNonCancellablePhase(EXERCISE_ID, JOB_ID)).thenThrow(new IllegalStateException("the job map is unreachable"));

        run(GenerationMode.GENERATE, outcomeWithTermination(new VerificationResult(true, true, true, 3, List.of()), ExerciseGenerationEventDTO.TerminationReason.CONVERGED));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(terminal.message()).isEqualTo("Generation failed.");
        assertThat(terminal.terminationReason()).as("the task's own failure is not the loop's conclusion about the candidate")
                .isEqualTo(ExerciseGenerationEventDTO.TerminationReason.RUN_FAILED);
    }

    @Test
    void unexpectedFailureBeforeAnOutcome_reportsTheRunAsFailed() {
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("unexpected generation failure"));

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(terminal.message()).isEqualTo("Generation failed.");
        assertThat(terminal.terminationReason()).isEqualTo(ExerciseGenerationEventDTO.TerminationReason.RUN_FAILED);
    }

    @Test
    void linkageFailureBeforeAnOutcome_stillTerminalizesTheJob() {
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenThrow(new NoClassDefFoundError("GenerationAttemptLoop$ExtractedCandidate"));

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE));

        ExerciseGenerationEventDTO terminal = sentEvents().getLast();
        assertThat(terminal.type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(terminal.message()).isEqualTo("Generation failed.");
        assertThat(terminal.terminationReason()).isEqualTo(ExerciseGenerationEventDTO.TerminationReason.RUN_FAILED);
        verify(jobService).clearJob(EXERCISE_ID, JOB_ID);
    }

    /**
     * The attempt loop sees only a cooperative stop flag, so a deadline, a token budget and an instructor pressing cancel all reach it as {@code CANCELLED} and only the task
     * knows which fired. Every other reason is the loop's own conclusion about the candidate and must survive untouched.
     */
    @ParameterizedTest
    @EnumSource(ExerciseGenerationEventDTO.TerminationReason.class)
    void runLevelBudgets_refineOnlyACooperativeStop(ExerciseGenerationEventDTO.TerminationReason reason) {
        ExerciseGenerationEventDTO.TerminationReason refined = GenerationTaskService.refineTerminationReason(reason, true, true, true);

        if (reason == ExerciseGenerationEventDTO.TerminationReason.CANCELLED) {
            assertThat(refined).isEqualTo(ExerciseGenerationEventDTO.TerminationReason.DEADLINE_EXCEEDED);
        }
        else {
            assertThat(refined).isEqualTo(reason);
        }
    }

    @Test
    void aCooperativeStopUnderNoBudgetPressure_staysACancellation() {
        assertThat(GenerationTaskService.refineTerminationReason(ExerciseGenerationEventDTO.TerminationReason.CANCELLED, false, false, false))
                .isEqualTo(ExerciseGenerationEventDTO.TerminationReason.CANCELLED);
    }

    @Test
    void aCooperativeStopUnderTokenPressureAlone_reportsTheTokenBudget() {
        assertThat(GenerationTaskService.refineTerminationReason(ExerciseGenerationEventDTO.TerminationReason.CANCELLED, false, true, true))
                .isEqualTo(ExerciseGenerationEventDTO.TerminationReason.TOKEN_BUDGET_EXHAUSTED);
    }

    @Test
    void stoppedTransportWithoutOutputReportsRunFailed() {
        run(GenerationMode.GENERATE,
                GenerationOutcome.stopped(new Seed(new WorkspaceSnapshot(List.of()), Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY),
                        false, "Worker disconnected"));

        assertThat(sentEvents().getLast().type()).isEqualTo(ExerciseGenerationEventDTO.Type.ERROR);
        assertThat(sentEvents().getLast().terminationReason()).isEqualTo(ExerciseGenerationEventDTO.TerminationReason.RUN_FAILED);
    }

    @Test
    void tokenBudget_isTheRunsOwnBoundRatherThanTheDeploymentDefault() {
        // Admission reserved the run's own bound; spending the deployment default would overshoot the reservation other jobs are admitted against.
        taskService = new GenerationTaskService(requests, orchestrator, persistenceService, reviewService, websocket, jobService, programmingExerciseRepository,
                auxiliaryRepositoryRepository, generationBudgetService, journal, taskScheduler, ObservationRegistry.NOOP, java.time.Duration.ofMinutes(30), 1_000_000,
                java.time.Duration.ofSeconds(15));
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenAnswer((Answer<GenerationOutcome>) invocation -> {
            @SuppressWarnings("unchecked")
            Consumer<ChatResponse> usageSink = invocation.getArgument(5);
            usageSink.accept(responseWithTokens(7, 3));
            return outcomeWith(AgentLoopResult.Status.COMPLETED, null);
        });
        HyperionGenerationSettings narrowed = new HyperionGenerationSettings("draft", "Quick draft", 20, java.time.Duration.ofMinutes(12), 10L, true, "CONTINUOUS", 128_000,
                "testpreset", null, false, false);

        taskService.runAsync(new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE, exercise.getProblemStatement(), exercise.getTitle(), null, null,
                null, narrowed));

        // Ten tokens spent against a ten-token run bound stops the run, even though the deployment default of a million is nowhere near reached.
        assertThat(sentEvents()).anyMatch(event -> event.message() != null && event.message().contains("token budget"));
    }

    @Test
    void resolvedSettings_areForwardedToOrchestrationSoTheEngineRunsTheProfile() {
        HyperionGenerationSettings thorough = new HyperionGenerationSettings("thorough", "Thorough", 90, java.time.Duration.ofMinutes(60), 6_000_000L, true, "CONTINUOUS", 256_000,
                "testpreset", null, false, false);
        when(orchestrator.generate(any(), any(), any(), any(), any(), any(), any())).thenReturn(GenerationOutcome.stopped(
                new Seed(new WorkspaceSnapshot(List.of()), Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY), false, "Run stopped"));

        var event = new GenerationStartedEvent(JOB_ID, user, exercise, "make it", GenerationMode.GENERATE, exercise.getProblemStatement(), exercise.getTitle(), null, null, null,
                thorough);
        taskService.runAsync(event);

        verify(orchestrator).generate(eq(exercise), eq(event), any(), any(), any(), any(), any());
    }
}
