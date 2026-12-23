package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectInserter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseVersionService;
import de.tum.cit.aet.artemis.hyperion.config.HyperionExerciseGenerationEnabled;
import de.tum.cit.aet.artemis.hyperion.dto.GenerationMode;
import de.tum.cit.aet.artemis.hyperion.runtime.security.HyperionSecretMaterialPolicy;
import de.tum.cit.aet.artemis.hyperion.runtime.workspace.BinaryContent;
import de.tum.cit.aet.artemis.hyperion.service.HyperionExerciseTitleSanitizer;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.GenerationLiveSaveService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.GenerationOutcome;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.profile.LanguageGenerationProfile;
import de.tum.cit.aet.artemis.localci.service.ci.ContinuousIntegrationTriggerService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.FileType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPush;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.TestPushBuildContext;
import de.tum.cit.aet.artemis.programming.exception.ContinuousIntegrationException;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseTestCaseRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseCreationScheduleService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseParticipationService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseTaskService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingSubmissionService;
import de.tum.cit.aet.artemis.programming.service.RepositoryService;
import de.tum.cit.aet.artemis.programming.service.TestRepositoryPushService;

/**
 * Saves verified repositories, metadata and grading, then records an exercise version.
 * Repository pushes use expected-head leases. In-process commit failures compensate earlier pushes in reverse order;
 * ambiguous remote state and later finalization failures require manual reconciliation.
 */
@Lazy
@Service
@Conditional(HyperionExerciseGenerationEnabled.class)
public class GenerationPersistenceService {

    private final ProgrammingExerciseBuildConfigRepository buildConfigRepository;

    private static final Logger log = LoggerFactory.getLogger(GenerationPersistenceService.class);

    private static final HyperionSecretMaterialPolicy SECRET_MATERIAL_POLICY = new HyperionSecretMaterialPolicy();

    private final String defaultBranch;

    private final GitService gitService;

    private final RepositoryService repositoryService;

    private final ProgrammingExerciseParticipationService participationService;

    private final ContinuousIntegrationTriggerService continuousIntegrationTriggerService;

    private final TestRepositoryPushService testPushService;

    private final ProgrammingSubmissionService programmingSubmissionService;

    private final ExerciseVersionService exerciseVersionService;

    private final ProgrammingExerciseTestCaseRepository testCaseRepository;

    private final ResultRepository resultRepository;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final ProgrammingExerciseTaskService programmingExerciseTaskService;

    private final ProblemStatementMetadataUpdateService problemStatementMetadataUpdateService;

    private final TempFileUtilService tempFileUtilService;

    private final GenerationLiveSaveService liveSaves;

    private final GenerationGrading gradingService;

    private final Duration testCaseSyncTimeout;

    private final Duration testCaseSyncPoll;

    @Autowired
    public GenerationPersistenceService(ProgrammingExerciseBuildConfigRepository buildConfigRepository,
            @Value("${artemis.version-control.default-branch:main}") String defaultBranch,
            @Value("${artemis.hyperion.generation.test-case-sync-timeout:PT10M}") Duration testCaseSyncTimeout,
            @Value("${artemis.hyperion.generation.test-case-sync-poll:PT3S}") Duration testCaseSyncPoll, GitService gitService, RepositoryService repositoryService,
            ProgrammingExerciseParticipationService participationService, ContinuousIntegrationTriggerService continuousIntegrationTriggerService,
            TestRepositoryPushService testPushService, ProgrammingSubmissionService programmingSubmissionService, ExerciseVersionService exerciseVersionService,
            ProgrammingExerciseTestCaseRepository testCaseRepository, ResultRepository resultRepository, ProgrammingExerciseRepository programmingExerciseRepository,
            ProgrammingExerciseTaskService programmingExerciseTaskService, ProgrammingExerciseCreationScheduleService programmingExerciseCreationScheduleService,
            ProblemStatementMetadataUpdateService problemStatementMetadataUpdateService, TempFileUtilService tempFileUtilService, GenerationLiveSaveService liveSaves) {
        this(defaultBranch, gitService, repositoryService, participationService, continuousIntegrationTriggerService, testPushService, programmingSubmissionService,
                exerciseVersionService, testCaseRepository, resultRepository, programmingExerciseRepository, programmingExerciseTaskService,
                programmingExerciseCreationScheduleService, problemStatementMetadataUpdateService, tempFileUtilService, testCaseSyncTimeout, testCaseSyncPoll,
                buildConfigRepository, liveSaves);
    }

    // Package-private so tests can shrink the sync wait instead of sleeping for seconds.
    GenerationPersistenceService(String defaultBranch, GitService gitService, RepositoryService repositoryService, ProgrammingExerciseParticipationService participationService,
            ContinuousIntegrationTriggerService continuousIntegrationTriggerService, TestRepositoryPushService testPushService,
            ProgrammingSubmissionService programmingSubmissionService, ExerciseVersionService exerciseVersionService, ProgrammingExerciseTestCaseRepository testCaseRepository,
            ResultRepository resultRepository, ProgrammingExerciseRepository programmingExerciseRepository, ProgrammingExerciseTaskService programmingExerciseTaskService,
            ProgrammingExerciseCreationScheduleService programmingExerciseCreationScheduleService, ProblemStatementMetadataUpdateService problemStatementMetadataUpdateService,
            TempFileUtilService tempFileUtilService, Duration testCaseSyncTimeout, Duration testCaseSyncPoll, ProgrammingExerciseBuildConfigRepository buildConfigRepository,
            GenerationLiveSaveService liveSaves) {
        this.liveSaves = liveSaves;
        this.defaultBranch = defaultBranch;
        this.buildConfigRepository = buildConfigRepository;
        this.gitService = gitService;
        this.repositoryService = repositoryService;
        this.participationService = participationService;
        this.continuousIntegrationTriggerService = continuousIntegrationTriggerService;
        this.testPushService = testPushService;
        this.programmingSubmissionService = programmingSubmissionService;
        this.exerciseVersionService = exerciseVersionService;
        this.testCaseRepository = testCaseRepository;
        this.resultRepository = resultRepository;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.programmingExerciseTaskService = programmingExerciseTaskService;
        this.problemStatementMetadataUpdateService = problemStatementMetadataUpdateService;
        this.tempFileUtilService = tempFileUtilService;
        this.gradingService = new GenerationGrading(testCaseRepository, programmingExerciseCreationScheduleService);
        this.testCaseSyncTimeout = testCaseSyncTimeout;
        this.testCaseSyncPoll = testCaseSyncPoll;
    }

    private static final RepositoryType[] PERSIST_ORDER = { RepositoryType.TEMPLATE, RepositoryType.SOLUTION, RepositoryType.TESTS };

    public record PersistResult(Map<RepositoryType, String> prePersistHeads, Map<RepositoryType, String> postPersistHeads, String persistedProblemStatement, String persistedTitle,
            String repositoryBranch, boolean metadataChanged, Long savedExerciseVersionId, GenerationGrading.Snapshot previousGrading, GenerationGrading.Snapshot savedGrading) {
    }

    public PersistResult persist(ProgrammingExercise exercise, User user, GenerationOutcome outcome) {
        return persist(exercise, user, outcome, exercise.getProblemStatement(), exercise.getTitle());
    }

    public PersistResult persist(ProgrammingExercise exercise, User user, GenerationOutcome outcome, String expectedProblemStatement, String expectedTitle) {
        return persistWithCommitMessage(exercise, user, outcome, expectedProblemStatement, expectedTitle, GenerationMode.GENERATE, "Generate exercise with Hyperion", () -> true,
                () -> {
                });
    }

    public PersistResult persist(ProgrammingExercise exercise, User user, GenerationOutcome outcome, String expectedProblemStatement, String expectedTitle, String jobId,
            BooleanSupplier stillOwnsMutationSlot) {
        return persist(exercise, user, outcome, expectedProblemStatement, expectedTitle, jobId, GenerationMode.GENERATE, stillOwnsMutationSlot);
    }

    public PersistResult persist(ProgrammingExercise exercise, User user, GenerationOutcome outcome, String expectedProblemStatement, String expectedTitle, String jobId,
            GenerationMode mode, BooleanSupplier stillOwnsMutationSlot) {
        return persist(exercise, user, outcome, expectedProblemStatement, expectedTitle, jobId, mode, stillOwnsMutationSlot, () -> {
        });
    }

    public PersistResult persist(ProgrammingExercise exercise, User user, GenerationOutcome outcome, String expectedProblemStatement, String expectedTitle, String jobId,
            GenerationMode mode, BooleanSupplier stillOwnsMutationSlot, Runnable beforeDurableMutation) {
        String operation = mode == GenerationMode.ADAPT ? "Adapt" : "Generate";
        return persistWithCommitMessage(exercise, user, outcome, expectedProblemStatement, expectedTitle, mode, operation + " exercise with Hyperion (" + jobId + ")",
                stillOwnsMutationSlot, beforeDurableMutation);
    }

    private PersistResult persistWithCommitMessage(ProgrammingExercise exercise, User user, GenerationOutcome outcome, String expectedProblemStatement, String expectedTitle,
            GenerationMode mode, String commitMessage, BooleanSupplier stillOwnsMutationSlot, Runnable beforeDurableMutation) {
        if (exercise.isExamExercise()) {
            throw new IllegalArgumentException("Whole-exercise generation is available only for course exercises.");
        }
        var reservation = liveSaves.reserveWrite(exercise.getId());
        PersistResult saved;
        try {
            try {
                saved = persistCoordinated(exercise, user, outcome, expectedProblemStatement, expectedTitle, mode, commitMessage, () -> {
                    reservation.verify();
                    return stillOwnsMutationSlot.getAsBoolean();
                }, beforeDurableMutation);
            }
            catch (GenerationIncompleteException failure) {
                if (failure.liveExerciseChanged()) {
                    reservation.retain();
                }
                throw failure;
            }
        }
        catch (RuntimeException | Error failure) {
            try {
                reservation.close();
            }
            catch (RuntimeException | Error releaseFailure) {
                failure.addSuppressed(releaseFailure);
            }
            throw failure;
        }
        try {
            reservation.close();
        }
        catch (RuntimeException failure) {
            throw new GenerationIncompleteException("The exercise was saved, but releasing its reservation failed; manual reconciliation is required", failure, true,
                    saved.postPersistHeads());
        }
        return saved;
    }

    private PersistResult persistCoordinated(ProgrammingExercise exercise, User user, GenerationOutcome outcome, String expectedProblemStatement, String expectedTitle,
            GenerationMode mode, String commitMessage, BooleanSupplier stillOwnsMutationSlot, Runnable beforeDurableMutation) {
        if (!outcome.isMechanicallyVerified()) {
            throw new IllegalArgumentException("Refusing to persist an exercise that did not pass mechanical verification");
        }
        requirePersistenceInputsSafe(outcome);
        ProgrammingExercise current = programmingExerciseRepository.findByIdWithAuxiliaryRepositoriesElseThrow(exercise.getId());
        if (!LanguageGenerationProfile.isSupported(current, buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(exercise.getId()),
                !current.getAuxiliaryRepositories().isEmpty()) || current.getProjectType() != exercise.getProjectType()) {
            // The candidate was verified with the authorized project type's build tool; another type, even a supported one, was never verified.
            throw new IllegalStateException("The exercise configuration changed and is no longer supported for generation");
        }
        GenerationGrading.validatePlan(current, outcome.testPlanJson());
        GenerationGrading.Snapshot previousGrading = gradingService.capture(exercise.getId());
        Runnable beforeFirstDurableMutation = oneShot(beforeDurableMutation);
        String repositoryBranch = repositoryBranch(exercise);
        // Captured before writing, so a later failure can revert the already-committed repositories to a consistent pre-generation state.
        Map<RepositoryType, String> prePersistHashes = new EnumMap<>(RepositoryType.class);
        Map<RepositoryType, String> postPersistHashes = new EnumMap<>(RepositoryType.class);
        List<RepositoryType> committed = new ArrayList<>();
        String testsCommitHash = null;
        TestsBuildSignal testsBuildSignal = null;
        String producedProblemStatement = outcome.producedProblemStatement();
        String targetTitle = exercise.getTitle();
        boolean shouldSaveProblemStatement = !producedProblemStatement.isBlank() && !producedProblemStatement.equals(exercise.getProblemStatement());
        // Only from scratch: the brief-derived draft title yields to a valid generated H1. An adapt run keeps the instructor's title.
        if (mode == GenerationMode.GENERATE && shouldSaveProblemStatement && (exercise.getProblemStatement() == null || exercise.getProblemStatement().isBlank())) {
            String generatedTitle = HyperionExerciseTitleSanitizer.fromProblemStatementHeading(producedProblemStatement);
            if (generatedTitle != null) {
                targetTitle = generatedTitle;
            }
        }
        assertStillOwnsMutationSlot(stillOwnsMutationSlot);
        assertMetadataMatches(exercise, expectedProblemStatement, expectedTitle);
        try {
            for (RepositoryType repositoryType : PERSIST_ORDER) {
                assertStillOwnsMutationSlot(stillOwnsMutationSlot);
                Map<String, String> producedFiles = outcome.producedFiles(repositoryType);
                if (repositoryType == RepositoryType.TESTS && producedFiles != null && !producedFiles.isEmpty()) {
                    testsBuildSignal = prepareTestsBuildSignal(exercise, null);
                }
                String commitHash = commitRepository(exercise, user, repositoryType, producedFiles, outcome.candidatePaths(repositoryType),
                        outcome.seedRepositoryHeads().get(repositoryType), repositoryBranch, mode, commitMessage, prePersistHashes, postPersistHashes, stillOwnsMutationSlot,
                        beforeFirstDurableMutation);
                if (commitHash != null) {
                    committed.add(repositoryType);
                    if (repositoryType == RepositoryType.TESTS) {
                        testsCommitHash = commitHash;
                        Long pushId = testPushService.record(new TestRepositoryPush(exercise, user, TestRepositoryPush.Origin.HYPERION, repositoryBranch,
                                prePersistHashes.get(RepositoryType.TESTS), commitHash));
                        testsBuildSignal = testsBuildSignal.withPush(commitHash, pushId);
                    }
                }
            }
            assertRepositoryHeadsStillMatch(exercise, repositoryBranch, outcome.seedRepositoryHeads(), postPersistHashes);
        }
        catch (RuntimeException e) {
            boolean fullyReverted = compensateAndResyncBaseline(exercise, user, repositoryBranch, committed, prePersistHashes, postPersistHashes);
            // The ambiguous push is not in `committed`; report it separately from compensated repositories.
            boolean ambiguousRemoteState = e instanceof AmbiguousCommitFailure;
            boolean liveExerciseChanged = ambiguousRemoteState || !fullyReverted;

            Map<RepositoryType, String> reportedCommits = new EnumMap<>(RepositoryType.class);
            if (!fullyReverted) {
                reportedCommits.putAll(postPersistHashes);
            }
            String ambiguityNote = "";
            if (ambiguousRemoteState) {
                AmbiguousCommitFailure ambiguousFailure = (AmbiguousCommitFailure) e;
                if (ambiguousFailure.possiblyPushedCommitHash() != null) {
                    reportedCommits.put(ambiguousFailure.repositoryType(), ambiguousFailure.possiblyPushedCommitHash());
                }
                ambiguityNote = " The remote state of the " + ambiguousFailure.repositoryType()
                        + " repository could not be verified after its push reported failure; treat the exercise as changed until a maintainer confirms the actual remote commit.";
            }
            String state = fullyReverted && !ambiguousRemoteState ? "the already-committed repositories were reverted to their previous state"
                    : "compensation could not fully revert every repository (" + committed + "); manual review is required before using the exercise";
            throw new GenerationIncompleteException("Saving the generated exercise failed after committing " + committed
                    + "; the generation is INCOMPLETE and must not be published. " + state + ambiguityNote + ". Cause: " + e.getMessage(), e, liveExerciseChanged,
                    Map.copyOf(reportedCommits));
        }

        if (shouldSaveProblemStatement) {
            try {
                assertStillOwnsMutationSlot(stillOwnsMutationSlot);
                // One narrow transaction (see ProblemStatementMetadataUpdateService): a task-rebuild failure rolls the metadata write back with it.
                saveProblemStatementIfUnchanged(exercise, producedProblemStatement, targetTitle, expectedProblemStatement, expectedTitle, beforeFirstDurableMutation);
            }
            catch (RuntimeException e) {
                throw new GenerationIncompleteException("Saving the generated exercise failed while updating the problem statement after committing " + committed
                        + "; the mechanically verified repository commits remain saved for instructor review, but metadata finalization is INCOMPLETE. Cause: " + e.getMessage(), e,
                        true, postPersistHashes);
            }
        }

        String expectedFinalProblemStatement = shouldSaveProblemStatement ? producedProblemStatement.trim() : expectedProblemStatement;
        String expectedFinalTitle = shouldSaveProblemStatement ? targetTitle : expectedTitle;
        Map<RepositoryType, String> persistedRepositoryHeads = new EnumMap<>(RepositoryType.class);
        persistedRepositoryHeads.putAll(outcome.seedRepositoryHeads());
        persistedRepositoryHeads.putAll(postPersistHashes);
        AtomicReference<MetadataSnapshot> persistedMetadata = new AtomicReference<>();
        Runnable finalizationGuard = () -> {
            assertStillOwnsMutationSlot(stillOwnsMutationSlot);
            assertRepositoryHeadsStillMatch(exercise, repositoryBranch, outcome.seedRepositoryHeads(), postPersistHashes);
            persistedMetadata.set(assertMetadataMatches(exercise, expectedFinalProblemStatement, expectedFinalTitle));
        };
        Long savedExerciseVersionId;
        GenerationGrading.Snapshot savedGrading;
        try {
            // Internal LocalVC pushes bypass the HTTP/SSH post-receive hook, so the canonical tests build must be triggered explicitly before waiting for test-case sync.
            savedExerciseVersionId = syncTestCasesAndRecordVersion(exercise, user, testsCommitHash != null ? testsBuildSignal : null, true, finalizationGuard,
                    persistedRepositoryHeads, () -> gradingService.apply(current, outcome.testPlanJson(), beforeFirstDurableMutation));
            savedGrading = gradingService.capture(exercise.getId());
        }
        catch (RuntimeException e) {
            throw new GenerationIncompleteException("Saving the generated exercise failed while recording the exercise version after committing " + committed
                    + "; the mechanically verified repository and metadata changes remain saved for instructor review, but finalization is INCOMPLETE. Cause: " + e.getMessage(), e,
                    true, postPersistHashes);
        }
        log.info("Persisted generated exercise {} after test-case synchronisation completed", exercise.getId());
        prePersistHashes.keySet().retainAll(postPersistHashes.keySet());
        MetadataSnapshot metadata = persistedMetadata.get();
        return new PersistResult(nonNullCopy(prePersistHashes), nonNullCopy(postPersistHashes), metadata.problemStatement(), metadata.title(), repositoryBranch,
                shouldSaveProblemStatement, savedExerciseVersionId, previousGrading, savedGrading);
    }

    private static void requirePersistenceInputsSafe(GenerationOutcome outcome) {
        String producedProblemStatement = outcome.producedProblemStatement();
        SECRET_MATERIAL_POLICY.requireSafe("persistence/problem-statement.md",
                producedProblemStatement == null ? new byte[0] : producedProblemStatement.getBytes(StandardCharsets.UTF_8));
        for (RepositoryType repositoryType : PERSIST_ORDER) {
            Map<String, String> producedFiles = outcome.producedFiles(repositoryType);
            if (producedFiles == null) {
                continue;
            }
            for (Map.Entry<String, String> file : producedFiles.entrySet()) {
                String content = file.getValue();
                SECRET_MATERIAL_POLICY.requireSafe("persistence/" + repositoryType.name().toLowerCase(Locale.ROOT) + "/" + file.getKey(),
                        content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private boolean compensateAndResyncBaseline(ProgrammingExercise exercise, User user, String repositoryBranch, List<RepositoryType> committed,
            Map<RepositoryType, String> prePersistHashes, Map<RepositoryType, String> postPersistHashes) {
        boolean testsCommitted = committed.contains(RepositoryType.TESTS);
        TestsBuildSignal compensationSignal = null;
        boolean signalPrepared = true;
        if (testsCommitted) {
            try {
                compensationSignal = prepareTestsBuildSignal(exercise, prePersistHashes.get(RepositoryType.TESTS));
            }
            catch (RuntimeException e) {
                signalPrepared = false;
                log.error("Could not capture the baseline test-build signal before compensating exercise {}; grading must be reviewed manually", exercise.getId(), e);
            }
        }
        var compensation = compensate(exercise, user, repositoryBranch, committed, prePersistHashes, postPersistHashes);
        if (compensationSignal != null) {
            compensationSignal = compensationSignal.withPush(compensationSignal.testsCommitHash(), compensation.testsPushId());
        }
        return compensation.fullyReverted() && (!testsCommitted || (signalPrepared && resyncBaselineTestsAfterCompensation(exercise, user, compensationSignal)));
    }

    private static Map<RepositoryType, String> nonNullCopy(Map<RepositoryType, String> source) {
        Map<RepositoryType, String> copy = new EnumMap<>(RepositoryType.class);
        for (Map.Entry<RepositoryType, String> entry : source.entrySet()) {
            if (entry.getValue() != null) {
                copy.put(entry.getKey(), entry.getValue());
            }
        }
        return Map.copyOf(copy);
    }

    /**
     * @param exercise destination exercise
     * @return branch shared by persistence and recovery, falling back to the deployment default
     */
    public String repositoryBranch(ProgrammingExercise exercise) {
        String branch = buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(exercise.getId()).getBranch();
        return branch == null || branch.isBlank() ? defaultBranch : branch;
    }

    private void assertRepositoryHeadsStillMatch(ProgrammingExercise exercise, String repositoryBranch, Map<RepositoryType, String> seedHeads,
            Map<RepositoryType, String> postPersistHeads) {
        for (RepositoryType repositoryType : PERSIST_ORDER) {
            String expectedHead = postPersistHeads.getOrDefault(repositoryType, seedHeads.get(repositoryType));
            LocalVCRepositoryUri uri = exercise.getRepositoryURI(repositoryType);
            if (expectedHead != null && (uri == null || !expectedHead.equals(gitService.getLastCommitHash(uri, repositoryBranch)))) {
                throw new IllegalStateException(
                        "The " + repositoryType + " repository changed while Hyperion was saving the generated exercise; refusing to finalize a stale repository set");
            }
        }
    }

    private static void assertStillOwnsMutationSlot(BooleanSupplier stillOwnsMutationSlot) {
        if (!stillOwnsMutationSlot.getAsBoolean()) {
            throw new IllegalStateException("Hyperion generation lost ownership of the exercise mutation slot; refusing to continue durable writes");
        }
    }

    private static Runnable oneShot(Runnable action) {
        AtomicBoolean started = new AtomicBoolean(false);
        return () -> {
            if (started.compareAndSet(false, true)) {
                action.run();
            }
        };
    }

    /**
     * Restores metadata and grading and records the reverted version after repository reset. A null build signal skips test synchronization.
     * Returns false on finalization failure; the repositories may already be reverted.
     */
    boolean resyncAfterRevertWithSignal(ProgrammingExercise exercise, User user, TestsBuildSignal testsBuildSignal, String problemStatement, String title,
            String expectedProblemStatement, String expectedTitle, Map<RepositoryType, String> repositoryCommitIds, GenerationGrading.Snapshot previousGrading,
            GenerationGrading.Snapshot savedGrading, BooleanSupplier stillOwnsMutationSlot) {
        assertStillOwnsMutationSlot(stillOwnsMutationSlot);
        if (!restoreProblemStatementIfUnchanged(exercise, problemStatement, title, expectedProblemStatement, expectedTitle)) {
            return false;
        }
        try {
            syncTestCasesAndRecordVersion(exercise, user, testsBuildSignal, true, () -> assertStillOwnsMutationSlot(stillOwnsMutationSlot), repositoryCommitIds,
                    () -> gradingService.restore(exercise.getId(), previousGrading, savedGrading));
            log.info("Re-synchronised exercise {} after reverting an adaptation", exercise.getId());
            return true;
        }
        catch (RuntimeException e) {
            log.error("Repositories and metadata were reverted for exercise {}, but the follow-up test-case sync/version update failed; manual review is required",
                    exercise.getId(), e);
            return false;
        }
    }

    boolean canRestoreGrading(long exerciseId, GenerationGrading.Snapshot previous, GenerationGrading.Snapshot saved) {
        return gradingService.canRestore(exerciseId, previous, saved);
    }

    public boolean canRestoreProblemStatementAndTitle(ProgrammingExercise exercise, String problemStatement, String title, String expectedProblemStatement, String expectedTitle) {
        return currentMetadataMatchingExpectedOrTarget(exercise, expectedProblemStatement, expectedTitle, problemStatement, title).isPresent();
    }

    /** Returns the saved version ID, or null for an unchanged snapshot or a tolerated finalization failure. */
    private Long syncTestCasesAndRecordVersion(ProgrammingExercise exercise, User user, TestsBuildSignal testsBuildSignal, boolean failOnFinalizationFailure,
            Runnable finalizationGuard, Map<RepositoryType, String> repositoryCommitIds, Runnable updateGrading) {
        finalizationGuard.run();
        if (testsBuildSignal != null) {
            testsBuildSignal = triggerTestsBuild(exercise, testsBuildSignal);
            awaitTestCaseSynchronization(exercise.getId(), testsBuildSignal, failOnFinalizationFailure);
        }
        // Grading-only changes still need the finalization guard, even without a new tests commit.
        finalizationGuard.run();
        updateGrading.run();
        finalizationGuard.run();
        try {
            return repositoryCommitIds.isEmpty() ? exerciseVersionService.createExerciseVersionOrThrow(exercise, user)
                    : exerciseVersionService.createExerciseVersionOrThrow(exercise, user, repositoryCommitIds);
        }
        catch (RuntimeException e) {
            if (failOnFinalizationFailure) {
                throw e;
            }
            log.warn("Failed to create exercise version for exercise {}: {}", exercise.getId(), e.getMessage());
            return null;
        }
    }

    private boolean resyncBaselineTestsAfterCompensation(ProgrammingExercise exercise, User user, TestsBuildSignal testsBuildSignal) {
        try {
            syncTestCasesAndRecordVersion(exercise, user, testsBuildSignal, true, () -> {
            }, Map.of(), () -> {
            });
            return true;
        }
        catch (RuntimeException e) {
            log.error("Could not re-sync test cases for exercise {} after compensating a failed generation persist; manual review is required", exercise.getId(), e);
            return false;
        }
    }

    private boolean restoreProblemStatementIfUnchanged(ProgrammingExercise exercise, String problemStatement, String title, String expectedProblemStatement, String expectedTitle) {
        try {
            Optional<MetadataSnapshot> currentMetadata = currentMetadataMatchingExpectedOrTarget(exercise, expectedProblemStatement, expectedTitle, problemStatement, title);
            if (currentMetadata.isEmpty()) {
                log.error("Could not restore the previous problem statement/title for exercise {} because it changed after the adaptation revert started", exercise.getId());
                return false;
            }
            MetadataSnapshot current = currentMetadata.get();
            // One narrow transaction (see ProblemStatementMetadataUpdateService): a task-rebuild failure rolls the metadata write back with it.
            int updatedRows = problemStatementMetadataUpdateService.updateProblemStatementAndTasks(exercise, problemStatement, title, current.problemStatement(), current.title());
            if (updatedRows != 1) {
                log.error("Could not restore the previous problem statement/title for exercise {} because it changed after the adaptation revert started", exercise.getId());
                return false;
            }
            return true;
        }
        catch (RuntimeException restoreFailure) {
            log.error("Could not restore the previous problem statement/title for exercise {} after reverting an adaptation; manual review is required", exercise.getId(),
                    restoreFailure);
            return false;
        }
    }

    private record MetadataSnapshot(String problemStatement, String title) {
    }

    private Optional<MetadataSnapshot> currentMetadataMatchingExpectedOrTarget(ProgrammingExercise exercise, String expectedProblemStatement, String expectedTitle,
            String targetProblemStatement, String targetTitle) {
        Optional<ProgrammingExercise> currentExercise = programmingExerciseRepository.findById(exercise.getId());
        if (currentExercise.isEmpty()) {
            return Optional.empty();
        }
        String currentProblemStatement = currentExercise.get().getProblemStatement();
        String currentTitle = currentExercise.get().getTitle();
        if (metadataPairMatches(exercise.getId(), currentProblemStatement, currentTitle, expectedProblemStatement, expectedTitle)
                || metadataPairMatches(exercise.getId(), currentProblemStatement, currentTitle, targetProblemStatement, targetTitle)) {
            return Optional.of(new MetadataSnapshot(currentProblemStatement, currentTitle));
        }
        return Optional.empty();
    }

    private boolean metadataPairMatches(long exerciseId, String currentProblemStatement, String currentTitle, String expectedProblemStatement, String expectedTitle) {
        return problemStatementMetadataMatches(exerciseId, currentProblemStatement, expectedProblemStatement)
                && Objects.equals(normalizeMetadata(currentTitle), normalizeMetadata(expectedTitle));
    }

    private boolean problemStatementMetadataMatches(long exerciseId, String currentProblemStatement, String expectedProblemStatement) {
        if (Objects.equals(normalizeMetadata(currentProblemStatement), normalizeMetadata(expectedProblemStatement))) {
            return true;
        }
        return Objects.equals(normalizeMetadata(problemStatementWithTaskIdsRenderedAsNames(exerciseId, currentProblemStatement)),
                normalizeMetadata(problemStatementWithTaskIdsRenderedAsNames(exerciseId, expectedProblemStatement)));
    }

    private String problemStatementWithTaskIdsRenderedAsNames(long exerciseId, String problemStatement) {
        if (problemStatement == null) {
            return null;
        }
        ProgrammingExercise copy = new ProgrammingExercise();
        copy.setId(exerciseId);
        copy.setProblemStatement(problemStatement);
        try {
            programmingExerciseTaskService.replaceTestIdsWithNames(copy);
        }
        catch (RuntimeException e) {
            log.debug("Could not canonicalize task ids while comparing Hyperion problem-statement metadata for exercise {}", exerciseId, e);
        }
        return copy.getProblemStatement();
    }

    private static String normalizeMetadata(String value) {
        return value == null ? null : value.replace("\r\n", "\n").replace('\r', '\n').trim();
    }

    private void saveProblemStatementIfUnchanged(ProgrammingExercise exercise, String problemStatement, String title, String expectedProblemStatement, String expectedTitle,
            Runnable beforeFirstDurableMutation) {
        String trimmedProblemStatement = problemStatement.trim();
        MetadataSnapshot current = currentMetadataMatchingExpectedOrTarget(exercise, expectedProblemStatement, expectedTitle, trimmedProblemStatement, title).orElseThrow(
                () -> new IllegalStateException("The problem statement/title changed while Hyperion was saving the generated exercise; refusing to overwrite manual edits"));
        beforeFirstDurableMutation.run();
        // One narrow transaction (see ProblemStatementMetadataUpdateService): a task-rebuild failure rolls the metadata write back with it.
        int updatedRows = problemStatementMetadataUpdateService.updateProblemStatementAndTasks(exercise, trimmedProblemStatement, title, current.problemStatement(),
                current.title());
        if (updatedRows != 1) {
            throw new IllegalStateException("The problem statement/title changed while Hyperion was saving the generated exercise; refusing to overwrite manual edits");
        }
    }

    private MetadataSnapshot assertMetadataMatches(ProgrammingExercise exercise, String expectedProblemStatement, String expectedTitle) {
        Optional<ProgrammingExercise> currentExercise = programmingExerciseRepository.findById(exercise.getId());
        if (currentExercise.isEmpty()
                || !metadataPairMatches(exercise.getId(), currentExercise.get().getProblemStatement(), currentExercise.get().getTitle(), expectedProblemStatement, expectedTitle)) {
            throw new IllegalStateException("The problem statement/title changed while Hyperion was saving the generated exercise; refusing to overwrite manual edits");
        }
        return new MetadataSnapshot(currentExercise.get().getProblemStatement(), currentExercise.get().getTitle());
    }

    Long recordRevertedTests(ProgrammingExercise exercise, User user, String branch, String from, String to) {
        return testPushService.record(new TestRepositoryPush(exercise, user, TestRepositoryPush.Origin.REVERT, branch, from, to));
    }

    private record Compensation(boolean fullyReverted, Long testsPushId) {
    }

    private Compensation compensate(ProgrammingExercise exercise, User user, String repositoryBranch, List<RepositoryType> committed, Map<RepositoryType, String> prePersistHashes,
            Map<RepositoryType, String> postPersistHashes) {
        boolean fullyReverted = true;
        Long testsPushId = null;
        for (int i = committed.size() - 1; i >= 0; i--) {
            RepositoryType repositoryType = committed.get(i);
            String preHash = prePersistHashes.get(repositoryType);
            LocalVCRepositoryUri uri = exercise.getRepositoryURI(repositoryType);
            if (preHash == null || uri == null) {
                fullyReverted = false;
                log.error("Cannot revert the {} repository of exercise {} during persist compensation: no pre-persist commit was captured", repositoryType, exercise.getId());
                continue;
            }
            Path temporaryCheckout = null;
            Repository repository = null;
            try {
                temporaryCheckout = tempFileUtilService.createTempDirectory("hyperion-compensate-");
                repository = gitService.getOrCheckoutRepositoryOnBranch(uri, temporaryCheckout.resolve("repository"), repositoryBranch);
                if (repository == null) {
                    throw new IllegalStateException("Could not check out the repository to revert it");
                }
                String currentHash = gitService.getLastCommitHash(uri, repositoryBranch);
                String postHash = postPersistHashes.get(repositoryType);
                if (preHash.equals(currentHash)) {
                    continue;
                }
                if (postHash == null || currentHash == null) {
                    fullyReverted = false;
                    log.error("Refusing to compensate the {} repository of exercise {}: missing current HEAD ({}) or Hyperion's committed HEAD ({})", repositoryType,
                            exercise.getId(), currentHash, postHash);
                    continue;
                }
                if (!postHash.equals(currentHash)) {
                    fullyReverted = false;
                    log.error("Refusing to compensate the {} repository of exercise {}: current HEAD {} differs from Hyperion's committed HEAD {}", repositoryType,
                            exercise.getId(), currentHash, postHash);
                    continue;
                }
                gitService.resetToCommitAndForcePush(repository, preHash, postHash, repositoryBranch);
                if (repositoryType == RepositoryType.TESTS) {
                    testsPushId = recordRevertedTests(exercise, user, repositoryBranch, postHash, preHash);
                }
                log.info("Reverted the {} repository of exercise {} back to its pre-generation commit {} during persist compensation", repositoryType, exercise.getId(), preHash);
            }
            catch (Exception e) {
                fullyReverted = false;
                log.error("Failed to revert the {} repository of exercise {} back to {} during persist compensation; the exercise may be inconsistent", repositoryType,
                        exercise.getId(), preHash, e);
            }
            finally {
                if (repository != null) {
                    repository.closeBeforeDelete();
                }
                deleteTemporaryCheckout(temporaryCheckout);
            }
        }
        return new Compensation(fullyReverted, testsPushId);
    }

    private String commitRepository(ProgrammingExercise exercise, User user, RepositoryType repositoryType, Map<String, String> producedFiles, Set<String> candidatePaths,
            String seedHead, String repositoryBranch, GenerationMode mode, String commitMessage, Map<RepositoryType, String> prePersistHashes,
            Map<RepositoryType, String> postPersistHashes, BooleanSupplier stillOwnsMutationSlot, Runnable beforeFirstDurableMutation) {
        if (producedFiles == null || (producedFiles.isEmpty() && seedHead == null)) {
            return null;
        }
        LocalVCRepositoryUri uri = exercise.getRepositoryURI(repositoryType);
        if (uri == null) {
            throw new IllegalStateException("The " + repositoryType + " repository is unavailable; its generated files cannot be saved");
        }
        Repository repository = null;
        Path temporaryCheckout = null;
        String prePersistHead = null;
        try {
            temporaryCheckout = tempFileUtilService.createTempDirectory("hyperion-persist-");
            repository = gitService.getOrCheckoutRepositoryOnBranch(uri, temporaryCheckout.resolve("repository"), repositoryBranch);
            if (repository == null) {
                throw new IllegalStateException("Could not check out the " + repositoryType + " repository");
            }
            // After pull and before mutation, so compensation reverts to the exact parent this commit was built on.
            prePersistHead = gitService.getLocalHeadHash(repository);
            prePersistHashes.put(repositoryType, prePersistHead);
            if (seedHead != null && !seedHead.equals(prePersistHead)) {
                throw new IllegalStateException(
                        "The " + repositoryType + " repository changed after Hyperion verified the generated exercise; refusing to overwrite newer instructor edits");
            }
            mirrorProducedFilesIntoWorkingCopy(exercise, repository, repositoryType, producedFiles, candidatePaths, mode);
            if (gitService.isWorkingCopyClean(repository)) {
                verifyGitIndexMatchesWorkingTree(repository);
                return null;
            }
            gitService.stageAllChanges(repository);
            verifyGitIndexMatchesWorkingTree(repository);
            String postHash = gitService.commitStagedChanges(repository, commitMessage, user);
            // The ownership guard must stay adjacent to the push: if eligibility changes while it is in flight, the post-push check throws into the reconciliation path, which
            // resets this exact leased commit before the outer compensation handles the earlier repositories.
            assertStillOwnsMutationSlot(stillOwnsMutationSlot);
            beforeFirstDurableMutation.run();
            gitService.pushCommitWithLease(repository, postHash, repositoryBranch, prePersistHead);
            assertStillOwnsMutationSlot(stillOwnsMutationSlot);
            if (postHash != null) {
                postPersistHashes.put(repositoryType, postHash);
            }
            return postHash;
        }
        catch (Exception e) {
            CommitReconciliation reconciliation = CommitReconciliation.NOT_AMBIGUOUS;
            if (repository != null) {
                reconciliation = reconcileAmbiguousCommitFailure(exercise, user, repositoryType, uri, repository, repositoryBranch, prePersistHead, e);
                try {
                    gitService.resetToOriginHead(repository);
                }
                catch (RuntimeException resetFailure) {
                    log.warn("Could not reset the {} repository working copy after a failed Hyperion commit for exercise {}: {}", repositoryType, exercise.getId(),
                            resetFailure.getMessage());
                }
            }
            if (reconciliation.manualReviewRequired()) {
                throw new AmbiguousCommitFailure("Failed to commit the " + repositoryType + " repository for exercise " + exercise.getId() + ": " + e.getMessage()
                        + " The remote repository state is ambiguous and requires manual review.", e, repositoryType, reconciliation.possiblyPushedCommitHash());
            }
            throw new IllegalStateException("Failed to commit the " + repositoryType + " repository for exercise " + exercise.getId() + ": " + e.getMessage(), e);
        }
        finally {
            if (repository != null) {
                repository.closeBeforeDelete();
            }
            deleteTemporaryCheckout(temporaryCheckout);
        }
    }

    /**
     * An unconfirmed push: the local commit exists, but the remote state is unknown. Carries the repository and possible pushed hash so the caller reports the exercise as changed.
     */
    static final class AmbiguousCommitFailure extends IllegalStateException {

        private final RepositoryType repositoryType;

        private final String possiblyPushedCommitHash;

        AmbiguousCommitFailure(String message, Throwable cause, RepositoryType repositoryType, String possiblyPushedCommitHash) {
            super(message, cause);
            this.repositoryType = repositoryType;
            this.possiblyPushedCommitHash = possiblyPushedCommitHash;
        }

        RepositoryType repositoryType() {
            return repositoryType;
        }

        String possiblyPushedCommitHash() {
            return possiblyPushedCommitHash;
        }
    }

    private record CommitReconciliation(boolean manualReviewRequired, String possiblyPushedCommitHash) {

        static final CommitReconciliation NOT_AMBIGUOUS = new CommitReconciliation(false, null);
    }

    private CommitReconciliation reconcileAmbiguousCommitFailure(ProgrammingExercise exercise, User user, RepositoryType repositoryType, LocalVCRepositoryUri uri,
            Repository repository, String repositoryBranch, String prePersistHead, Exception commitFailure) {
        if (prePersistHead == null) {
            return CommitReconciliation.NOT_AMBIGUOUS;
        }
        String localHead = null;
        try {
            localHead = gitService.getLocalHeadHash(repository);
            if (localHead == null || prePersistHead.equals(localHead)) {
                return CommitReconciliation.NOT_AMBIGUOUS;
            }
            String remoteHead = gitService.getLastCommitHash(uri, repositoryBranch);
            if (!localHead.equals(remoteHead)) {
                if (!prePersistHead.equals(remoteHead)) {
                    IllegalStateException ambiguousFailure = new IllegalStateException("The remote branch advanced after the failed Hyperion commit; manual review is required");
                    commitFailure.addSuppressed(ambiguousFailure);
                    log.error("Could not determine whether the failed {} repository commit for exercise {} remains in remote history; current remote HEAD is {}", repositoryType,
                            exercise.getId(), remoteHead);
                    return new CommitReconciliation(true, localHead);
                }
                return CommitReconciliation.NOT_AMBIGUOUS;
            }
            if (repositoryType == RepositoryType.TESTS) {
                testPushService.record(new TestRepositoryPush(exercise, user, TestRepositoryPush.Origin.HYPERION, repositoryBranch, prePersistHead, localHead));
            }
            gitService.resetToCommitAndForcePush(repository, prePersistHead, localHead, repositoryBranch);
            if (repositoryType == RepositoryType.TESTS) {
                recordRevertedTests(exercise, user, repositoryBranch, localHead, prePersistHead);
            }
            log.info("Reverted the {} repository of exercise {} after its commit was pushed but reported as failed", repositoryType, exercise.getId());
            return CommitReconciliation.NOT_AMBIGUOUS;
        }
        catch (Exception reconciliationFailure) {
            commitFailure.addSuppressed(reconciliationFailure);
            log.error("Could not reconcile the failed {} repository commit for exercise {}; the remote branch may contain an unrecorded Hyperion commit", repositoryType,
                    exercise.getId(), reconciliationFailure);
            return new CommitReconciliation(true, localHead);
        }
    }

    private static void deleteTemporaryCheckout(Path path) {
        if (path != null && !FileUtils.deleteQuietly(path.toFile())) {
            log.warn("Could not delete temporary Hyperion persistence checkout {}", path);
        }
    }

    private void mirrorProducedFilesIntoWorkingCopy(ProgrammingExercise exercise, Repository repository, RepositoryType repositoryType, Map<String, String> producedFiles,
            Set<String> candidatePaths, GenerationMode mode) throws IOException {
        Map<String, String> safeProducedFiles = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : producedFiles.entrySet()) {
            String safePath = safeRepositoryPath(repository, entry.getKey());
            if (safeProducedFiles.putIfAbsent(safePath, entry.getValue()) != null) {
                throw new IllegalArgumentException("Multiple produced paths resolve to " + safePath);
            }
        }
        assertNoSymbolicLinks(repository);
        Map<String, String> persistableFiles = safeProducedFiles;
        Set<String> retainedPaths = new HashSet<>(persistableFiles.keySet());
        candidatePaths.stream().map(path -> safeRepositoryPath(repository, path)).forEach(retainedPaths::add);
        deleteOrphanedFiles(repository, repositoryType, retainedPaths, mode);
        for (Map.Entry<String, String> entry : persistableFiles.entrySet()) {
            String path = entry.getKey();
            Path repositoryRoot = repository.getLocalPath();
            boolean executable = repositoryRoot != null && Files.isExecutable(repositoryRoot.resolve(path));
            if (gitService.getFileByName(repository, path).isPresent()) {
                repositoryService.deleteFile(repository, path);
            }
            repositoryService.createFile(repository, path, new ByteArrayInputStream(entry.getValue().getBytes(StandardCharsets.UTF_8)));
            if (executable && !repositoryRoot.resolve(path).toFile().setExecutable(true, false)) {
                throw new IOException("Could not restore executable mode for " + path);
            }
        }
    }

    void verifyGitIndexMatchesWorkingTree(Repository repository) throws IOException {
        Path root = repository.getLocalPath();
        var index = repository.readDirCache();
        Path metadata = root.resolve(".git");
        try (var paths = Files.walk(root); var formatter = new ObjectInserter.Formatter()) {
            List<Path> files = paths.filter(path -> !path.startsWith(metadata) && Files.isRegularFile(path)).toList();
            if (files.size() != index.getEntryCount()) {
                throw new IllegalStateException("The staged Git tree differs from the verified candidate: file set mismatch");
            }
            for (Path file : files) {
                String relative = root.relativize(file).toString().replace('\\', '/');
                var entry = index.getEntry(relative);
                if (entry == null || entry.getStage() != 0) {
                    throw new IllegalStateException("The staged Git tree differs from the verified candidate: missing " + relative);
                }
                try (var input = Files.newInputStream(file)) {
                    if (!entry.getObjectId().equals(formatter.idFor(Constants.OBJ_BLOB, Files.size(file), input))) {
                        throw new IllegalStateException("The staged Git tree differs from the verified candidate: content mismatch for " + relative);
                    }
                }
                var expectedMode = repository.getFS().supportsExecute() && Files.isExecutable(file) ? FileMode.EXECUTABLE_FILE : FileMode.REGULAR_FILE;
                if (!entry.getFileMode().equals(expectedMode)) {
                    throw new IllegalStateException("The staged Git tree differs from the verified candidate: mode mismatch for " + relative);
                }
            }
        }
    }

    private static void assertNoSymbolicLinks(Repository repository) throws IOException {
        Path repositoryRoot = repository.getLocalPath();
        if (repositoryRoot == null) {
            throw new IllegalStateException("The repository working tree is unavailable");
        }
        Path gitMetadata = repositoryRoot.resolve(".git").normalize();
        try (Stream<Path> paths = Files.find(repositoryRoot, Integer.MAX_VALUE, (path, attributes) -> !path.startsWith(gitMetadata) && attributes.isSymbolicLink())) {
            Optional<Path> symbolicLink = paths.findFirst();
            if (symbolicLink.isPresent()) {
                throw new IllegalArgumentException("The repository contains a symbolic link outside Git metadata: " + repositoryRoot.relativize(symbolicLink.get()));
            }
        }
    }

    private static String safeRepositoryPath(Repository repository, String path) {
        if (path == null || path.isBlank()) {
            throw new IllegalArgumentException("A produced file path must not be blank");
        }
        String portablePath = path.replace('\\', '/');
        Path relativePath = Path.of(portablePath).normalize();
        boolean windowsAbsolutePath = portablePath.length() >= 3 && Character.isLetter(portablePath.charAt(0)) && portablePath.charAt(1) == ':' && portablePath.charAt(2) == '/';
        if (relativePath.isAbsolute() || windowsAbsolutePath || relativePath.startsWith("..") || relativePath.toString().isBlank() || ".".equals(relativePath.toString())) {
            throw new IllegalArgumentException("Produced path is outside the repository: " + path);
        }
        Path repositoryRoot = repository.getLocalPath();
        if (repositoryRoot != null) {
            Path normalizedRoot = repositoryRoot.toAbsolutePath().normalize();
            Path target = normalizedRoot.resolve(relativePath).normalize();
            if (!target.startsWith(normalizedRoot)) {
                throw new IllegalArgumentException("Produced path is outside the repository: " + path);
            }
            relativePath = normalizedRoot.relativize(target);
        }
        return relativePath.toString().replace('\\', '/');
    }

    private void deleteOrphanedFiles(Repository repository, RepositoryType repositoryType, Set<String> producedPaths, GenerationMode mode) {
        Map<String, FileType> trackedFiles = repositoryService.getFiles(repository);
        Path repositoryRoot = repository.getLocalPath();
        for (Map.Entry<String, FileType> tracked : trackedFiles.entrySet()) {
            String path = tracked.getKey();
            if (tracked.getValue() != FileType.FILE || producedPaths.contains(path)) {
                continue;
            }
            // Binary scaffolding that generation never managed is preserved. Its source/test roots are the exception: a from-scratch run cleared them before verification, so
            // keeping stale binaries there would resurrect artifacts nothing verified.
            if (repositoryRoot != null && BinaryContent.isBinaryFile(repositoryRoot.resolve(path))
                    && (mode == GenerationMode.ADAPT || !isGeneratedArtifactPath(repositoryType, path))) {
                log.debug("Preserved scaffolded binary {} file {}", repositoryType, path);
                continue;
            }
            try {
                repositoryService.deleteFile(repository, path);
                log.debug("Removed orphaned {} file {} not produced by generation", repositoryType, path);
            }
            catch (IOException | RuntimeException e) {
                throw new IllegalStateException("Could not remove orphaned " + repositoryType + " file " + path + " during persist", e);
            }
        }
    }

    private static boolean isGeneratedArtifactPath(RepositoryType repositoryType, String path) {
        return switch (repositoryType) {
            case TEMPLATE, SOLUTION -> path.startsWith("src/");
            case TESTS -> path.startsWith("test/") || path.startsWith("behavior/test/") || path.startsWith("structural/test/");
            default -> false;
        };
    }

    record TestsBuildSignal(long solutionParticipationId, String testsCommitHash, Long baselineLatestResultId, String solutionCommitHash, Long pushId) {

        TestsBuildSignal(long solutionParticipationId, String testsCommitHash, Long baselineLatestResultId) {
            this(solutionParticipationId, testsCommitHash, baselineLatestResultId, null, null);
        }

        TestsBuildSignal withPush(String testsCommitHash, Long pushId) {
            return new TestsBuildSignal(solutionParticipationId, testsCommitHash, baselineLatestResultId, solutionCommitHash, pushId);
        }
    }

    TestsBuildSignal prepareTestsBuildSignal(ProgrammingExercise exercise, String commitHash) {
        ProgrammingExerciseParticipation solutionParticipation = participationService.retrieveSolutionParticipation(exercise);
        long solutionParticipationId = solutionParticipation.getId();
        Long baselineLatestResultId = resultRepository.findFirstBySubmissionParticipationIdOrderByCompletionDateDesc(solutionParticipationId).map(Result::getId).orElse(null);
        return new TestsBuildSignal(solutionParticipationId, commitHash, baselineLatestResultId);
    }

    TestsBuildSignal triggerTestsBuild(ProgrammingExercise exercise, TestsBuildSignal signal) {
        try {
            ProgrammingExerciseParticipation solutionParticipation = participationService.retrieveSolutionParticipation(exercise);
            String solutionCommit = gitService.getLastCommitHash(exercise.getRepositoryURI(RepositoryType.SOLUTION), repositoryBranch(exercise));
            liveSaves.expectTestCaseSynchronization(exercise.getId(), solutionCommit, signal.testsCommitHash());
            signal = new TestsBuildSignal(signal.solutionParticipationId(), signal.testsCommitHash(), signal.baselineLatestResultId(), solutionCommit, signal.pushId());
            var submission = programmingSubmissionService.createSolutionParticipationSubmissionWithTypeTest(exercise.getId(), signal.testsCommitHash());
            if (signal.pushId() == null || submission == null) {
                continuousIntegrationTriggerService.triggerRestrictedBuild(solutionParticipation, signal.testsCommitHash(), RepositoryType.TESTS);
            }
            else {
                continuousIntegrationTriggerService.triggerTestBuild(solutionParticipation, signal.testsCommitHash(), new TestPushBuildContext(signal.pushId(), submission.getId()),
                        true);
            }
            return signal;
        }
        catch (ContinuousIntegrationException e) {
            throw new IllegalStateException("Failed to trigger the test-case-syncing build for exercise " + exercise.getId() + ": " + e.getMessage(), e);
        }
        catch (RuntimeException e) {
            throw new IllegalStateException("Unexpected error triggering the test-case-syncing build for exercise " + exercise.getId() + ": " + e.getMessage(), e);
        }
    }

    private void awaitTestCaseSynchronization(long exerciseId, TestsBuildSignal signal, boolean failOnError) {
        try {
            awaitBuildProcessedTestCaseSet(exerciseId, signal, failOnError);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (failOnError) {
                throw new IllegalStateException("Interrupted while waiting for generated exercise test-case synchronization", e);
            }
        }
        catch (RuntimeException e) {
            if (failOnError) {
                throw e;
            }
            log.warn("Could not await test-case synchronization for generated exercise {}: {}", exerciseId, e.getMessage());
        }
    }

    private Set<ProgrammingExerciseTestCase> awaitBuildProcessedTestCaseSet(long exerciseId, TestsBuildSignal signal, boolean failOnTimeout) throws InterruptedException {
        long deadline = System.nanoTime() + testCaseSyncTimeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (liveSaves.testCaseSynchronizationCompleted(exerciseId, signal.solutionCommitHash(), signal.testsCommitHash()) && programmingSubmissionService
                    .existsNewerSuccessfulTestResultForParticipationAndCommitHash(signal.solutionParticipationId(), signal.testsCommitHash(), signal.baselineLatestResultId())) {
                return testCaseRepository.findByExerciseId(exerciseId);
            }
            Thread.sleep(testCaseSyncPoll.toMillis());
        }
        if (failOnTimeout) {
            throw new IllegalStateException("Timed out waiting for the tests-build result of generated exercise " + exerciseId);
        }
        log.warn("Timed out waiting for the tests-build result of reverted exercise {}", exerciseId);
        return testCaseRepository.findByExerciseId(exerciseId);
    }

}
