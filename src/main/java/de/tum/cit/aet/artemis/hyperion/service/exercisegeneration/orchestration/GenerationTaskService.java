package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration;

import static de.tum.cit.aet.artemis.hyperion.web.HyperionWebsocketTopics.EXERCISE_GENERATION_JOB;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.hyperion.config.GenerationShutdownGuard;
import de.tum.cit.aet.artemis.hyperion.config.HyperionAgentProperties;
import de.tum.cit.aet.artemis.hyperion.config.HyperionExerciseGenerationEnabled;
import de.tum.cit.aet.artemis.hyperion.config.HyperionGenerationTimeouts;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationEventDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationEventDTO.Phase;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationEventDTO.TerminationReason;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationRetainedArtifactsDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationVerdictDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseRefinementPreviewDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GenerationMode;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.ProviderUsageSink;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.agent.GenerationFileUpdate;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.history.GenerationRunJournalService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.GenerationGrading;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.GenerationIncompleteException;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.GenerationPersistenceService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.GenerationReviewService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.profile.GenerationRequestService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.variant.GenerationVariantService;
import de.tum.cit.aet.artemis.hyperion.service.websocket.HyperionWebsocketService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.repository.AuxiliaryRepositoryRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

/**
 * Runs core-side generation or adaptation asynchronously, streams progress, and persists mechanically verified snapshots for instructor review.
 * Sandbox cleanup belongs to the worker; unverified output is never persisted.
 */
@Service
@Lazy
@Conditional(HyperionExerciseGenerationEnabled.class)
public class GenerationTaskService {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private final GenerationRunJournalService journal;

    private final GenerationRequestService requests;

    private static final Logger log = LoggerFactory.getLogger(GenerationTaskService.class);

    private final GenerationOrchestrationService orchestrator;

    private final GenerationPersistenceService persistenceService;

    private final GenerationReviewService reviewService;

    private final HyperionWebsocketService websocket;

    private final GenerationJobService jobService;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final AuxiliaryRepositoryRepository auxiliaryRepositoryRepository;

    private final HyperionGenerationBudgetService generationBudgetService;

    private final TaskScheduler taskScheduler;

    private final ObservationRegistry observationRegistry;

    private final Duration maxJobDuration;

    private final long maxTokensPerJob;

    /** The share of a provider-cached input token that counts against the per-job budget; see HyperionAgentProperties. */
    private final double cachedInputTokenWeight;

    private final Duration ownerHeartbeatInterval;

    private final GenerationShutdownGuard shutdownGuard;

    private final GenerationVariantService variants;

    @Nullable
    private final ThreadPoolTaskExecutor approvalExecutor;

    /** One owner at a time, first the generation task and then, for a verified revision, its review task. */
    private static final class RunState {

        private final AtomicBoolean recoveryRequired = new AtomicBoolean();

        private final AtomicBoolean deadlineExceeded = new AtomicBoolean();

        private final AtomicBoolean tokenBudgetExceeded = new AtomicBoolean();

        private final AtomicBoolean tokenAccountingFailed = new AtomicBoolean();

        private final AtomicBoolean heartbeatLost = new AtomicBoolean();

        private ScheduledFuture<?> deadlineFuture;

        private ScheduledFuture<?> heartbeatFuture;
    }

    // Required: with the package-private test constructor also present, Spring cannot pick an injection constructor without it.
    @Autowired
    public GenerationTaskService(GenerationRequestService requests, GenerationOrchestrationService orchestrator, GenerationPersistenceService persistenceService,
            GenerationReviewService reviewService, HyperionWebsocketService websocket, GenerationJobService jobService, ProgrammingExerciseRepository programmingExerciseRepository,
            AuxiliaryRepositoryRepository auxiliaryRepositoryRepository, HyperionGenerationBudgetService generationBudgetService, GenerationRunJournalService journal,
            @Qualifier("taskScheduler") TaskScheduler taskScheduler, ObservationRegistry observationRegistry, HyperionAgentProperties agentProperties,
            @Value("${artemis.hyperion.agent.owner-heartbeat-interval:PT15S}") Duration ownerHeartbeatInterval, GenerationShutdownGuard shutdownGuard,
            GenerationVariantService variants, @Qualifier("hyperionApprovalExecutor") ThreadPoolTaskExecutor approvalExecutor) {
        this(requests, orchestrator, persistenceService, reviewService, websocket, jobService, programmingExerciseRepository, auxiliaryRepositoryRepository,
                generationBudgetService, journal, taskScheduler, observationRegistry, agentProperties.getMaxJobDuration(), agentProperties.getMaxTokensPerJob(),
                ownerHeartbeatInterval, shutdownGuard, agentProperties.getCachedInputTokenWeight(), variants, approvalExecutor);
    }

    GenerationTaskService(GenerationRequestService requests, GenerationOrchestrationService orchestrator, GenerationPersistenceService persistenceService,
            GenerationReviewService reviewService, HyperionWebsocketService websocket, GenerationJobService jobService, ProgrammingExerciseRepository programmingExerciseRepository,
            AuxiliaryRepositoryRepository auxiliaryRepositoryRepository, HyperionGenerationBudgetService generationBudgetService, GenerationRunJournalService journal,
            TaskScheduler taskScheduler, ObservationRegistry observationRegistry, Duration maxJobDuration, long maxTokensPerJob, Duration ownerHeartbeatInterval) {
        this(requests, orchestrator, persistenceService, reviewService, websocket, jobService, programmingExerciseRepository, auxiliaryRepositoryRepository,
                generationBudgetService, journal, taskScheduler, observationRegistry, maxJobDuration, maxTokensPerJob, ownerHeartbeatInterval, new GenerationShutdownGuard());
    }

    GenerationTaskService(GenerationRequestService requests, GenerationOrchestrationService orchestrator, GenerationPersistenceService persistenceService,
            GenerationReviewService reviewService, HyperionWebsocketService websocket, GenerationJobService jobService, ProgrammingExerciseRepository programmingExerciseRepository,
            AuxiliaryRepositoryRepository auxiliaryRepositoryRepository, HyperionGenerationBudgetService generationBudgetService, GenerationRunJournalService journal,
            TaskScheduler taskScheduler, ObservationRegistry observationRegistry, Duration maxJobDuration, long maxTokensPerJob, Duration ownerHeartbeatInterval,
            GenerationShutdownGuard shutdownGuard) {
        this(requests, orchestrator, persistenceService, reviewService, websocket, jobService, programmingExerciseRepository, auxiliaryRepositoryRepository,
                generationBudgetService, journal, taskScheduler, observationRegistry, maxJobDuration, maxTokensPerJob, ownerHeartbeatInterval, shutdownGuard,
                HyperionAgentProperties.DEFAULT_CACHED_INPUT_TOKEN_WEIGHT);
    }

    GenerationTaskService(GenerationRequestService requests, GenerationOrchestrationService orchestrator, GenerationPersistenceService persistenceService,
            GenerationReviewService reviewService, HyperionWebsocketService websocket, GenerationJobService jobService, ProgrammingExerciseRepository programmingExerciseRepository,
            AuxiliaryRepositoryRepository auxiliaryRepositoryRepository, HyperionGenerationBudgetService generationBudgetService, GenerationRunJournalService journal,
            TaskScheduler taskScheduler, ObservationRegistry observationRegistry, Duration maxJobDuration, long maxTokensPerJob, Duration ownerHeartbeatInterval,
            GenerationShutdownGuard shutdownGuard, double cachedInputTokenWeight) {
        this(requests, orchestrator, persistenceService, reviewService, websocket, jobService, programmingExerciseRepository, auxiliaryRepositoryRepository,
                generationBudgetService, journal, taskScheduler, observationRegistry, maxJobDuration, maxTokensPerJob, ownerHeartbeatInterval, shutdownGuard,
                cachedInputTokenWeight, null, null);
    }

    GenerationTaskService(GenerationRequestService requests, GenerationOrchestrationService orchestrator, GenerationPersistenceService persistenceService,
            GenerationReviewService reviewService, HyperionWebsocketService websocket, GenerationJobService jobService, ProgrammingExerciseRepository programmingExerciseRepository,
            AuxiliaryRepositoryRepository auxiliaryRepositoryRepository, HyperionGenerationBudgetService generationBudgetService, GenerationRunJournalService journal,
            TaskScheduler taskScheduler, ObservationRegistry observationRegistry, Duration maxJobDuration, long maxTokensPerJob, Duration ownerHeartbeatInterval,
            GenerationShutdownGuard shutdownGuard, double cachedInputTokenWeight, @Nullable GenerationVariantService variants, @Nullable ThreadPoolTaskExecutor approvalExecutor) {
        this.approvalExecutor = approvalExecutor;
        this.journal = journal;
        this.variants = variants;
        this.cachedInputTokenWeight = cachedInputTokenWeight;
        this.requests = requests;
        HyperionGenerationTimeouts.validateMaxJobDuration(maxJobDuration);
        if (maxTokensPerJob <= 0) {
            throw new IllegalArgumentException("artemis.hyperion.agent.max-tokens-per-job must be positive");
        }
        HyperionGenerationTimeouts.validateOwnerHeartbeatInterval(ownerHeartbeatInterval, maxJobDuration);
        this.orchestrator = orchestrator;
        this.persistenceService = persistenceService;
        this.reviewService = reviewService;
        this.websocket = websocket;
        this.jobService = jobService;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.auxiliaryRepositoryRepository = auxiliaryRepositoryRepository;
        this.generationBudgetService = generationBudgetService;
        this.taskScheduler = taskScheduler;
        this.observationRegistry = observationRegistry;
        this.maxJobDuration = maxJobDuration;
        this.maxTokensPerJob = maxTokensPerJob;
        this.ownerHeartbeatInterval = ownerHeartbeatInterval;
        this.shutdownGuard = shutdownGuard;
    }

    /**
     * Runs one generation/adaptation session, triggered by the {@link GenerationStartedEvent} the job service publishes. Runs on the dedicated generation executor (via
     * {@link Async}) so it returns the request thread immediately.
     *
     * @param event the start event carrying the job id, requesting user, target exercise, and prompt
     */
    @Async("hyperionGenerationExecutor")
    @EventListener
    public void runAsync(GenerationStartedEvent event) {
        Observation observation = Observation.createNotStarted("hyperion.exercise.generation", observationRegistry).contextualName("exercise generation")
                .lowCardinalityKeyValue(KeyValue.of("ai.span", "true")).lowCardinalityKeyValue(KeyValue.of("artemis.hyperion.mode", event.mode().name().toLowerCase(Locale.ROOT)))
                .lowCardinalityKeyValue(KeyValue.of("artemis.hyperion.outcome", "unknown")).highCardinalityKeyValue(KeyValue.of("artemis.hyperion.job.id", event.jobId()))
                .highCardinalityKeyValue(KeyValue.of("artemis.exercise.id", String.valueOf(event.exercise().getId()))).start();
        var state = new RunState();
        String jobId = event.jobId();
        User user = event.user();
        long exerciseId = event.exercise().getId();
        String login = user.getLogin();
        var topic = EXERCISE_GENERATION_JOB.at(jobId);
        // Use the budget reserved for this request, which may be lower than the deployment default.
        long runTokenBudget = event.settings() == null ? maxTokensPerJob : event.settings().maxTokensPerJob();
        GenerationLiveUsage liveUsage = new GenerationLiveUsage(runTokenBudget, cachedInputTokenWeight);
        GenerationProgressEmitter emitter = new GenerationProgressEmitter((progressEvent, terminal) -> {
            if (progressEvent.completionStatus() == ExerciseGenerationEventDTO.CompletionStatus.PARTIAL) {
                state.recoveryRequired.set(true);
            }
            boolean accepted = jobService.recordEvent(exerciseId, jobId, progressEvent, terminal);
            if (terminal && accepted) {
                journal.completed(jobId, progressEvent);
                observation.lowCardinalityKeyValue("artemis.hyperion.outcome", progressEvent.type().name().toLowerCase(Locale.ROOT));
            }
            return accepted;
        }, progressEvent -> websocket.send(login, topic, progressEvent), liveUsage::snapshot);
        // File changes share the progress topic and are retained latest-per-path for reconnect.
        Consumer<GenerationFileUpdate> fileChangeSink = update -> {
            if (jobService.recordFileUpdate(exerciseId, jobId, update)) {
                websocket.send(login, topic, update.change());
            }
        };
        boolean handedOff = false;
        try {
            var outcome = generate(event, observation, state, emitter, liveUsage, fileChangeSink, runTokenBudget);
            if (outcome == null) {
                return;
            }
            // generate() has released the worker claim. Keep the exercise, heartbeat, budget and original deadline until the decision.
            if (event.refinementScope() != null && outcome.isMechanicallyVerified() && approvalExecutor != null && !Thread.currentThread().isInterrupted()) {
                try {
                    approvalExecutor.execute(() -> {
                        try {
                            finish(event, observation, state, emitter, outcome);
                        }
                        finally {
                            cleanup(event, observation, state);
                        }
                    });
                    handedOff = true;
                    return;
                }
                catch (TaskRejectedException rejected) {
                    if (approvalExecutor.getThreadPoolExecutor().isShutdown()) {
                        emitter.milestone(
                                ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.CANCELLED, "Generation stopped before approval during shutdown. Nothing was saved.")
                                        .withTerminationReason(TerminationReason.CANCELLED));
                        retainUnsavedCandidate(exerciseId, jobId, user, outcome);
                        return;
                    }
                    // No queue. When every review slot is busy, the original task keeps its own verified proposal.
                }
            }
            finish(event, observation, state, emitter, outcome);
        }
        catch (RuntimeException | LinkageError failure) {
            fail(jobId, observation, emitter, failure);
        }
        finally {
            if (!handedOff) {
                cleanup(event, observation, state);
            }
        }
    }

    @Nullable
    private GenerationOutcome generate(GenerationStartedEvent event, Observation observation, RunState state, GenerationProgressEmitter emitter, GenerationLiveUsage liveUsage,
            Consumer<GenerationFileUpdate> fileChangeSink, long runTokenBudget) {
        String jobId = event.jobId();
        long exerciseId = event.exercise().getId();
        User user = event.user();
        try (var ignored = observation.openScope()) {
            if (jobService.isCancelled(jobId)) {
                emitter.milestone(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.CANCELLED, "Generation was cancelled. Nothing was changed.")
                        .withTerminationReason(TerminationReason.CANCELLED));
                return null;
            }
            if (!jobService.isActiveJob(exerciseId, jobId)) {
                emitter.milestone(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.CANCELLED, "Generation was superseded or expired. Nothing was changed.")
                        .withTerminationReason(TerminationReason.NOT_STARTED));
                return null;
            }
            if (isDeadlineExceeded(event.deadlineAt())) {
                state.deadlineExceeded.set(true);
                emitter.milestone(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.CANCELLED, cancellationMessage(true, false, false))
                        .withTerminationReason(TerminationReason.DEADLINE_EXCEEDED));
                return null;
            }
            state.deadlineFuture = scheduleDeadline(state.deadlineExceeded, event.deadlineAt());
            state.heartbeatFuture = scheduleHeartbeat(exerciseId, jobId, state.heartbeatLost);
            emitter.milestone(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.STARTED, "Starting exercise authoring"));
            emitter.phase(Phase.PREPARING, "Preparing the protected draft and isolated workspace");
            if (event.variantPreparation() != null) {
                shutdownGuard.enterPointOfNoReturn();
                try {
                    variants.prepareInfrastructure(event);
                }
                finally {
                    shutdownGuard.leavePointOfNoReturn();
                }
                if (!jobService.allowCancellationAfterPreparation(exerciseId, jobId)) {
                    throw new IllegalStateException("Variant preparation lost its destination reservation");
                }
            }
            // The event's exercise was loaded on the request thread, so on this executor thread its lazy associations (buildConfig, template/solution participations) are
            // detached and touching one during seeding would throw. Re-load with those associations initialized, and fail closed if the exercise has since been deleted.
            ProgrammingExercise exercise = programmingExerciseRepository.findWithAllParticipationsById(exerciseId).orElse(null);
            if (exercise == null) {
                log.error("Exercise generation job {} aborted: programming exercise {} no longer exists", jobId, exerciseId);
                emitter.milestone(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.ERROR, "Generation failed: the exercise no longer exists.")
                        .withTerminationReason(TerminationReason.NOT_STARTED));
                return null;
            }
            if (!requests.isGenerationSupported(exercise) || !auxiliaryRepositoryRepository.findByExerciseId(exerciseId).isEmpty()) {
                emitter.milestone(
                        ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.ERROR, "Generation stopped because the exercise configuration is no longer supported.")
                                .withTerminationReason(TerminationReason.NOT_STARTED));
                return null;
            }
            Consumer<ChatResponse> usageSink = budgetedUsageSink(
                    jobService.tokenUsageSink(courseIdOf(exercise), exerciseId, user.getId(), jobId, liveUsage::recordAccountedRequest), exerciseId, jobId,
                    state.tokenBudgetExceeded, state.tokenAccountingFailed, runTokenBudget, liveUsage);
            BooleanSupplier cancelled = () -> jobService.isCancelled(jobId) || state.deadlineExceeded.get() || state.tokenBudgetExceeded.get() || state.tokenAccountingFailed.get()
                    || state.heartbeatLost.get();
            return orchestrator.generate(exercise, event, cancelled, emitter, fileChangeSink, usageSink, effectiveDeadlineAt(event.deadlineAt()));
        }
    }

    private void finish(GenerationStartedEvent event, Observation observation, RunState state, GenerationProgressEmitter emitter, GenerationOutcome outcome) {
        String jobId = event.jobId();
        long exerciseId = event.exercise().getId();
        User user = event.user();
        try (var ignored = observation.openScope()) {
            boolean savedToExercise = false;
            try {
                boolean accountingReviewUnavailable = state.tokenAccountingFailed.get() && outcome.isMechanicallyVerified()
                        && outcome.specFidelityReport().findings().stream().anyMatch(finding -> switch (finding.kind()) {
                            case QUALITY_REVIEW_UNAVAILABLE, ADAPTATION_SCOPE_REVIEW_UNAVAILABLE, EXECUTABLE_EVIDENCE_UNAVAILABLE -> true;
                            default -> false;
                        }) && !jobService.isCancelled(jobId);
                TerminationReason terminationReason = refineTerminationReason(outcome.terminationReason(), state.deadlineExceeded.get(), state.tokenBudgetExceeded.get(),
                        accountingReviewUnavailable);
                // Retain the specification even when the run cannot save.
                if (outcome.specDocument() != null) {
                    jobService.recordSpecDocument(exerciseId, jobId, outcome.specDocument());
                }
                if (state.tokenAccountingFailed.get() && !outcome.isMechanicallyVerified()) {
                    emitter.milestone(ExerciseGenerationEventDTO
                            .of(ExerciseGenerationEventDTO.Type.ERROR,
                                    "Complete token accounting could not be verified. Generation stopped without saving. Please try again later.")
                            .withTerminationReason(TerminationReason.RUN_FAILED));
                    return;
                }
                if (state.tokenAccountingFailed.get() && event.refinementScope() == null) {
                    emitter.progress("Provider token usage could not be accounted for; keeping and saving the already-verified exercise instead of discarding it.");
                }
                if (state.tokenBudgetExceeded.get()) {
                    // The budget controls provider spend, so it stops further model calls but must not discard work already paid for: saving consumes no provider tokens.
                    if (!outcome.isMechanicallyVerified()) {
                        emitter.milestone(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.CANCELLED, cancellationMessage(false, true, false))
                                .withTerminationReason(terminationReason));
                        return;
                    }
                    if (event.refinementScope() == null) {
                        emitter.progress("The token budget was reached; keeping and saving the already-verified exercise instead of discarding it.");
                    }
                }
                if (state.deadlineExceeded.get()) {
                    // Same rule as the token budget above: the deadline stops further model work but does not invalidate a candidate that already passed verification.
                    if (!outcome.isMechanicallyVerified()) {
                        emitter.milestone(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.CANCELLED, cancellationMessage(true, false, false))
                                .withTerminationReason(terminationReason));
                        return;
                    }
                    if (event.refinementScope() == null) {
                        emitter.progress("The time budget was reached; keeping and saving the already-verified exercise for review instead of discarding it.");
                    }
                }
                switch (outcome.loopResult().status()) {
                    case CANCELLED -> emitter.milestone(ExerciseGenerationEventDTO
                            .of(ExerciseGenerationEventDTO.Type.CANCELLED,
                                    cancellationMessage(state.deadlineExceeded.get(), state.tokenBudgetExceeded.get(), state.heartbeatLost.get()))
                            .withTerminationReason(terminationReason));
                    case ERROR -> {
                        String message = outcome.hasCapturedArtifacts() ? "Generation stopped before mechanical verification completed. Nothing was saved."
                                : outcome.errorMessage() != null ? outcome.errorMessage() : "Generation failed.";
                        emitter.milestone(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.ERROR, message).withTerminationReason(terminationReason));
                    }
                    // A budget-exhausted run may still have produced a mechanically verified exercise before the turn cap.
                    case COMPLETED, BUDGET_EXHAUSTED -> {
                        ExerciseGenerationVerdictDTO verdict = toVerdict(outcome.verification());
                        if (!outcome.isMechanicallyVerified()) {
                            String report = outcome.verification() == null ? "No mechanical verification result was produced." : outcome.verification().report();
                            emitter.milestone(ExerciseGenerationEventDTO
                                    .of(ExerciseGenerationEventDTO.Type.ERROR, "Generation did not pass mechanical verification. Nothing was saved. " + conciseReason(report))
                                    .withTerminationReason(terminationReason));
                            break;
                        }
                        if (!refinementApproved(event, outcome, emitter, state.heartbeatLost)) {
                            return;
                        }
                        // Register before claiming the non-cancellable slot so shutdown cannot interrupt an admitted save.
                        shutdownGuard.enterPointOfNoReturn();
                        if (!jobService.enterNonCancellablePhase(exerciseId, jobId)) {
                            shutdownGuard.leavePointOfNoReturn();

                            if (jobService.isCancelled(jobId)) {
                                emitter.milestone(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.CANCELLED, "Generation was cancelled. Nothing was changed.")
                                        .withTerminationReason(terminationReason));
                            }
                            else {
                                emitter.milestone(ExerciseGenerationEventDTO
                                        .of(ExerciseGenerationEventDTO.Type.ERROR,
                                                "The generated exercise passed verification but could not be saved because job ownership was lost.")
                                        .withTerminationReason(terminationReason));
                            }
                            return;
                        }
                        // Stop the generation deadline; persistence retains its ownership and draft-state checks.
                        cancelScheduled(state.deadlineFuture);
                        state.deadlineFuture = null;
                        emitter.phase(Phase.SAVING, "Checks passed. Saving the draft exercise.");
                        ProgrammingExercise exerciseToPersist;
                        GenerationPersistenceService.PersistResult persistResult;
                        try {
                            exerciseToPersist = reloadDraftExerciseBeforeLiveMutation(exerciseId);
                            persistResult = persistenceService.persist(exerciseToPersist, user, outcome, event.expectedProblemStatement(), event.expectedTitle(), jobId,
                                    event.mode(), () -> canContinueSave(exerciseId, jobId, state.heartbeatLost) && isStillDraftWithoutParticipations(exerciseId), () -> {
                                        journal.beforeMutation(jobId, exerciseToPersist, user, outcome.seedRepositoryHeads(),
                                                persistenceService.repositoryBranch(exerciseToPersist));
                                    });
                            savedToExercise = true;
                        }
                        catch (GenerationIncompleteException e) {
                            log.error("Persisting verified generated exercise {} left the save incomplete", exerciseId, e);
                            if (!e.liveExerciseChanged()) {
                                emitter.milestone(ExerciseGenerationEventDTO
                                        .of(ExerciseGenerationEventDTO.Type.ERROR, "The generated exercise passed verification but could not be saved. All changes were reverted.")
                                        .withTerminationReason(terminationReason));
                                return;
                            }
                            emitter.milestone(ExerciseGenerationEventDTO.done(
                                    "Saving did not complete. Some changes may already have been saved; manual review is required. Automatic revert to the previous state is no longer available for this exercise.",
                                    ExerciseGenerationEventDTO.CompletionStatus.PARTIAL, verdict, e.liveExerciseChanged(),
                                    e.savedRepositoryCommits().entrySet().stream()
                                            .collect(Collectors.toUnmodifiableMap(entry -> entry.getKey().name().toLowerCase(Locale.ROOT), Map.Entry::getValue)))
                                    .withTerminationReason(terminationReason));
                            return;
                        }
                        catch (GenerationGrading.GradingConflictException conflict) {
                            emitter.milestone(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.ERROR, conflict.getMessage()).withTerminationReason(terminationReason));
                            return;
                        }
                        catch (RuntimeException e) {
                            log.error("Failed to persist generated exercise {}", exerciseId, e);
                            if (!canContinueSave(exerciseId, jobId, state.heartbeatLost)) {
                                reportContinuationFailure(emitter, terminationReason);
                                return;
                            }
                            emitter.milestone(ExerciseGenerationEventDTO
                                    .of(ExerciseGenerationEventDTO.Type.ERROR, "The generated exercise passed verification but could not be saved. Nothing was changed.")
                                    .withTerminationReason(terminationReason));
                            return;
                        }
                        if (!canContinueSave(exerciseId, jobId, state.heartbeatLost)) {
                            reportUncertainLiveSave(verdict, emitter, terminationReason);
                            return;
                        }
                        List<String> placementWarnings = List.of();
                        if (event.variantPreparation() != null) {
                            try {
                                journal.beforeMutation(jobId, exerciseToPersist, user, outcome.seedRepositoryHeads(), persistenceService.repositoryBranch(exerciseToPersist));
                                placementWarnings = variants.place(event, () -> {
                                    if (!canContinueSave(exerciseId, jobId, state.heartbeatLost)) {
                                        throw new IllegalStateException("Variant placement lost its destination reservation");
                                    }
                                });
                            }
                            catch (RuntimeException placementFailure) {
                                log.error("Verified variant {} was saved, but placement did not complete", exerciseId, placementFailure);
                                emitter.milestone(ExerciseGenerationEventDTO
                                        .done("The verified variant was saved, but its requested placement did not complete. Inspect the exercise and group before continuing.",
                                                ExerciseGenerationEventDTO.CompletionStatus.PARTIAL, verdict, true,
                                                persistResult.postPersistHeads().entrySet().stream()
                                                        .collect(Collectors.toUnmodifiableMap(entry -> entry.getKey().name().toLowerCase(Locale.ROOT), Map.Entry::getValue)),
                                                persistResult.savedExerciseVersionId())
                                        .withTerminationReason(terminationReason));
                                return;
                            }
                        }
                        if (isNoOpPersist(persistResult) && event.variantPreparation() == null) {
                            boolean instructorReviewRequired = outcome.specFidelityReport().hasBlockingFindings() || !placementWarnings.isEmpty();
                            int reviewNoteCount = outcome.specFidelityReport().findings().isEmpty() ? 0
                                    : reviewService.attachFindings(exerciseToPersist, user, outcome.specFidelityReport());
                            String message = event.variantPreparation() == null ? "The generated exercise already matched the current exercise. No changes were needed."
                                    : "The variant matched its copied source. No artifact changes were needed.";
                            if (!placementWarnings.isEmpty()) {
                                message += " " + String.join(" ", placementWarnings);
                            }
                            if (outcome.specFidelityReport().hasBlockingFindings()) {
                                message += " Automated quality review found issues that require instructor review.";
                            }
                            if (reviewNoteCount == GenerationReviewService.REVIEW_COMMENTS_FAILED) {
                                message += " Review notes could not be attached; inspect the exercise manually.";
                            }
                            else if (reviewNoteCount == 1) {
                                message += " 1 review note was added for your attention.";
                            }
                            else if (reviewNoteCount > 1) {
                                message += " " + reviewNoteCount + " review notes were added for your attention.";
                            }
                            emitter.milestone(
                                    ExerciseGenerationEventDTO
                                            .done(message,
                                                    instructorReviewRequired ? ExerciseGenerationEventDTO.CompletionStatus.NEEDS_REVIEW
                                                            : ExerciseGenerationEventDTO.CompletionStatus.SUCCESS,
                                                    verdict, false, Map.of())
                                            .withTerminationReason(terminationReason));
                            return;
                        }
                        if (!canContinueSave(exerciseId, jobId, state.heartbeatLost)) {
                            reportUncertainLiveSave(verdict, emitter, terminationReason);
                            return;
                        }
                        Long savedVersionId;
                        try {
                            savedVersionId = journal.afterMutation(jobId, exerciseToPersist, user, persistResult);
                        }
                        catch (GenerationIncompleteException recoveryFailure) {
                            log.error("Saved exercise {} without a complete recovery record", exerciseId, recoveryFailure);
                            reportUncertainLiveSave(verdict, emitter, terminationReason);
                            return;
                        }
                        Map<RepositoryType, String> savedRepositoryHeads = new EnumMap<>(RepositoryType.class);
                        savedRepositoryHeads.putAll(outcome.seedRepositoryHeads());
                        savedRepositoryHeads.putAll(persistResult.postPersistHeads());
                        int reviewNoteCount;
                        if (outcome.specFidelityReport().findings().isEmpty()) {
                            reviewNoteCount = reviewService.attachFindings(exerciseToPersist, user, outcome.specFidelityReport());
                        }
                        else if (savedVersionId == null) {
                            log.warn("Could not attach generation review findings to exercise {} because its save did not create an identifiable exercise version", exerciseId);
                            reviewNoteCount = GenerationReviewService.REVIEW_COMMENTS_FAILED;
                        }
                        else {
                            reviewNoteCount = reviewService.attachFindings(exerciseToPersist, user, outcome.specFidelityReport(), savedVersionId, Map.copyOf(savedRepositoryHeads));
                        }
                        String reviewNotes = reviewNoteCount == GenerationReviewService.REVIEW_COMMENTS_FAILED
                                ? " Review notes could not be attached; inspect the generated exercise manually."
                                : reviewNoteCount == 1 ? " 1 review note was added for your attention."
                                        : reviewNoteCount > 1 ? " " + reviewNoteCount + " review notes were added for your attention." : "";
                        String savedMessage = event.mode() == GenerationMode.ADAPT ? "The exercise was adapted and saved. Review the changes."
                                : "The exercise was generated and saved. Review the changes.";
                        if (event.variantPreparation() != null) {
                            savedMessage = "The verified variant was saved as a separate exercise. The source content was not changed.";
                        }
                        if (!placementWarnings.isEmpty()) {
                            savedMessage += " " + String.join(" ", placementWarnings);
                        }
                        if (!canContinueSave(exerciseId, jobId, state.heartbeatLost)) {
                            reportUncertainLiveSave(verdict, emitter, terminationReason);
                            return;
                        }
                        boolean instructorReviewRequired = outcome.specFidelityReport().hasBlockingFindings() || !placementWarnings.isEmpty();
                        if (outcome.specFidelityReport().hasBlockingFindings()) {
                            savedMessage += " Automated quality review found issues that require instructor review.";
                        }
                        if (savedVersionId != null && event.mode() == GenerationMode.GENERATE && event.variantPreparation() == null && event.sourceBrief() != null) {
                            try {
                                jobService.retainArtifacts(exerciseId, jobId, user.getLogin(), RetainedArtifacts.saved(jobId, savedVersionId, outcome, persistResult));
                            }
                            catch (RuntimeException e) {
                                // Advisory evidence must never turn a completed save into a failed run.
                                log.warn("Teaching review unavailable for generation job {} ({})", jobId, e.getClass().getSimpleName());
                            }
                        }
                        emitter.milestone(ExerciseGenerationEventDTO
                                .done(savedMessage + reviewNotes,
                                        instructorReviewRequired ? ExerciseGenerationEventDTO.CompletionStatus.NEEDS_REVIEW : ExerciseGenerationEventDTO.CompletionStatus.SUCCESS,
                                        verdict, true,
                                        persistResult.postPersistHeads().entrySet().stream().collect(
                                                Collectors.toUnmodifiableMap(entry -> entry.getKey().name().toLowerCase(Locale.ROOT), Map.Entry::getValue)),
                                        savedVersionId)
                                .withTerminationReason(terminationReason));
                    }
                }
            }
            catch (RuntimeException e) {
                log.error("Exercise generation job {} failed", jobId, e);
                emitter.milestone(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.ERROR, "Generation failed.").withTerminationReason(TerminationReason.RUN_FAILED));
            }
            finally {
                if (!savedToExercise) {
                    retainUnsavedCandidate(exerciseId, jobId, user, outcome);
                }
            }
        }
        catch (RuntimeException | LinkageError e) {
            fail(jobId, observation, emitter, e);
        }
    }

    private static void fail(String jobId, Observation observation, GenerationProgressEmitter emitter, Throwable failure) {
        observation.error(failure);
        log.error("Exercise generation job {} failed before producing a terminal outcome", jobId, failure);
        emitter.milestone(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.ERROR, "Generation failed.").withTerminationReason(TerminationReason.RUN_FAILED));
    }

    private void cleanup(GenerationStartedEvent event, Observation observation, RunState state) {
        long exerciseId = event.exercise().getId();
        String jobId = event.jobId();
        try {
            shutdownGuard.leavePointOfNoReturn();
            cancelScheduled(state.deadlineFuture);
            cancelScheduled(state.heartbeatFuture);
            // Seal cancellation and exceptional exits that did not publish a worker terminal event.
            try {
                jobService.sealTokenAccountingOnWorkerExit(exerciseId, jobId);
            }
            finally {
                clearJobAndReleaseBudget(exerciseId, jobId, event, state.tokenAccountingFailed.get(), state.recoveryRequired.get());
            }
        }
        finally {
            observation.stop();
        }
    }

    /** A scoped adaptation must have a complete, approved comparison before the normal save checks. */
    private boolean refinementApproved(GenerationStartedEvent event, GenerationOutcome outcome, GenerationProgressEmitter emitter, AtomicBoolean heartbeatLost) {
        if (event.refinementScope() == null) {
            return true;
        }
        var deadline = effectiveDeadlineAt(event.deadlineAt());
        if (deadline != null && Instant.now().isBefore(deadline)) {
            ExerciseRefinementPreviewDTO proposal;
            try {
                proposal = outcome.preview(event.jobId(), event.refinementScope(), deadline);
            }
            catch (IllegalArgumentException rejected) {
                emitter.milestone(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.ERROR, rejected.getMessage() + " Nothing was saved."));
                return false;
            }
            if (jobService.awaitApproval(event, proposal, emitter::awaitingApproval, () -> heartbeatLost.get() || jobService.isCancelled(event.jobId()))) {
                return true;
            }
        }
        emitter.milestone(ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.CANCELLED, "The revision was not approved before the run ended. Nothing was saved."));
        return false;
    }

    /** Retains unsaved output as bounded, owner-only evidence; does not modify the exercise. */
    private void retainUnsavedCandidate(long exerciseId, String jobId, User user, GenerationOutcome outcome) {
        // Check emptiness after retention bounds and screening have been applied.
        ExerciseGenerationRetainedArtifactsDTO candidate = RetainedArtifacts.of(jobId, outcome.capturedProducedFiles(), outcome.producedProblemStatement(), outcome.specDocument());
        if (candidate.isEmpty()) {
            return;
        }
        jobService.retainArtifacts(exerciseId, jobId, user.getLogin(), candidate);
    }

    private void clearJobAndReleaseBudget(long exerciseId, String jobId, GenerationStartedEvent event, boolean tokenAccountingFailed, boolean recoveryRequired) {
        try {
            if (recoveryRequired) {
                jobService.retainIncompleteGenerationSlot(exerciseId, jobId);
            }
            else {
                jobService.clearJob(exerciseId, jobId);
            }
        }
        finally {
            if (tokenAccountingFailed) {
                generationBudgetService.retainReservationForBudgetWindow(event.budgetReservationId());
            }
            else {
                releaseBudgetReservation(event);
            }
        }
    }

    private void releaseBudgetReservation(GenerationStartedEvent event) {
        generationBudgetService.releaseReservation(event.budgetReservationId());
    }

    private static String conciseReason(String reason) {
        String normalized = WHITESPACE.matcher(reason).replaceAll(" ").trim();
        return normalized.length() <= 600 ? normalized : normalized.substring(0, 597) + "...";
    }

    /** Stops model work at the deadline without cancelling a verified candidate's subsequent save. */
    private ScheduledFuture<?> scheduleDeadline(AtomicBoolean deadlineExceeded, Instant deadlineAt) {
        Instant effectiveDeadlineAt = effectiveDeadlineAt(deadlineAt);
        if (effectiveDeadlineAt == null) {
            return null;
        }
        return taskScheduler.schedule(() -> deadlineExceeded.set(true), effectiveDeadlineAt);
    }

    private ScheduledFuture<?> scheduleHeartbeat(long exerciseId, String jobId, AtomicBoolean heartbeatLost) {
        if (ownerHeartbeatInterval == null || ownerHeartbeatInterval.isZero() || ownerHeartbeatInterval.isNegative()) {
            return null;
        }
        return taskScheduler.scheduleWithFixedDelay(() -> {
            try {
                if (jobService.heartbeat(exerciseId, jobId)) {
                    return;
                }
            }
            catch (RuntimeException e) {
                log.warn("Could not prove ownership while refreshing the heartbeat for generation job {}; aborting the run while heartbeat retries continue", jobId, e);
            }
            markOwnershipLost(exerciseId, jobId, heartbeatLost);
        }, ownerHeartbeatInterval);
    }

    private boolean stillOwnsMutationSlot(long exerciseId, String jobId, AtomicBoolean heartbeatLost) {
        if (heartbeatLost.get()) {
            return false;
        }
        try {
            return jobService.isOwnedActiveJob(exerciseId, jobId);
        }
        catch (RuntimeException e) {
            log.warn("Could not validate ownership of the mutation slot for generation job {}; aborting further side effects", jobId, e);
            markOwnershipLost(exerciseId, jobId, heartbeatLost);
            return false;
        }
    }

    private boolean canContinueSave(long exerciseId, String jobId, AtomicBoolean heartbeatLost) {
        return stillOwnsMutationSlot(exerciseId, jobId, heartbeatLost);
    }

    private void markOwnershipLost(long exerciseId, String jobId, AtomicBoolean heartbeatLost) {
        heartbeatLost.set(true);
        try {
            jobService.requestSystemCancellation(exerciseId, jobId, cancellationMessage(false, false, true));
        }
        catch (RuntimeException e) {
            log.warn("Could not publish system cancellation after generation job {} lost ownership; the local cancellation guard remains closed", jobId, e);
        }
    }

    private static void reportContinuationFailure(GenerationProgressEmitter emitter, @Nullable TerminationReason terminationReason) {
        emitter.milestone(ExerciseGenerationEventDTO
                .of(ExerciseGenerationEventDTO.Type.ERROR, "Generation stopped because job ownership could not be verified. Further changes were aborted.")
                .withTerminationReason(terminationReason));
    }

    private static void reportUncertainLiveSave(ExerciseGenerationVerdictDTO verdict, GenerationProgressEmitter emitter, @Nullable TerminationReason terminationReason) {
        emitter.milestone(ExerciseGenerationEventDTO.done(
                "The live save may be incomplete or the save may already have completed, but the job could not safely continue; manual review is required. No further durable side effects were started after the stop was detected.",
                ExerciseGenerationEventDTO.CompletionStatus.PARTIAL, verdict, true).withTerminationReason(terminationReason));
    }

    /** Distinguishes budget and unavailable-review stops from user cancellation without replacing the worker's own conclusion. */
    @Nullable
    static TerminationReason refineTerminationReason(@Nullable TerminationReason reason, boolean deadlineExceeded, boolean tokenBudgetExceeded,
            boolean accountingReviewUnavailable) {
        if (reason != TerminationReason.CANCELLED) {
            return reason;
        }
        if (deadlineExceeded) {
            return TerminationReason.DEADLINE_EXCEEDED;
        }
        if (tokenBudgetExceeded) {
            return TerminationReason.TOKEN_BUDGET_EXHAUSTED;
        }
        return accountingReviewUnavailable ? TerminationReason.REVIEW_UNAVAILABLE : TerminationReason.CANCELLED;
    }

    private ProviderUsageSink budgetedUsageSink(Consumer<ChatResponse> delegate, long exerciseId, String jobId, AtomicBoolean tokenBudgetExceeded,
            AtomicBoolean tokenAccountingFailed, long runTokenBudget, GenerationLiveUsage liveUsage) {
        return new ProviderUsageSink() {

            @Override
            public void recordToolCalls(long count) {
                jobService.recordToolCalls(jobId, count);
            }

            @Override
            public void recordTurn() {
                jobService.recordAgentTurn(jobId);
            }

            @Override
            public void recordAttempt() {
                jobService.recordAttempt(jobId);
            }

            @Override
            public void accept(ChatResponse response) {
                try {
                    delegate.accept(response);
                }
                catch (GenerationJobService.TokenUsageAccountingException e) {
                    markUncertain();
                    return;
                }

                // Account for the response that crosses the budget, too.
                long total = liveUsage.addBillableTokens(response);
                if (runTokenBudget <= 0) {
                    return;
                }
                if (total >= runTokenBudget && tokenBudgetExceeded.compareAndSet(false, true)) {
                    // Stop model calls without cancelling permission to save a verified candidate.
                    log.info("Exercise generation job {} reached its token budget; stopping after the current model response", jobId);
                }
            }

            @Override
            public void markUncertain() {
                if (tokenAccountingFailed.compareAndSet(false, true)) {
                    log.warn("Exercise generation job {} stopped because provider token usage could not be determined", jobId);
                    jobService.markTokenAccountingIncomplete(jobId);
                    // Incomplete accounting stops further model calls but permits saving a verified candidate.
                }
            }
        };
    }

    private static void cancelScheduled(ScheduledFuture<?> future) {
        if (future != null) {
            future.cancel(false);
        }
    }

    private boolean isDeadlineExceeded(Instant deadlineAt) {
        return deadlineAt != null && !Instant.now().isBefore(deadlineAt);
    }

    private Instant effectiveDeadlineAt(Instant admissionDeadlineAt) {
        if (admissionDeadlineAt != null) {
            return admissionDeadlineAt;
        }
        if (maxJobDuration == null || maxJobDuration.isZero() || maxJobDuration.isNegative()) {
            return null;
        }
        return Instant.now().plus(maxJobDuration);
    }

    private static String cancellationMessage(boolean deadlineExceeded, boolean tokenBudgetExceeded, boolean heartbeatLost) {
        if (deadlineExceeded) {
            return "Generation stopped because it exceeded the configured time limit. Nothing was changed.";
        }
        if (tokenBudgetExceeded) {
            return "Generation stopped because it exceeded the configured token budget. Nothing was changed.";
        }
        if (heartbeatLost) {
            return "Generation stopped because this node lost ownership of the job. Nothing was changed.";
        }
        return "Generation was cancelled. Nothing was changed.";
    }

    private static Long courseIdOf(ProgrammingExercise exercise) {
        Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
        return course == null ? null : course.getId();
    }

    /** A no-op must preserve the preceding save's undo baseline. */
    private static boolean isNoOpPersist(GenerationPersistenceService.PersistResult persistResult) {
        // Grading can change without repository or metadata changes, even if no version was recorded.
        return persistResult.postPersistHeads().isEmpty() && !persistResult.metadataChanged() && persistResult.savedExerciseVersionId() == null
                && persistResult.previousGrading().equals(persistResult.savedGrading());
    }

    private static ExerciseGenerationVerdictDTO toVerdict(VerificationResult verification) {
        if (verification == null) {
            return null;
        }
        return new ExerciseGenerationVerdictDTO(verification.mechanicallyVerified(), verification.solutionPassed(), verification.templateFailed(), verification.testCount(),
                verification.verifiedExamples() == 0 ? null : verification.verifiedExamples(), verification.reasons());
    }

    private ProgrammingExercise reloadDraftExerciseBeforeLiveMutation(long exerciseId) {
        ProgrammingExercise exercise = programmingExerciseRepository.findWithAllParticipationsById(exerciseId)
                .orElseThrow(() -> new IllegalStateException("Generation cannot be saved because the exercise no longer exists."));
        if (GenerationRequestService.hasReleaseDateInThePast(exercise)) {
            throw new IllegalStateException("Hyperion generation can only modify unreleased draft exercises.");
        }
        Set<StudentParticipation> studentParticipations = exercise.getStudentParticipations();
        if (studentParticipations != null && !studentParticipations.isEmpty()) {
            throw new IllegalStateException("Hyperion generation can only modify exercises without student participations.");
        }
        return exercise;
    }

    private boolean isStillDraftWithoutParticipations(long exerciseId) {
        return programmingExerciseRepository.isUnreleasedAndWithoutStudentParticipations(exerciseId);
    }
}
