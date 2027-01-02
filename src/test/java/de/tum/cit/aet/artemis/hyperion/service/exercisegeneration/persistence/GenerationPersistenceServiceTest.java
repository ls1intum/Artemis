package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.core.config.ProgrammingLanguageConfiguration;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseVersionService;
import de.tum.cit.aet.artemis.hyperion.dto.GenerationMode;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationOutput;
import de.tum.cit.aet.artemis.hyperion.protocol.GradingContext;
import de.tum.cit.aet.artemis.hyperion.protocol.SpecFidelityReport;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.runtime.security.HyperionSecretMaterialPolicy;
import de.tum.cit.aet.artemis.hyperion.runtime.verification.PythonTestHarness;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.GenerationLiveSaveService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.GenerationOutcome;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.profile.GenerationRequestService;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.worker.GenerationSeedService;
import de.tum.cit.aet.artemis.localci.service.ci.ContinuousIntegrationTriggerService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.FileType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCaseType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.TestPushBuildContext;
import de.tum.cit.aet.artemis.programming.dto.BuildPhaseDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPlanPhasesDTO;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseCreationScheduleService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseParticipationService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseTaskService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingSubmissionService;
import de.tum.cit.aet.artemis.programming.service.RepositoryService;
import de.tum.cit.aet.artemis.programming.service.TestRepositoryPushService;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestCaseTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;

class GenerationPersistenceServiceTest {

    private final de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository buildConfigRepository = org.mockito.Mockito
            .mock(de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository.class);

    private static final String GITHUB_SENTINEL = "ghp_ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghij";

    @TempDir
    private Path temporaryDirectory;

    private GitService gitService;

    private RepositoryService repositoryService;

    private ProgrammingExerciseParticipationService participationService;

    private ContinuousIntegrationTriggerService continuousIntegrationTriggerService;

    private TestRepositoryPushService testPushService;

    private ProgrammingSubmissionService programmingSubmissionService;

    private ExerciseVersionService exerciseVersionService;

    private ProgrammingExerciseTestCaseTestRepository testCaseRepository;

    private ResultTestRepository resultRepository;

    private ProgrammingExerciseTestRepository programmingExerciseRepository;

    private ProgrammingExerciseTaskService programmingExerciseTaskService;

    private ProgrammingExerciseCreationScheduleService programmingExerciseCreationScheduleService;

    private TempFileUtilService tempFileUtilService;

    private final ProgrammingLanguageConfiguration images = mock();

    private GenerationPersistenceService service;

    private GenerationLiveSaveService liveSaves;

    private ProgrammingExercise exercise;

    private AtomicReference<String> exerciseProblemStatement;

    private AtomicReference<String> exerciseTitle;

    private LocalVCRepositoryUri templateUri;

    private LocalVCRepositoryUri solutionUri;

    private LocalVCRepositoryUri testsUri;

    private final User user = new User();

    @BeforeEach
    void setUp() throws Exception {
        org.mockito.Mockito.when(buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(org.mockito.ArgumentMatchers.anyLong()))
                .thenReturn(new de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig());
        // The Git-tree regression calls real staging, which needs the constructor to initialize the working-copy locks.
        gitService = mock(GitService.class, Mockito.withSettings().useConstructor());
        repositoryService = mock(RepositoryService.class);
        participationService = mock(ProgrammingExerciseParticipationService.class);
        continuousIntegrationTriggerService = mock(ContinuousIntegrationTriggerService.class);
        testPushService = mock(TestRepositoryPushService.class);
        programmingSubmissionService = mock(ProgrammingSubmissionService.class);
        exerciseVersionService = mock(ExerciseVersionService.class);
        testCaseRepository = mock(ProgrammingExerciseTestCaseTestRepository.class);
        resultRepository = mock(ResultTestRepository.class);
        programmingExerciseRepository = mock(ProgrammingExerciseTestRepository.class);
        when(programmingExerciseRepository.updateProblemStatementAndTitleIfUnchanged(anyLong(), any(), any(), any(), any(), any(Runnable.class))).thenCallRealMethod();
        programmingExerciseTaskService = mock(ProgrammingExerciseTaskService.class);
        programmingExerciseCreationScheduleService = mock(ProgrammingExerciseCreationScheduleService.class);
        tempFileUtilService = new TempFileUtilService(Path.of("build/tmp/hyperion-persistence-test"));
        ProgrammingExerciseTestCase behaviourCase = mock(ProgrammingExerciseTestCase.class);
        when(behaviourCase.getTestName()).thenReturn("behaviourTest");
        when(testCaseRepository.findByExerciseId(anyLong())).thenReturn(Set.of(behaviourCase));
        when(resultRepository.findFirstBySubmissionParticipationIdOrderByCompletionDateDesc(anyLong())).thenReturn(Optional.empty(), Optional.of(resultWithId(1L)));
        when(programmingSubmissionService.existsNewerSuccessfulTestResultForParticipationAndCommitHash(anyLong(), anyString(), any())).thenReturn(true);
        when(programmingExerciseRepository.updateProblemStatementAndTitleIfUnchanged(anyLong(), any(), any(), any(), any())).thenReturn(1);
        liveSaves = Mockito.spy(new GenerationLiveSaveService(new LocalDataProviderService(), true));
        Mockito.doReturn(true).when(liveSaves).testCaseSynchronizationCompleted(anyLong(), any(), any());
        Mockito.doNothing().when(liveSaves).expectTestCaseSynchronization(anyLong(), any(), any());
        service = newService(Duration.ofSeconds(2));

        exercise = mock(ProgrammingExercise.class);
        exerciseProblemStatement = new AtomicReference<>();
        exerciseTitle = new AtomicReference<>();
        when(exercise.getId()).thenReturn(1L);
        when(exercise.getProblemStatement()).thenAnswer(invocation -> exerciseProblemStatement.get());
        when(exercise.getTitle()).thenAnswer(invocation -> exerciseTitle.get());
        doAnswer(invocation -> {
            exerciseProblemStatement.set(invocation.getArgument(0));
            return null;
        }).when(exercise).setProblemStatement(any());
        doAnswer(invocation -> {
            exerciseTitle.set(invocation.getArgument(0));
            return null;
        }).when(exercise).setTitle(any());
        when(programmingExerciseRepository.findById(1L)).thenReturn(Optional.of(exercise));
        when(programmingExerciseRepository.findByIdWithAuxiliaryRepositoriesElseThrow(1L)).thenReturn(exercise);
        when(exercise.getProgrammingLanguage()).thenReturn(de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage.JAVA);
        when(exercise.getProjectType()).thenReturn(de.tum.cit.aet.artemis.programming.domain.ProjectType.PLAIN_GRADLE);
        ProgrammingExerciseParticipation solutionParticipation = mock(ProgrammingExerciseParticipation.class);
        when(solutionParticipation.getId()).thenReturn(1L);
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(solutionParticipation);
        templateUri = mock(LocalVCRepositoryUri.class);
        solutionUri = mock(LocalVCRepositoryUri.class);
        testsUri = mock(LocalVCRepositoryUri.class);
        when(exercise.getRepositoryURI(RepositoryType.TEMPLATE)).thenReturn(templateUri);
        when(exercise.getRepositoryURI(RepositoryType.SOLUTION)).thenReturn(solutionUri);
        when(exercise.getRepositoryURI(RepositoryType.TESTS)).thenReturn(testsUri);
    }

    /** Builds the service with a shrunken test-case sync wait, so the build-completion wait runs without sleeping. */
    private GenerationPersistenceService newService(Duration testCaseSyncTimeout) throws Exception {
        GenerationPersistenceService mockedGitBoundary = Mockito.spy(new GenerationPersistenceService("main", gitService, repositoryService, participationService,
                continuousIntegrationTriggerService, testPushService, programmingSubmissionService, exerciseVersionService, testCaseRepository, resultRepository,
                programmingExerciseRepository, programmingExerciseTaskService, programmingExerciseCreationScheduleService,
                new ProblemStatementMetadataUpdateService(programmingExerciseRepository, programmingExerciseTaskService), tempFileUtilService, testCaseSyncTimeout,
                Duration.ofMillis(5), buildConfigRepository, liveSaves, new GenerationRequestService(buildConfigRepository, mock(), mock(), images)));
        org.mockito.Mockito.doNothing().when(mockedGitBoundary).verifyGitIndexMatchesWorkingTree(any());
        return mockedGitBoundary;
    }

    @ParameterizedTest
    @ValueSource(strings = { "ignored-only", "mixed", "valid", "valid-noop", "tracked-ignored", "content-mismatch", "mode-mismatch", "index-extra" })
    void persistRequiresTheCompleteVerifiedGitTree(String candidate) throws Exception {
        Path root = temporaryDirectory.resolve("real-repository");
        FileUtils.forceMkdir(root.toFile());
        try (var initialized = org.eclipse.jgit.api.Git.init().setDirectory(root.toFile()).call()) {
            if ("tracked-ignored".equals(candidate)) {
                FileUtils.writeStringToFile(root.resolve("src/sample.log").toFile(), "seed fixture\n", StandardCharsets.UTF_8);
                initialized.add().addFilepattern(".").call();
            }
            FileUtils.writeStringToFile(root.resolve(".gitignore").toFile(), "*.log\n", StandardCharsets.UTF_8);
            initialized.add().addFilepattern(".").call();
            GitService.commit(initialized).setMessage("Seed").setAuthor("Editor", "editor@example.org").call();
        }
        var builder = new org.eclipse.jgit.storage.file.FileRepositoryBuilder().setGitDir(root.resolve(".git").toFile()).setWorkTree(root.toFile()).setup();
        Repository realRepository = new Repository(builder, root, templateUri);
        org.mockito.Mockito.doCallRealMethod().when(service).verifyGitIndexMatchesWorkingTree(realRepository);
        when(gitService.getOrCheckoutRepositoryOnBranch(any(), any(), eq("main"))).thenReturn(realRepository);
        when(gitService.getLocalHeadHash(realRepository)).thenAnswer(_ -> realRepository.resolve("HEAD").name());
        when(repositoryService.getFiles(realRepository)).thenReturn(Map.of(".gitignore", FileType.FILE));
        doAnswer(call -> {
            FileUtils.writeByteArrayToFile(root.resolve(call.getArgument(1, String.class)).toFile(), call.getArgument(2, InputStream.class).readAllBytes());
            return null;
        }).when(repositoryService).createFile(eq(realRepository), anyString(), any());
        when(gitService.isWorkingCopyClean(realRepository)).thenAnswer(_ -> {
            try (var git = new org.eclipse.jgit.api.Git(realRepository)) {
                return git.status().call().isClean();
            }
        });
        when(gitService.stageAllChanges(realRepository)).thenAnswer(call -> {
            boolean staged = (boolean) call.callRealMethod();
            if ("content-mismatch".equals(candidate)) {
                FileUtils.writeStringToFile(root.resolve("src/Main.java").toFile(), "not the staged source", StandardCharsets.UTF_8);
            }
            else if ("mode-mismatch".equals(candidate)) {
                assertThat(root.resolve("src/Main.java").toFile().setExecutable(true, false)).isTrue();
            }
            else if ("index-extra".equals(candidate)) {
                FileUtils.forceDelete(root.resolve(".gitignore").toFile());
            }
            return staged;
        });
        when(gitService.commitStagedChanges(eq(realRepository), anyString(), any())).thenReturn("would-publish");
        Map<String, String> files = switch (candidate) {
            case "valid-noop" -> Map.of(".gitignore", "*.log\n");
            case "ignored-only" -> Map.of("src/sample.log", "verified fixture\n");
            case "mixed", "tracked-ignored" -> Map.of("src/sample.log", "verified fixture\n", "src/Main.java", "class Main {}\n");
            default -> Map.of("src/Main.java", "class Main {}\n");
        };
        java.util.concurrent.Callable<String> persist = () -> ReflectionTestUtils.invokeMethod(service, "commitRepository", exercise, user, RepositoryType.TEMPLATE, files,
                Set.of(".gitignore", "src/sample.log", "src/Main.java"), null, "main", GenerationMode.GENERATE, "Generate", new java.util.EnumMap<>(RepositoryType.class),
                new java.util.EnumMap<>(RepositoryType.class), (java.util.function.BooleanSupplier) () -> true, (Runnable) () -> {
                });
        if ("valid-noop".equals(candidate)) {
            assertThat(persist.call()).isNull();
            verify(gitService, never()).commitStagedChanges(any(), anyString(), any());
            verify(gitService, never()).pushCommitWithLease(any(), any(), any(), any());
        }
        else if (Set.of("valid", "tracked-ignored").contains(candidate)) {
            assertThat(persist.call()).isEqualTo("would-publish");
            verify(gitService).commitStagedChanges(eq(realRepository), eq("Generate"), eq(user));
            verify(gitService).pushCommitWithLease(eq(realRepository), eq("would-publish"), eq("main"), anyString());
        }
        else {
            assertThatThrownBy(persist::call).isInstanceOf(IllegalStateException.class).hasMessageContaining("verified candidate");
            verify(gitService, never()).commitStagedChanges(any(), anyString(), any());
            verify(gitService, never()).pushCommitWithLease(any(), any(), any(), any());
        }
    }

    private static Result resultWithId(long id) {
        Result result = new Result();
        result.setId(id);
        return result;
    }

    @Test
    void directPersistenceRejectsExamBeforeRepositoryOrMetadataWrites() {
        when(exercise.isExamExercise()).thenReturn(true);
        assertThatThrownBy(() -> service.persist(exercise, user, mock(GenerationOutcome.class))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("only for course exercises");
        org.mockito.Mockito.verifyNoInteractions(gitService, programmingExerciseRepository);
    }

    private GenerationOutcome outcomeWith(Map<String, String> template, Map<String, String> solution, Map<String, String> tests, String problemStatement) {
        return outcomeWithPlan(template, solution, tests, problemStatement, null);
    }

    private GenerationOutcome outcomeWithPlan(Map<String, String> template, Map<String, String> solution, Map<String, String> tests, String problemStatement, String testPlanJson) {
        GenerationOutcome outcome = mock(GenerationOutcome.class);
        when(outcome.isMechanicallyVerified()).thenReturn(true);
        when(outcome.producedFiles(RepositoryType.TEMPLATE)).thenReturn(template);
        when(outcome.producedFiles(RepositoryType.SOLUTION)).thenReturn(solution);
        when(outcome.producedFiles(RepositoryType.TESTS)).thenReturn(tests);
        when(outcome.producedProblemStatement()).thenReturn(problemStatement);
        when(outcome.testPlanJson()).thenReturn(testPlanJson);
        when(outcome.seedRepositoryHeads()).thenReturn(Map.of());
        return outcome;
    }

    @ParameterizedTest
    @ValueSource(strings = { "sequential", "sca", "auxiliary", "language", "project" })
    void persistRejectsConfigurationChangedDuringAuthoringBeforeAnyDurableWrite(String change) {
        ProgrammingExercise current = new ProgrammingExercise();
        current.setId(exercise.getId());
        current.setProgrammingLanguage(de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage.JAVA);
        current.setProjectType(de.tum.cit.aet.artemis.programming.domain.ProjectType.PLAIN_GRADLE);
        ProgrammingExerciseBuildConfig currentBuild = new ProgrammingExerciseBuildConfig();
        switch (change) {
            case "sequential" -> currentBuild.setSequentialTestRuns(true);
            case "sca" -> current.setStaticCodeAnalysisEnabled(true);
            case "auxiliary" -> current.setAuxiliaryRepositories(Set.of(new de.tum.cit.aet.artemis.programming.domain.AuxiliaryRepository()));
            case "language" -> current.setProgrammingLanguage(de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage.PYTHON);
            case "project" -> current.setProjectType(de.tum.cit.aet.artemis.programming.domain.ProjectType.PLAIN_MAVEN);
            default -> throw new IllegalArgumentException(change);
        }
        when(programmingExerciseRepository.findByIdWithAuxiliaryRepositoriesElseThrow(1L)).thenAnswer(_ -> {
            try (var reader = Executors.newSingleThreadExecutor()) {
                assertThatThrownBy(() -> reader.submit(() -> liveSaves.claimReader(1L)).get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(ConflictException.class);
            }
            return current;
        });
        when(buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(1L)).thenReturn(currentBuild);
        AtomicBoolean durableMutation = new AtomicBoolean();
        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "template"), Map.of("Solution.java", "solution"), Map.of("Test.java", "test"), "statement");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome, null, null, "changed-config", GenerationMode.GENERATE, () -> true, () -> durableMutation.set(true)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("configuration changed");

        assertThat(durableMutation).isFalse();
        Mockito.verifyNoInteractions(gitService, repositoryService, testCaseRepository, continuousIntegrationTriggerService, exerciseVersionService,
                programmingExerciseTaskService);
        verify(programmingExerciseRepository, never()).updateProblemStatementAndTitleIfUnchanged(anyLong(), any(), any(), any(), any());
        String token = liveSaves.claimReader(1L);
        liveSaves.releaseReader(1L, token);
    }

    @Test
    void persistRejectsCandidateThatDidNotPassMechanicalVerification() throws Exception {
        GenerationOutcome outcome = mock(GenerationOutcome.class);

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("mechanical verification");
        verify(gitService, never()).getOrCheckoutRepositoryOnBranch(any(), any(), any());
    }

    @Test
    void persistRejectsSupportedSecretFileBeforeAnyDurableWrite() throws Exception {
        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("src/Fixture.java", GITHUB_SENTINEL), Map.of("Test.java", "x"), "safe statement");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(HyperionSecretMaterialPolicy.SecretMaterialException.class)
                .hasMessageContaining("GITHUB_TOKEN").hasMessageNotContaining(GITHUB_SENTINEL);
        verify(repositoryService, never()).createFile(any(), any(), any());
        verify(repositoryService, never()).deleteFile(any(), any());
        verify(gitService, never()).getOrCheckoutRepositoryOnBranch(any(), any(), any());
        verify(programmingExerciseRepository, never()).updateProblemStatementAndTitleIfUnchanged(anyLong(), any(), any(), any(), any());
        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(any(), any());
    }

    @Test
    void persistRejectsSupportedSecretProblemStatementBeforeAnyDurableWrite() throws Exception {
        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), GITHUB_SENTINEL);

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(HyperionSecretMaterialPolicy.SecretMaterialException.class)
                .hasMessageContaining("GITHUB_TOKEN").hasMessageNotContaining(GITHUB_SENTINEL);
        verify(repositoryService, never()).createFile(any(), any(), any());
        verify(programmingExerciseRepository, never()).updateProblemStatementAndTitleIfUnchanged(anyLong(), any(), any(), any(), any());
        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(any(), any());
    }

    private Repository repository;

    private void stubRepositoryWorkingTree(Repository repository) throws Exception {
        Path repositoryDirectory = temporaryDirectory.resolve("repository");
        FileUtils.forceMkdir(repositoryDirectory.toFile());
        when(repository.getLocalPath()).thenReturn(repositoryDirectory);
    }

    private void stubSuccessfulCheckoutAndCommits() throws Exception {
        repository = mock(Repository.class);
        stubRepositoryWorkingTree(repository);
        when(gitService.getOrCheckoutRepositoryOnBranch(any(LocalVCRepositoryUri.class), any(Path.class), eq("main"))).thenReturn(repository);
        when(gitService.getFileByName(any(), any())).thenReturn(Optional.empty());
        when(repositoryService.getFiles(any())).thenReturn(Map.of());
        when(gitService.getLocalHeadHash(repository)).thenReturn("pre-template", "pre-solution", "pre-tests");
        when(gitService.commitStagedChanges(any(), anyString(), any())).thenReturn("hash-template", "hash-solution", "hash-tests");
        when(gitService.getLastCommitHash(templateUri, "main")).thenReturn("hash-template");
        when(gitService.getLastCommitHash(solutionUri, "main")).thenReturn("hash-solution");
        when(gitService.getLastCommitHash(testsUri, "main")).thenReturn("hash-tests");
    }

    /** Produced paths are model-authored and land in a tree force-pushed to a live exercise, so every shape escaping the repository root is refused before the first write. */
    static Stream<Arguments> unsafeProducedPaths() {
        return Stream.of(Arguments.of("null path", null, "must not be blank"), Arguments.of("blank path", "   ", "must not be blank"),
                // Not absolute on a POSIX file system, so only the explicit drive-letter check keeps it out of the tree.
                Arguments.of("Windows absolute path", "C:/Windows/hosts", "outside the repository"), Arguments.of("POSIX absolute path", "/etc/passwd", "outside the repository"),
                Arguments.of("parent traversal", "../escape.java", "outside the repository"),
                Arguments.of("traversal that normalizes above the root", "src/../../escape.java", "outside the repository"),
                Arguments.of("the repository root itself", ".", "outside the repository"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unsafeProducedPaths")
    void persist_refusesAProducedPathOutsideTheRepository_beforeWritingAnything(String scenario, String path, String expectedReason) throws Exception {
        stubSuccessfulCheckoutAndCommits();
        // Collections.singletonMap rather than Map.of: the null-key row is the case a null-hostile factory would hide.
        GenerationOutcome outcome = outcomeWith(Collections.singletonMap(path, "class Escaped {}"), Map.of(), Map.of(), "");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class).hasMessageContaining(expectedReason);

        verify(repositoryService, never()).createFile(any(), any(), any());
        verify(repositoryService, never()).deleteFile(any(), any());
        verify(gitService, never()).pushCommitWithLease(any(), any(), any(), any());
    }

    @Test
    void persist_refusesTwoProducedPathsThatResolveToTheSameFile_ratherThanSilentlyKeepingOne() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        Map<String, String> collidingTemplate = Map.of("src/Account.java", "class Account {}", "./src/Account.java", "class Impostor {}");
        GenerationOutcome outcome = outcomeWith(collidingTemplate, Map.of(), Map.of(), "");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class)
                .hasMessageContaining("Multiple produced paths resolve to src/Account.java");

        verify(repositoryService, never()).createFile(any(), any(), any());
    }

    @Test
    void persist_refusesAWorkingTreeContainingASymbolicLink_beforeWritingAnything(@TempDir Path workingTree) throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(repository.getLocalPath()).thenReturn(workingTree);
        // A link surviving into the pushed tree would let a checkout of the exercise read files outside it.
        Files.createSymbolicLink(workingTree.resolve("leak.txt"), Path.of("/etc/passwd"));

        GenerationOutcome outcome = outcomeWith(Map.of("src/Account.java", "class Account {}"), Map.of(), Map.of(), "");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class)
                .hasMessageContaining("symbolic link outside Git metadata").hasMessageContaining("leak.txt");

        verify(repositoryService, never()).createFile(any(), any(), any());
        verify(gitService, never()).pushCommitWithLease(any(), any(), any(), any());
    }

    @Test
    void persist_happyPath_commitsInProductionOrderWaitsForTestsPushBuildAndCreatesVersion() throws Exception {
        Repository templateRepository = mock(Repository.class);
        Repository solutionRepository = mock(Repository.class);
        Repository testsRepository = mock(Repository.class);
        Map<RepositoryType, Repository> repositories = Map.of(RepositoryType.TEMPLATE, templateRepository, RepositoryType.SOLUTION, solutionRepository, RepositoryType.TESTS,
                testsRepository);
        for (var entry : repositories.entrySet()) {
            String name = entry.getKey().name().toLowerCase(java.util.Locale.ROOT);
            Path workingTree = temporaryDirectory.resolve(name);
            FileUtils.forceMkdir(workingTree.toFile());
            when(entry.getValue().getLocalPath()).thenReturn(workingTree);
            when(gitService.getOrCheckoutRepositoryOnBranch(eq(exercise.getRepositoryURI(entry.getKey())), any(Path.class), eq("main"))).thenReturn(entry.getValue());
            when(gitService.getLocalHeadHash(entry.getValue())).thenReturn("pre-" + name);
            when(gitService.commitStagedChanges(eq(entry.getValue()), anyString(), eq(user))).thenReturn("hash-" + name);
            when(gitService.getLastCommitHash(exercise.getRepositoryURI(entry.getKey()), "main")).thenReturn("hash-" + name);
        }
        when(gitService.getFileByName(any(), any())).thenReturn(Optional.empty());
        when(repositoryService.getFiles(any())).thenReturn(Map.of());
        doAnswer(invocation -> {
            Repository target = invocation.getArgument(0);
            String path = invocation.getArgument(1);
            InputStream contents = invocation.getArgument(2);
            FileUtils.copyInputStreamToFile(contents, target.getLocalPath().resolve(path).toFile());
            return null;
        }).when(repositoryService).createFile(any(), anyString(), any(InputStream.class));
        ProgrammingExerciseParticipation solutionParticipation = mock(ProgrammingExerciseParticipation.class);
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(solutionParticipation);

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "new statement");
        exerciseProblemStatement.set("old statement");

        var testsSubmission = new ProgrammingSubmission();
        testsSubmission.setId(83L);
        when(testPushService.recordPush(any())).thenReturn(41L);
        when(programmingSubmissionService.createSolutionParticipationSubmissionWithTypeTest(1L, "hash-tests")).thenReturn(testsSubmission);
        GenerationPersistenceService.PersistResult persistResult = service.persist(exercise, user, outcome, "old statement", null, "job-1", () -> true);

        InOrder order = Mockito.inOrder(gitService, resultRepository, programmingSubmissionService, exerciseVersionService);
        order.verify(gitService).getLocalHeadHash(templateRepository);
        order.verify(gitService).commitStagedChanges(templateRepository, "Generate exercise with Hyperion (job-1)", user);
        order.verify(gitService).pushCommitWithLease(templateRepository, "hash-template", "main", "pre-template");
        order.verify(gitService).getLocalHeadHash(solutionRepository);
        order.verify(gitService).commitStagedChanges(solutionRepository, "Generate exercise with Hyperion (job-1)", user);
        order.verify(gitService).pushCommitWithLease(solutionRepository, "hash-solution", "main", "pre-solution");
        order.verify(resultRepository).findFirstBySubmissionParticipationIdOrderByCompletionDateDesc(anyLong());
        order.verify(gitService).getLocalHeadHash(testsRepository);
        order.verify(gitService).commitStagedChanges(testsRepository, "Generate exercise with Hyperion (job-1)", user);
        order.verify(gitService).pushCommitWithLease(testsRepository, "hash-tests", "main", "pre-tests");
        order.verify(programmingSubmissionService).existsNewerSuccessfulTestResultForParticipationAndCommitHash(anyLong(), eq("hash-tests"), any());
        order.verify(exerciseVersionService).createExerciseVersionOrThrow(exercise, user,
                Map.of(RepositoryType.TEMPLATE, "hash-template", RepositoryType.SOLUTION, "hash-solution", RepositoryType.TESTS, "hash-tests"));
        verify(programmingSubmissionService).createSolutionParticipationSubmissionWithTypeTest(1L, "hash-tests");
        verify(continuousIntegrationTriggerService).triggerTestBuild(solutionParticipation, "hash-tests", new TestPushBuildContext(41L, 83L), true);
        verify(programmingExerciseRepository).updateProblemStatementAndTitleIfUnchanged(1L, "new statement", null, "old statement", null);

        assertThat(persistResult.prePersistHeads()).containsEntry(RepositoryType.TEMPLATE, "pre-template").containsEntry(RepositoryType.SOLUTION, "pre-solution")
                .containsEntry(RepositoryType.TESTS, "pre-tests");
        assertThat(persistResult.postPersistHeads()).containsEntry(RepositoryType.TEMPLATE, "hash-template").containsEntry(RepositoryType.SOLUTION, "hash-solution")
                .containsEntry(RepositoryType.TESTS, "hash-tests");
        assertThat(persistResult.persistedProblemStatement()).isEqualTo("new statement");
        assertThat(persistResult.persistedTitle()).isNull();
        verify(gitService).getOrCheckoutRepositoryOnBranch(eq(templateUri), any(Path.class), eq("main"));
        verify(gitService).getOrCheckoutRepositoryOnBranch(eq(solutionUri), any(Path.class), eq("main"));
        verify(gitService).getOrCheckoutRepositoryOnBranch(eq(testsUri), any(Path.class), eq("main"));
        verify(repositoryService).createFile(eq(templateRepository), eq("Template.java"), any(InputStream.class));
        verify(repositoryService).createFile(eq(solutionRepository), eq("Solution.java"), any(InputStream.class));
        verify(repositoryService).createFile(eq(testsRepository), eq("Test.java"), any(InputStream.class));
        assertThat(FileUtils.readFileToByteArray(templateRepository.getLocalPath().resolve("Template.java").toFile())).isEqualTo("t".getBytes(StandardCharsets.UTF_8));
        assertThat(FileUtils.readFileToByteArray(solutionRepository.getLocalPath().resolve("Solution.java").toFile())).isEqualTo("s".getBytes(StandardCharsets.UTF_8));
        assertThat(FileUtils.readFileToByteArray(testsRepository.getLocalPath().resolve("Test.java").toFile())).isEqualTo("x".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void completedSaveWithUnconfirmedReservationReleaseReportsPartialInsteadOfUnchanged() throws Exception {
        service = newService(Duration.ofSeconds(1));
        stubSuccessfulCheckoutAndCommits();
        long exerciseId = exercise.getId();
        @SuppressWarnings("unchecked")
        var coordination = (de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap<String, GenerationLiveSaveService.LiveSaveSlot>) Mockito
                .spy(ReflectionTestUtils.getField(liveSaves, "reservations"));
        ReflectionTestUtils.setField(liveSaves, "reservations", coordination);
        Mockito.doThrow(new IllegalStateException("coordination unavailable")).when(coordination).remove(anyString(), any());
        var outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "# Saved Exercise");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOfSatisfying(GenerationIncompleteException.class, failure -> {
            assertThat(failure.liveExerciseChanged()).isTrue();
            assertThat(failure.savedRepositoryCommits()).containsEntry(RepositoryType.TEMPLATE, "hash-template").containsEntry(RepositoryType.SOLUTION, "hash-solution")
                    .containsEntry(RepositoryType.TESTS, "hash-tests");
            assertThat(failure).hasMessageContaining("The exercise was saved, but releasing its reservation failed").hasCauseInstanceOf(IllegalStateException.class);
            assertThat(failure.getCause()).hasMessage("coordination unavailable");
        });
        assertThat(liveSaves.getSlotInfo(exercise.getId())).isPresent();
        assertThatThrownBy(() -> liveSaves.claim(exercise.getId())).isInstanceOf(de.tum.cit.aet.artemis.core.exception.ConflictException.class);
    }

    @Test
    void rejectedSaveKeepsItsFailureWhenReleasingTheReservationAlsoFails() {
        GenerationOutcome outcome = mock(GenerationOutcome.class);
        var releaseFailure = new IllegalStateException("coordination unavailable");
        long exerciseId = exercise.getId();
        Mockito.doThrow(releaseFailure).when(liveSaves).release(eq(exerciseId), anyString());

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("mechanical verification")
                .satisfies(failure -> assertThat(failure.getSuppressed()).containsExactly(releaseFailure));
        assertThat(liveSaves.getSlotInfo(exercise.getId())).isPresent();
    }

    @Test
    void persist_whenBaselineInvalidationFails_startsNoDurableWrite() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(gitService.getLocalHeadHash(repository)).thenReturn("pre-template", "hash-template");
        when(gitService.getLastCommitHash(templateUri, "main")).thenReturn("pre-template");
        exerciseProblemStatement.set("old statement");
        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of(), Map.of(), "new statement");
        AtomicInteger invalidationAttempts = new AtomicInteger();

        assertThatThrownBy(() -> service.persist(exercise, user, outcome, "old statement", null, "job-1", GenerationMode.GENERATE, () -> true, () -> {
            invalidationAttempts.incrementAndGet();
            throw new IllegalStateException("Distributed cache invalidation failed");
        })).isInstanceOf(GenerationIncompleteException.class).hasMessageContaining("Distributed cache invalidation failed").satisfies(exception -> {
            GenerationIncompleteException incomplete = (GenerationIncompleteException) exception;
            assertThat(incomplete.liveExerciseChanged()).isFalse();
        });

        verify(gitService, never()).pushCommitWithLease(any(), any(), any(), any());
        verify(gitService, never()).resetToCommitAndForcePush(any(), any(), any(), any());
        verify(programmingExerciseRepository, never()).updateProblemStatementAndTitleIfUnchanged(anyLong(), any(), any(), any(), any());
        verify(continuousIntegrationTriggerService, never()).triggerBuild(any(), any(), any());
        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(any(), any());
        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(any(), any(), anyMap());
        assertThat(invalidationAttempts).hasValue(1);
    }

    @Test
    void persist_runsTheBeforeDurableMutationHookOnce_acrossEveryRepositoryPushAndTheMetadataSave() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        exerciseProblemStatement.set("old statement");
        AtomicInteger invalidationAttempts = new AtomicInteger();

        service.persist(exercise, user, outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "new statement"), "old statement", null,
                "job-1", GenerationMode.GENERATE, () -> true, invalidationAttempts::incrementAndGet);

        // Four call sites reach the hook (one per repository commit plus the metadata save) and it is a cache invalidation the caller pays for, so only the first may run it.
        assertThat(invalidationAttempts).hasValue(1);
        verify(gitService, times(3)).pushCommitWithLease(any(), anyString(), anyString(), anyString());
        verify(programmingExerciseRepository).updateProblemStatementAndTitleIfUnchanged(1L, "new statement", null, "old statement", null);
    }

    @Test
    void persist_whenCandidateIsANoOp_preservesTheExistingBaseline() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(gitService.isWorkingCopyClean(repository)).thenReturn(true);
        AtomicInteger invalidationAttempts = new AtomicInteger();

        service.persist(exercise, user, outcomeWith(Map.of("Template.java", "unchanged"), Map.of(), Map.of(), ""), null, null, "job-1", GenerationMode.GENERATE, () -> true,
                invalidationAttempts::incrementAndGet);

        assertThat(invalidationAttempts).hasValue(0);
        verify(gitService, never()).pushCommitWithLease(any(), any(), any(), any());
        verify(programmingExerciseRepository, never()).updateProblemStatementAndTitleIfUnchanged(anyLong(), any(), any(), any(), any());
    }

    @Test
    void persist_whenDraftEligibilityIsLostBeforePush_doesNotPublishTheCommit() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(gitService.getLocalHeadHash(repository)).thenReturn("pre-template", "hash-template");
        when(gitService.getLastCommitHash(templateUri, "main")).thenReturn("pre-template");
        AtomicBoolean eligible = new AtomicBoolean(true);
        when(gitService.commitStagedChanges(any(), anyString(), any())).thenAnswer(invocation -> {
            eligible.set(false);
            return "hash-template";
        });

        assertThatThrownBy(() -> service.persist(exercise, user, outcomeWith(Map.of("Template.java", "t"), Map.of(), Map.of(), ""), null, null, "job-1", GenerationMode.GENERATE,
                eligible::get)).isInstanceOf(GenerationIncompleteException.class).satisfies(exception -> {
                    GenerationIncompleteException incomplete = (GenerationIncompleteException) exception;
                    assertThat(incomplete.liveExerciseChanged()).isFalse();
                });

        verify(gitService, never()).pushCommitWithLease(any(), any(), any(), any());
        verify(gitService, never()).resetToCommitAndForcePush(any(), any(), any(), any());
    }

    @Test
    void persist_whenDraftEligibilityIsLostDuringPush_compensatesThePublishedCommit() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(gitService.getLocalHeadHash(repository)).thenReturn("pre-template", "hash-template");
        AtomicBoolean eligible = new AtomicBoolean(true);
        doAnswer(invocation -> {
            eligible.set(false);
            return null;
        }).when(gitService).pushCommitWithLease(repository, "hash-template", "main", "pre-template");

        assertThatThrownBy(() -> service.persist(exercise, user, outcomeWith(Map.of("Template.java", "t"), Map.of(), Map.of(), ""), null, null, "job-1", GenerationMode.GENERATE,
                eligible::get)).isInstanceOf(GenerationIncompleteException.class).satisfies(exception -> {
                    GenerationIncompleteException incomplete = (GenerationIncompleteException) exception;
                    assertThat(incomplete.liveExerciseChanged()).isFalse();
                });

        verify(gitService).pushCommitWithLease(repository, "hash-template", "main", "pre-template");
        verify(gitService).resetToCommitAndForcePush(repository, "pre-template", "hash-template", "main");
        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(any(), any(), anyMap());
    }

    @Test
    void persist_usesExerciseRepositoryBranch() throws Exception {
        String exerciseBranch = "release";
        ProgrammingExerciseBuildConfig buildConfig = mock(ProgrammingExerciseBuildConfig.class);
        when(buildConfig.getBranch()).thenReturn(exerciseBranch);
        when(buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(exercise.getId())).thenReturn(buildConfig);
        repository = mock(Repository.class);
        stubRepositoryWorkingTree(repository);
        when(gitService.getOrCheckoutRepositoryOnBranch(any(LocalVCRepositoryUri.class), any(Path.class), eq(exerciseBranch))).thenReturn(repository);
        when(gitService.getFileByName(any(), any())).thenReturn(Optional.empty());
        when(repositoryService.getFiles(any())).thenReturn(Map.of());
        when(gitService.getLocalHeadHash(repository)).thenReturn("pre-template", "pre-solution", "pre-tests");
        when(gitService.commitStagedChanges(any(), anyString(), any())).thenReturn("hash-template", "hash-solution", "hash-tests");
        when(gitService.getLastCommitHash(templateUri, exerciseBranch)).thenReturn("hash-template");
        when(gitService.getLastCommitHash(solutionUri, exerciseBranch)).thenReturn("hash-solution");
        when(gitService.getLastCommitHash(testsUri, exerciseBranch)).thenReturn("hash-tests");
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));

        GenerationPersistenceService.PersistResult result = service.persist(exercise, user,
                outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), ""));

        assertThat(result.repositoryBranch()).isEqualTo(exerciseBranch);
        verify(gitService, times(3)).getOrCheckoutRepositoryOnBranch(any(LocalVCRepositoryUri.class), any(Path.class), eq(exerciseBranch));
        verify(gitService).pushCommitWithLease(repository, "hash-template", exerciseBranch, "pre-template");
        verify(gitService).pushCommitWithLease(repository, "hash-solution", exerciseBranch, "pre-solution");
        verify(gitService).pushCommitWithLease(repository, "hash-tests", exerciseBranch, "pre-tests");
    }

    @Test
    void persist_omitsUnchangedRepositoriesFromTheRevertHeads() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(gitService.isWorkingCopyClean(repository)).thenReturn(true, false, false);
        when(gitService.getLastCommitHash(templateUri, "main")).thenReturn("pre-template");
        when(gitService.getLastCommitHash(solutionUri, "main")).thenReturn("hash-template");
        when(gitService.getLastCommitHash(testsUri, "main")).thenReturn("hash-solution");
        ProgrammingExerciseParticipation solutionParticipation = mock(ProgrammingExerciseParticipation.class);
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(solutionParticipation);
        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "");

        GenerationPersistenceService.PersistResult result = service.persist(exercise, user, outcome);

        assertThat(result.prePersistHeads()).doesNotContainKey(RepositoryType.TEMPLATE).containsEntry(RepositoryType.SOLUTION, "pre-solution").containsEntry(RepositoryType.TESTS,
                "pre-tests");
        assertThat(result.postPersistHeads()).doesNotContainKey(RepositoryType.TEMPLATE);
    }

    @Test
    void persist_whenRepositoryChangedAfterVerification_refusesToOverwriteStaleSeed() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(gitService.getLocalHeadHash(repository)).thenReturn("changed-template");
        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of(), Map.of(), "");
        when(outcome.seedRepositoryHeads()).thenReturn(Map.of(RepositoryType.TEMPLATE, "seed-template"));

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class)
                .hasMessageContaining("changed after Hyperion verified");

        verify(repositoryService, never()).commitChanges(any(), any());
    }

    @Test
    void persistRejectsChangedPythonImageEvenWhenTheDefaultBuildPhasesAreUnchanged() {
        when(exercise.getProgrammingLanguage()).thenReturn(ProgrammingLanguage.PYTHON);
        when(exercise.getProjectType()).thenReturn(null);
        when(images.getImage(ProgrammingLanguage.PYTHON, Optional.empty())).thenReturn("python:default");
        var phases = List.of(new BuildPhaseDTO("compile", PythonTestHarness.COMPILE, null, false, null),
                new BuildPhaseDTO("test", PythonTestHarness.TEST, null, false, List.of(PythonTestHarness.REPORTS)));
        var config = new ProgrammingExerciseBuildConfig();
        config.setBuildPlanConfiguration(new BuildPlanPhasesDTO(phases, "other:image").toBuildPlanConfiguration());
        when(buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(1L)).thenReturn(config);
        var outcome = outcomeWith(Map.of("counter.py", "starter"), Map.of("counter.py", "solution"), Map.of("behavior/test_exercise.py", "tests"), "statement");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(IllegalStateException.class).hasMessageContaining("configuration changed");
        verifyNoInteractions(gitService, repositoryService, continuousIntegrationTriggerService, exerciseVersionService);
    }

    @Test
    void persistPythonDraftReplacesTheDefaultTestsRootMarkerAndRetainsBothPackageMarkers() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(exercise.getProgrammingLanguage()).thenReturn(de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage.PYTHON);
        when(exercise.getProjectType()).thenReturn(null);
        when(repositoryService.getFiles(repository)).thenReturn(Map.of("policy.py", FileType.FILE), Map.of("policy.py", FileType.FILE),
                Map.of("__init__.py", FileType.FILE, "behavior/__init__.py", FileType.FILE, "structural/__init__.py", FileType.FILE, "behavior/test_policy.py", FileType.FILE));
        var statement = "[task][Count](test_count)";
        var tests = Map.of("behavior/__init__.py", "", "structural/__init__.py", "", "behavior/test_exercise.py",
                "from assignment.counter import count\ndef test_count(): assert count(1) == 2");
        var outcome = outcomeWith(Map.of("counter.py", "def count(n): raise NotImplementedError"), Map.of("counter.py", "def count(n): return n + 1"), tests, statement);

        var result = service.persist(exercise, user, outcome);

        verify(repositoryService).deleteFile(repository, "__init__.py");
        verify(repositoryService).deleteFile(repository, "behavior/test_policy.py");
        verify(repositoryService, Mockito.times(2)).deleteFile(repository, "policy.py");
        for (String file : tests.keySet()) {
            verify(repositoryService).createFile(eq(repository), eq(file), any(InputStream.class));
        }
        verify(programmingSubmissionService).createSolutionParticipationSubmissionWithTypeTest(1L, "hash-tests");
        assertThat(result.persistedProblemStatement()).isEqualTo(statement);
    }

    @Test
    void persist_emptyVerifiedTemplateRemovesOldFiles() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(repositoryService.getFiles(repository)).thenReturn(Map.of("src/Old.java", FileType.FILE, "src/old.class", FileType.FILE), Map.of(), Map.of());
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        GenerationOutcome outcome = outcomeWith(Map.of(), Map.of("Solution.java", "solution"), Map.of("Test.java", "test"), "");
        when(outcome.seedRepositoryHeads()).thenReturn(Map.of(RepositoryType.TEMPLATE, "pre-template"));

        GenerationPersistenceService.PersistResult result = service.persist(exercise, user, outcome);

        verify(repositoryService).deleteFile(repository, "src/Old.java");
        verify(repositoryService).deleteFile(repository, "src/old.class");
        verify(gitService).pushCommitWithLease(repository, "hash-template", "main", "pre-template");
        assertThat(result.postPersistHeads()).containsEntry(RepositoryType.TEMPLATE, "hash-template");
    }

    @Test
    void persist_emptyVerifiedTemplateRejectsChangedHeadBeforeDeletingFiles() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(gitService.getLocalHeadHash(repository)).thenReturn("changed-template");
        GenerationOutcome outcome = outcomeWith(Map.of(), Map.of("Solution.java", "solution"), Map.of("Test.java", "test"), "");
        when(outcome.seedRepositoryHeads()).thenReturn(Map.of(RepositoryType.TEMPLATE, "pre-template"));

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class)
                .hasMessageContaining("changed after Hyperion verified");

        verify(repositoryService, never()).deleteFile(any(), anyString());
    }

    @Test
    void persist_emptyVerifiedTemplateAlreadyCleanDoesNotCreateCommit() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(gitService.isWorkingCopyClean(repository)).thenReturn(true, false, false);
        when(gitService.getLastCommitHash(templateUri, "main")).thenReturn("pre-template");
        when(gitService.getLastCommitHash(solutionUri, "main")).thenReturn("hash-template");
        when(gitService.getLastCommitHash(testsUri, "main")).thenReturn("hash-solution");
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        GenerationOutcome outcome = outcomeWith(Map.of(), Map.of("Solution.java", "solution"), Map.of("Test.java", "test"), "");
        when(outcome.seedRepositoryHeads()).thenReturn(Map.of(RepositoryType.TEMPLATE, "pre-template"));

        GenerationPersistenceService.PersistResult result = service.persist(exercise, user, outcome);

        assertThat(result.postPersistHeads()).doesNotContainKey(RepositoryType.TEMPLATE);
        verify(gitService, never()).pushCommitWithLease(repository, "hash-template", "main", "pre-template");
        verify(repositoryService, never()).deleteFile(any(), anyString());
    }

    @Test
    void persist_detectsRepositoryDivergenceBeforeMetadataFinalizationWithoutOverwritingIt() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(gitService.getLastCommitHash(templateUri, "main")).thenReturn("concurrent-instructor-head");
        when(gitService.getLastCommitHash(solutionUri, "main")).thenReturn("hash-solution");
        when(gitService.getLastCommitHash(testsUri, "main")).thenReturn("hash-tests");

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class).hasMessageContaining("stale repository set")
                .hasMessageContaining("manual review");

        verify(gitService).resetToCommitAndForcePush(repository, "pre-tests", "hash-tests", "main");
        verify(gitService).resetToCommitAndForcePush(repository, "pre-solution", "hash-solution", "main");
        verify(gitService, never()).resetToCommitAndForcePush(any(), eq("pre-template"), any(), any());
        verify(programmingExerciseRepository, never()).updateProblemStatementAndTitleIfUnchanged(anyLong(), any(), any(), any(), any());
    }

    @Test
    void persist_rechecksRepositoryHeadsAfterTestCaseSyncBeforeCreatingVersion() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        // Keyed on the event that must precede the re-check rather than a call count, which would only encode how many times persist reads the head today.
        AtomicBoolean testsBuildTriggered = new AtomicBoolean();
        doAnswer(invocation -> {
            testsBuildTriggered.set(true);
            return null;
        }).when(continuousIntegrationTriggerService).triggerRestrictedBuild(any(), anyString(), any());
        when(gitService.getLastCommitHash(templateUri, "main")).thenAnswer(invocation -> testsBuildTriggered.get() ? "concurrent-instructor-head" : "hash-template");

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class).hasMessageContaining("stale repository set")
                .hasMessageContaining("instructor review");

        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(exercise, user);
        verify(gitService, never()).resetToCommitAndForcePush(any(), eq("pre-template"), any(), any());
    }

    @Test
    void persist_whenExerciseVersionCreationFails_keepsVerifiedRepositoryCommitsForInstructorReview() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        ProgrammingExerciseParticipation solutionParticipation = mock(ProgrammingExerciseParticipation.class);
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(solutionParticipation);
        Mockito.doThrow(new IllegalStateException("version store down")).when(exerciseVersionService).createExerciseVersionOrThrow(eq(exercise), eq(user), anyMap());

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class).hasMessageContaining("exercise version");

        verify(gitService, never()).resetToCommitAndForcePush(any(), any(), any(), any());
    }

    @Test
    void persist_whenTestsBuildBaselineCannotBeCaptured_compensatesBeforePushingTests() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenThrow(new IllegalStateException("build state unavailable"));

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class).hasMessageContaining("build state unavailable");

        InOrder order = Mockito.inOrder(gitService, exerciseVersionService);
        order.verify(gitService).resetToCommitAndForcePush(repository, "pre-solution", "hash-solution", "main");
        order.verify(gitService).resetToCommitAndForcePush(repository, "pre-template", "hash-template", "main");
        verify(gitService, never()).pushCommitWithLease(repository, "hash-tests", "main", "pre-tests");
        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(exercise, user);
    }

    @Test
    void persist_keepsVerifiedRepositoryCommits_whenProblemStatementUpdateFails() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        exerciseProblemStatement.set("old statement");
        when(programmingExerciseRepository.updateProblemStatementAndTitleIfUnchanged(1L, "new statement", null, "old statement", null)).thenReturn(0);

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "new statement");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class).hasMessageContaining("problem statement");

        verify(gitService, never()).resetToCommitAndForcePush(any(), any(), any(), any());
        verify(programmingSubmissionService, never()).existsNewerSuccessfulTestResultForParticipationAndCommitHash(anyLong(), anyString(), any());
        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(exercise, user);
    }

    /**
     * The pre-write metadata guard compares the exercise's live problem statement and title against the values captured when the job started, tolerating only the drift the
     * platform itself introduces (line endings, outer whitespace, the initial test-case sync's task-reference ids). Each row is one accepted or rejected drift shape.
     */
    static Stream<Arguments> metadataGuardCases() {
        return Stream.of(
                Arguments.of("instructor edited the statement while generation ran", "manual edit while generation was running", null, "original statement", null, true, false,
                        "new statement", true),
                Arguments.of("exercise row disappeared", "old statement", null, "old statement", null, false, false, "new statement", true),
                Arguments.of("line endings and outer whitespace drifted", " old\r\nstatement\n", "Original title", "old\nstatement", "Original title", true, false, "new statement",
                        false),
                Arguments.of("initial test-case sync canonicalized task reference ids", "[task][Sort](<testid>7</testid>)", "Original title", "[task][Sort](testBubbleSort)",
                        "Original title", true, true, "new statement", false),
                Arguments.of("markdown-meaningful whitespace edit", "old    statement", "Original title", "old statement", "Original title", true, false, "new statement", true),
                Arguments.of("title edit while the statement output is unchanged", "old statement", "Edited title", "old statement", "Original title", true, false, "old statement",
                        true));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("metadataGuardCases")
    void persist_metadataGuard(String scenario, String currentProblemStatement, String currentTitle, String expectedProblemStatement, String expectedTitle, boolean rowPresent,
            boolean canonicalizesTaskIds, String producedProblemStatement, boolean expectThrow) throws Exception {
        stubSuccessfulCheckoutAndCommits();
        exerciseProblemStatement.set(currentProblemStatement);
        exerciseTitle.set(currentTitle);
        if (!rowPresent) {
            when(programmingExerciseRepository.findById(1L)).thenReturn(Optional.empty());
        }
        if (canonicalizesTaskIds) {
            doAnswer(invocation -> {
                ProgrammingExercise candidate = invocation.getArgument(0);
                candidate.setProblemStatement(candidate.getProblemStatement().replace("<testid>7</testid>", "testBubbleSort"));
                return null;
            }).when(programmingExerciseTaskService).replaceTestIdsWithNames(any());
        }
        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), producedProblemStatement);

        if (expectThrow) {
            // Plain IllegalStateException, never GenerationIncompleteException: that pins the guard ahead of the commit block, whose catch would report a half-saved exercise.
            assertThatThrownBy(() -> service.persist(exercise, user, outcome, expectedProblemStatement, expectedTitle)).isInstanceOf(IllegalStateException.class)
                    .isNotInstanceOf(GenerationIncompleteException.class).hasMessageContaining("problem statement");
            verify(repositoryService, never()).commitChanges(any(), any());
            verify(programmingExerciseRepository, never()).updateProblemStatementAndTitleIfUnchanged(anyLong(), any(), any(), any(), any());
            return;
        }
        service.persist(exercise, user, outcome, expectedProblemStatement, expectedTitle);

        // The compare-and-set writes against the exercise's exact live value, not the normalized one the guard compared.
        verify(programmingExerciseRepository).updateProblemStatementAndTitleIfUnchanged(1L, producedProblemStatement, currentTitle, currentProblemStatement, currentTitle);
    }

    @Test
    void persist_refusesMixedExpectedAndTargetMetadataDuringProblemStatementSave() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        exerciseProblemStatement.set("");
        exerciseTitle.set("Brief title");

        ProgrammingExercise currentAtStart = new ProgrammingExercise();
        currentAtStart.setProblemStatement("");
        currentAtStart.setTitle("Brief title");
        ProgrammingExercise mixedManualEdit = new ProgrammingExercise();
        mixedManualEdit.setProblemStatement("# Generated title\n\nnew statement");
        mixedManualEdit.setTitle("Brief title");
        when(programmingExerciseRepository.findById(1L)).thenReturn(Optional.of(currentAtStart), Optional.of(mixedManualEdit));

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "# Generated title\n\nnew statement");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome, "", "Brief title")).isInstanceOf(GenerationIncompleteException.class)
                .hasMessageContaining("problem statement/title changed");

        verify(programmingExerciseRepository, never()).updateProblemStatementAndTitleIfUnchanged(anyLong(), any(), any(), any(), any());
        verify(gitService, never()).resetToCommitAndForcePush(any(), any(), any(), any());
        verify(programmingSubmissionService, never()).existsNewerSuccessfulTestResultForParticipationAndCommitHash(anyLong(), anyString(), any());
        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(exercise, user);
    }

    @Test
    void persist_refusesMetadataEditAfterRepositoryCommitsBeforeVersionWhenProblemStatementOutputIsUnchanged() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        ProgrammingExerciseParticipation solutionParticipation = mock(ProgrammingExerciseParticipation.class);
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(solutionParticipation);
        exerciseProblemStatement.set("old statement");
        exerciseTitle.set("Old title");

        ProgrammingExercise currentAtStart = new ProgrammingExercise();
        currentAtStart.setProblemStatement("old statement");
        currentAtStart.setTitle("Old title");
        ProgrammingExercise manualEditBeforeVersion = new ProgrammingExercise();
        manualEditBeforeVersion.setProblemStatement("old statement");
        manualEditBeforeVersion.setTitle("Manual edit");
        when(programmingExerciseRepository.findById(1L)).thenReturn(Optional.of(currentAtStart), Optional.of(manualEditBeforeVersion));

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "old statement");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome, "old statement", "Old title")).isInstanceOf(GenerationIncompleteException.class)
                .hasMessageContaining("problem statement/title changed");

        verify(gitService, never()).resetToCommitAndForcePush(any(), any(), any(), any());
    }

    @Test
    void persist_keepsSavedProblemStatementAndRepositories_whenTaskExtractionFails() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        exerciseProblemStatement.set("old statement");
        ProgrammingExercise currentBeforeSave = new ProgrammingExercise();
        currentBeforeSave.setProblemStatement("old statement");
        ProgrammingExercise currentAfterSave = new ProgrammingExercise();
        currentAfterSave.setProblemStatement("new statement");
        when(programmingExerciseRepository.findById(1L)).thenReturn(Optional.of(currentBeforeSave), Optional.of(currentBeforeSave), Optional.of(currentAfterSave));
        Mockito.doThrow(new IllegalStateException("task extraction failed")).doNothing().when(programmingExerciseTaskService).updateTasksFromProblemStatement(exercise);

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "new statement");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class).hasMessageContaining("task extraction failed");

        verify(gitService, never()).resetToCommitAndForcePush(any(), any(), any(), any());
        verify(programmingExerciseRepository).updateProblemStatementAndTitleIfUnchanged(1L, "new statement", null, "old statement", null);
        verify(programmingExerciseRepository, never()).updateProblemStatementAndTitleIfUnchanged(1L, "old statement", null, "new statement", null);
        verify(programmingSubmissionService, never()).existsNewerSuccessfulTestResultForParticipationAndCommitHash(anyLong(), anyString(), any());
        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(exercise, user);
    }

    @Test
    @SuppressWarnings("unchecked")
    void persist_doesNotTrustAnAgentControlledBuildGateName() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));

        ProgrammingExerciseTestCase buildGate = new ProgrammingExerciseTestCase().testName("GBS-Tester-1.36.CompileSort").weight(1.0).active(true);
        ProgrammingExerciseTestCase behaviour = new ProgrammingExerciseTestCase().testName("sort-test.push_then_pop").weight(1.0).active(true);
        when(testCaseRepository.findByExerciseId(1L)).thenReturn(Set.of(buildGate, behaviour));

        service.persist(exercise, user, outcomeWith(Map.of("Template.cpp", "t"), Map.of("Solution.cpp", "s"), Map.of("Test.cpp", "x"), ""));

        assertThat(buildGate.getWeight()).as("agent-controlled name remains an ordinary graded test").isEqualTo(1.0);
        assertThat(behaviour.getWeight()).as("behaviour test left graded").isEqualTo(1.0);
        verify(testCaseRepository, never()).saveAll(any());
    }

    @Test
    void persist_waitsForTheCompleteSyncWithoutReclassifyingTestsByName() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));

        ProgrammingExerciseTestCase configure = new ProgrammingExerciseTestCase().testName("GBS-Tester-1.36.TestConfigure").weight(1.0).active(true);
        ProgrammingExerciseTestCase compileSort = new ProgrammingExerciseTestCase().testName("GBS-Tester-1.36.CompileSort").weight(1.0).active(true);
        ProgrammingExerciseTestCase behaviour = new ProgrammingExerciseTestCase().testName("sort-test.push_then_pop").weight(1.0).active(true);
        AtomicInteger matchingResultPolls = new AtomicInteger();
        when(programmingSubmissionService.existsNewerSuccessfulTestResultForParticipationAndCommitHash(anyLong(), eq("hash-tests"), any()))
                .thenAnswer(invocation -> matchingResultPolls.incrementAndGet() >= 3);
        when(testCaseRepository.findByExerciseId(1L)).thenAnswer(invocation -> matchingResultPolls.get() >= 3 ? Set.of(configure, compileSort, behaviour) : Set.of(configure));

        service.persist(exercise, user, outcomeWith(Map.of("Template.cpp", "t"), Map.of("Solution.cpp", "s"), Map.of("Test.cpp", "x"), ""));

        assertThat(configure.getWeight()).isEqualTo(1.0);
        assertThat(compileSort.getWeight()).isEqualTo(1.0);
        assertThat(behaviour.getWeight()).as("behaviour test left graded").isEqualTo(1.0);
        // The wait is for a result of the TESTS commit this persist pushed: the stub only answers for that hash, so a run polling on anything else never sees the complete set.
        verify(programmingSubmissionService, atLeastOnce()).existsNewerSuccessfulTestResultForParticipationAndCommitHash(anyLong(), eq("hash-tests"), any());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void approvalCannotOverwriteGradingChangedWhileARevisionWasOpen(boolean structured) {
        var test = new ProgrammingExerciseTestCase().testName("behaviourTest").weight(1.0).visibility(Visibility.ALWAYS).active(true);
        when(testCaseRepository.findByExerciseId(1L)).thenReturn(Set.of(test));
        String plan = "{\"tests\":[{\"name\":\"behaviourTest\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";
        var proposal = outcomeWithPlan(Map.of(), Map.of(), Map.of("Test.java", "tests"), "new statement", structured ? null : plan);
        when(proposal.isStructuredRevision()).thenReturn(structured);
        when(proposal.seedGrading()).thenReturn(GenerationGrading.Snapshot.of(Set.of(test)));
        test.setWeight(2.0);
        Runnable beforeMutation = mock(Runnable.class);

        assertThatThrownBy(
                () -> service.persist(exercise, user, proposal, exercise.getProblemStatement(), exercise.getTitle(), "job-1", GenerationMode.ADAPT, () -> true, beforeMutation))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Grading changed");
        Mockito.verifyNoInteractions(beforeMutation, gitService, repositoryService, exerciseVersionService);
        verify(testCaseRepository, never()).saveAll(any());
        assertThat(test.getWeight()).isEqualTo(2.0);
    }

    @Test
    void gradingOnlySaveInvalidatesPriorUndoAndRestoresOriginalGrading() {
        ProgrammingExerciseTestCase behaviour = new ProgrammingExerciseTestCase().testName("behaviourTest").weight(1.0).visibility(Visibility.ALWAYS).active(true);
        when(testCaseRepository.findByExerciseId(1L)).thenReturn(Set.of(behaviour));
        when(exercise.getDueDate()).thenReturn(ZonedDateTime.now().plusDays(1));
        String plan = "{\"tests\":[{\"name\":\"behaviourTest\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"AFTER_DUE_DATE\"}]}";
        Runnable invalidateBaseline = mock(Runnable.class);

        GenerationPersistenceService.PersistResult saved = service.persist(exercise, user, outcomeWithPlan(Map.of(), Map.of(), Map.of(), "", plan), null, null, "job",
                GenerationMode.GENERATE, () -> true, invalidateBaseline);

        assertThat(saved.postPersistHeads()).isEmpty();
        assertThat(behaviour.getWeight()).isEqualTo(3.0);
        assertThat(behaviour.getVisibility()).isEqualTo(Visibility.AFTER_DUE_DATE);
        var order = inOrder(invalidateBaseline, testCaseRepository);
        order.verify(invalidateBaseline).run();
        order.verify(testCaseRepository).saveAll(any());
        assertThat(service.resyncAfterRevertWithSignal(exercise, user, null, null, null, null, null, Map.of(), saved.previousGrading(), saved.savedGrading(), () -> true)).isTrue();
        assertThat(behaviour.getWeight()).isEqualTo(1.0);
        assertThat(behaviour.getVisibility()).isEqualTo(Visibility.ALWAYS);
        verify(programmingExerciseCreationScheduleService, times(2)).scheduleOperations(1L);
    }

    @Test
    void repeatingAnIdenticalPlanDoesNotInvalidateThePreviousUndoBaseline() {
        ProgrammingExerciseTestCase behaviour = new ProgrammingExerciseTestCase().testName("behaviourTest").weight(1.0).visibility(Visibility.ALWAYS).active(true);
        when(testCaseRepository.findByExerciseId(1L)).thenReturn(Set.of(behaviour));
        String plan = "{\"tests\":[{\"name\":\"behaviourTest\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";
        GenerationOutcome outcome = outcomeWithPlan(Map.of(), Map.of(), Map.of(), "", plan);
        service.persist(exercise, user, outcome);
        Runnable invalidateBaseline = mock(Runnable.class);

        GenerationPersistenceService.PersistResult repeated = service.persist(exercise, user, outcome, null, null, "job", GenerationMode.GENERATE, () -> true, invalidateBaseline);

        verifyNoInteractions(invalidateBaseline);
        assertThat(repeated.previousGrading()).isEqualTo(repeated.savedGrading());
        verify(testCaseRepository).saveAll(any());
    }

    @Test
    void gradingUndoRefusesInstructorChangesAndAllowsAnAlreadyRestoredValue() {
        ProgrammingExerciseTestCase behaviour = new ProgrammingExerciseTestCase().testName("behaviourTest").weight(1.0).bonusPoints(2.0).visibility(Visibility.ALWAYS).active(true);
        when(testCaseRepository.findByExerciseId(1L)).thenReturn(Set.of(behaviour));
        String plan = "{\"tests\":[{\"name\":\"behaviourTest\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";
        GenerationPersistenceService.PersistResult saved = service.persist(exercise, user, outcomeWithPlan(Map.of(), Map.of(), Map.of(), "", plan));

        behaviour.setBonusPoints(1.0);
        assertThat(service.canRestoreGrading(1L, saved.previousGrading(), saved.savedGrading())).isFalse();
        behaviour.setBonusPoints(2.0);
        behaviour.setWeight(7.0);
        assertThat(service.canRestoreGrading(1L, saved.previousGrading(), saved.savedGrading())).isFalse();
        behaviour.setWeight(1.0);
        assertThat(service.canRestoreGrading(1L, saved.previousGrading(), saved.savedGrading())).isTrue();
        doThrow(new IllegalStateException("scheduler unavailable")).doNothing().when(programmingExerciseCreationScheduleService).scheduleOperations(1L);
        assertThat(service.resyncAfterRevertWithSignal(exercise, user, null, null, null, null, null, Map.of(), saved.previousGrading(), saved.savedGrading(), () -> true))
                .isFalse();
        assertThat(service.resyncAfterRevertWithSignal(exercise, user, null, null, null, null, null, Map.of(), saved.previousGrading(), saved.savedGrading(), () -> true)).isTrue();
        assertThat(behaviour.getWeight()).isEqualTo(1.0);
        assertThat(behaviour.getBonusPoints()).isEqualTo(2.0);
        verify(programmingExerciseCreationScheduleService, times(2)).scheduleOperations(1L);
    }

    @Test
    void persist_appliesHiddenPlanUsingFreshDueDateAndSchedulesCanonicalRecalculation() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        ProgrammingExercise current = new ProgrammingExercise();
        current.setId(1L);
        current.setProgrammingLanguage(de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage.JAVA);
        current.setProjectType(de.tum.cit.aet.artemis.programming.domain.ProjectType.PLAIN_GRADLE);
        current.setDueDate(ZonedDateTime.now().plusDays(1));
        when(programmingExerciseRepository.findByIdWithAuxiliaryRepositoriesElseThrow(1L)).thenReturn(current);
        ProgrammingExerciseTestCase behaviour = new ProgrammingExerciseTestCase().testName("behaviourTest").weight(1.0).visibility(Visibility.ALWAYS).active(true);
        when(testCaseRepository.findByExerciseId(1L)).thenReturn(Set.of(behaviour));
        String plan = "{\"tests\":[{\"name\":\"behaviourTest\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"AFTER_DUE_DATE\"}]}";

        service.persist(exercise, user, outcomeWithPlan(Map.of("Template.cpp", "t"), Map.of("Solution.cpp", "s"), Map.of("Test.cpp", "x"), "", plan));

        assertThat(behaviour.getWeight()).isEqualTo(3.0);
        assertThat(behaviour.getVisibility()).isEqualTo(Visibility.AFTER_DUE_DATE);
        verify(programmingExerciseCreationScheduleService).scheduleOperations(1L);
    }

    @Test
    void persistKeepsServerSeededStructuralChecksVisibleAndZeroWeightWithoutAgentPlanEntries() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        ProgrammingExerciseTestCase behaviour = new ProgrammingExerciseTestCase().testName("behaviourTest").weight(1.0).visibility(Visibility.ALWAYS).active(true);
        ProgrammingExerciseTestCase structural = new ProgrammingExerciseTestCase().testName("testClass[Strategy]").weight(1.0).visibility(Visibility.AFTER_DUE_DATE).active(true);
        structural.setType(ProgrammingExerciseTestCaseType.STRUCTURAL);
        when(testCaseRepository.findByExerciseId(1L)).thenReturn(Set.of(behaviour, structural));
        String plan = "{\"tests\":[{\"name\":\"behaviourTest\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";

        service.persist(exercise, user, outcomeWithPlan(Map.of("Template.cpp", "t"), Map.of("Solution.cpp", "s"), Map.of("Test.cpp", "x"), "", plan));

        assertThat(behaviour.getWeight()).isEqualTo(3.0);
        assertThat(structural.getWeight()).isZero();
        assertThat(structural.getVisibility()).isEqualTo(Visibility.ALWAYS);
    }

    @Test
    void preservationChecksPersistWithZeroCreditAndTheirPreviousGradingCanBeRestored() {
        ProgrammingExerciseTestCase assessed = new ProgrammingExerciseTestCase().testName("acceptsFraction").weight(1.0).visibility(Visibility.ALWAYS).active(true);
        ProgrammingExerciseTestCase preservation = new ProgrammingExerciseTestCase().testName("preservesGuard").weight(2.0).bonusPoints(2.0).visibility(Visibility.AFTER_DUE_DATE)
                .active(true);
        when(testCaseRepository.findByExerciseId(1L)).thenReturn(Set.of(assessed, preservation));
        String plan = """
                {"tests":[
                  {"name":"acceptsFraction","seam":"S1","seamWeightTier":3,"visibility":"ALWAYS"},
                  {"name":"preservesGuard","purpose":"PRESERVATION","seamWeightTier":0,"visibility":"ALWAYS"}
                ]}
                """;

        GenerationPersistenceService.PersistResult saved = service.persist(exercise, user, outcomeWithPlan(Map.of(), Map.of(), Map.of(), "", plan));

        assertThat(assessed.getWeight()).isEqualTo(3.0);
        assertThat(preservation.getWeight()).isZero();
        assertThat(preservation.getBonusPoints()).isZero();
        assertThat(new de.tum.cit.aet.artemis.programming.service.TestCasePointsService(testCaseRepository).calculatePointsForTestCase(preservation, Set.of(assessed, preservation),
                exercise.getMaxPoints(), 3.0, false)).isZero();
        preservation.setBonusPoints(1.0);
        assertThat(service.canRestoreGrading(1L, saved.previousGrading(), saved.savedGrading())).isFalse();
        preservation.setBonusPoints(0.0);
        assertThat(preservation.getVisibility()).isEqualTo(Visibility.ALWAYS);
        assertThat(service.resyncAfterRevertWithSignal(exercise, user, null, null, null, null, null, Map.of(), saved.previousGrading(), saved.savedGrading(), () -> true)).isTrue();
        assertThat(assessed.getWeight()).isEqualTo(1.0);
        assertThat(preservation.getWeight()).isEqualTo(2.0);
        assertThat(preservation.getBonusPoints()).isEqualTo(2.0);
        assertThat(preservation.getVisibility()).isEqualTo(Visibility.AFTER_DUE_DATE);
    }

    @Test
    void persist_appliesVerifiedPlanEvenWhenTheTestsRepositoryHasNoNewCommit() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(gitService.commitStagedChanges(any(), anyString(), any())).thenReturn("hash-template", "hash-solution", null);
        ProgrammingExerciseTestCase behaviour = new ProgrammingExerciseTestCase().testName("behaviourTest").weight(1.0).visibility(Visibility.ALWAYS).active(true);
        when(testCaseRepository.findByExerciseId(1L)).thenReturn(Set.of(behaviour));
        String plan = "{\"tests\":[{\"name\":\"behaviourTest\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";

        service.persist(exercise, user, outcomeWithPlan(Map.of("Template.cpp", "t"), Map.of("Solution.cpp", "s"), Map.of("Test.cpp", "x"), "", plan));

        assertThat(behaviour.getWeight()).isEqualTo(3.0);
        verify(continuousIntegrationTriggerService, never()).triggerRestrictedBuild(any(), anyString(), any());
        verify(testCaseRepository).saveAll(any());
    }

    @ParameterizedTest
    @ValueSource(strings = { "removed-date", "invalid-plan" })
    void persistRejectsFreshPlanPreconditionsWithoutInvalidatingBaseline(String change) {
        when(exercise.getDueDate()).thenReturn(ZonedDateTime.now().plusDays(1));
        ProgrammingExercise current = new ProgrammingExercise();
        current.setId(1L);
        current.setProgrammingLanguage(de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage.JAVA);
        current.setProjectType(de.tum.cit.aet.artemis.programming.domain.ProjectType.PLAIN_GRADLE);
        current.setProblemStatement("Instructor's updated instructions");
        when(programmingExerciseRepository.findByIdWithAuxiliaryRepositoriesElseThrow(1L)).thenAnswer(_ -> {
            try (var reader = Executors.newSingleThreadExecutor()) {
                assertThatThrownBy(() -> reader.submit(() -> liveSaves.claimReader(1L)).get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(ConflictException.class);
            }
            return current;
        });
        String plan = change.equals("invalid-plan") ? "{broken"
                : "{\"tests\":[{\"name\":\"behaviourTest\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"AFTER_DUE_DATE\"}]}";
        AtomicBoolean baselineInvalidated = new AtomicBoolean();

        assertThatThrownBy(() -> service.persist(exercise, user,
                outcomeWithPlan(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "generated statement", plan), null, null, "fresh-plan",
                GenerationMode.GENERATE, () -> true, () -> baselineInvalidated.set(true))).isInstanceOf(RuntimeException.class);

        assertThat(baselineInvalidated).isFalse();
        assertThat(current.getProblemStatement()).isEqualTo("Instructor's updated instructions");
        assertThat(current.getDueDate()).isNull();
        Mockito.verifyNoInteractions(gitService, repositoryService, testCaseRepository, continuousIntegrationTriggerService, exerciseVersionService,
                programmingExerciseTaskService);
        verify(programmingExerciseRepository, never()).updateProblemStatementAndTitleIfUnchanged(anyLong(), any(), any(), any(), any());
        String token = liveSaves.claimReader(1L);
        liveSaves.releaseReader(1L, token);
    }

    @Test
    void persist_rejectsHiddenPlanWithoutADueDateBeforeAnyWrite() throws Exception {
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        ProgrammingExerciseTestCase behaviour = new ProgrammingExerciseTestCase().testName("behaviourTest").weight(1.0).visibility(Visibility.ALWAYS).active(true);
        when(testCaseRepository.findByExerciseId(1L)).thenReturn(Set.of(behaviour));
        String plan = "{\"tests\":[{\"name\":\"behaviourTest\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"AFTER_DUE_DATE\"}]}";

        assertThatThrownBy(() -> service.persist(exercise, user, outcomeWithPlan(Map.of("Template.cpp", "t"), Map.of("Solution.cpp", "s"), Map.of("Test.cpp", "x"), "", plan)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("has no due date");

        assertThat(behaviour.getWeight()).isEqualTo(1.0);
        assertThat(behaviour.getVisibility()).isEqualTo(Visibility.ALWAYS);
        verify(programmingExerciseCreationScheduleService, never()).scheduleOperations(anyLong());
        Mockito.verifyNoInteractions(gitService, repositoryService, continuousIntegrationTriggerService, exerciseVersionService, programmingExerciseTaskService);
        verify(programmingExerciseRepository, never()).updateProblemStatementAndTitleIfUnchanged(anyLong(), any(), any(), any(), any());
    }

    @Test
    void persist_ignoresTheScaffoldTestsThatGenerationReplaced() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        ProgrammingExerciseTestCase generated = new ProgrammingExerciseTestCase().testName("verifiedTest").weight(1.0).visibility(Visibility.ALWAYS).active(true);
        // Artemis deactivates a test case that stops appearing in a build rather than deleting its row, so an exercise
        // created from the default scaffold still carries the scaffold's tests after generation replaced them. They
        // describe tests the verified build does not contain, and failing finalization over them strands a run that
        // verified perfectly.
        ProgrammingExerciseTestCase scaffold = new ProgrammingExerciseTestCase().testName("testBubbleSort").weight(1.0).visibility(Visibility.ALWAYS).active(false);
        when(testCaseRepository.findByExerciseId(1L)).thenReturn(Set.of(generated, scaffold));
        String plan = "{\"tests\":[{\"name\":\"verifiedTest\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";

        service.persist(exercise, user, outcomeWithPlan(Map.of("Template.cpp", "t"), Map.of("Solution.cpp", "s"), Map.of("Test.cpp", "x"), "", plan));

        // Finalization completes: the plan's weight tier is applied to the test the verified build produced.
        assertThat(generated.getWeight()).isEqualTo(3.0);
        // The inactive row is left exactly as it was; it is history, not part of the grading contract.
        assertThat(scaffold.getWeight()).isEqualTo(1.0);
    }

    @Test
    void persist_failsFinalizationWhenSynchronizedTestsDoNotMatchTheVerifiedPlan() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        ProgrammingExerciseTestCase renamed = new ProgrammingExerciseTestCase().testName("renamedTest").weight(1.0).visibility(Visibility.ALWAYS).active(true);
        when(testCaseRepository.findByExerciseId(1L)).thenReturn(Set.of(renamed));
        String plan = "{\"tests\":[{\"name\":\"verifiedTest\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";

        assertThatThrownBy(() -> service.persist(exercise, user, outcomeWithPlan(Map.of("Template.cpp", "t"), Map.of("Solution.cpp", "s"), Map.of("Test.cpp", "x"), "", plan)))
                .isInstanceOf(GenerationIncompleteException.class).hasMessageContaining("Missing saved tests: [verifiedTest]")
                .hasMessageContaining("unplanned saved tests: [renamedTest]");

        assertThat(renamed.getWeight()).isEqualTo(1.0);
        verify(testCaseRepository, never()).saveAll(any());
    }

    @Test
    void persist_sameCountReSync_returnsAsSoonAsTheBuildResultLands_insteadOfSpinning() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));

        GenerationPersistenceService promptService = newService(Duration.ofSeconds(10));

        ProgrammingExerciseTestCase buildGate = new ProgrammingExerciseTestCase().testName("GBS-Tester-1.36.CompileSort").weight(1.0).active(true);
        ProgrammingExerciseTestCase behaviour = new ProgrammingExerciseTestCase().testName("sort-test.push_then_pop").weight(1.0).active(true);
        when(testCaseRepository.findByExerciseId(1L)).thenReturn(Set.of(buildGate, behaviour));
        AtomicInteger matchingResultPolls = new AtomicInteger();
        when(programmingSubmissionService.existsNewerSuccessfulTestResultForParticipationAndCommitHash(anyLong(), eq("hash-tests"), any()))
                .thenAnswer(invocation -> matchingResultPolls.incrementAndGet() >= 2);

        promptService.persist(exercise, user, outcomeWith(Map.of("Template.cpp", "t"), Map.of("Solution.cpp", "s"), Map.of("Test.cpp", "x"), ""));

        assertThat(buildGate.getWeight()).as("the name alone does not change grading").isEqualTo(1.0);
        // The service is built with a ten-second sync timeout, so spinning it out would take far more than these four polls.
        verify(programmingSubmissionService, atMost(4)).existsNewerSuccessfulTestResultForParticipationAndCommitHash(anyLong(), eq("hash-tests"), any());
    }

    @Test
    void persist_buildResultNeverLands_failsAtTheDeadlineInsteadOfAcceptingPotentiallyWrongGrading() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));

        Duration timeout = Duration.ofMillis(500);
        GenerationPersistenceService boundedService = newService(timeout);

        AtomicInteger matchingResultPolls = new AtomicInteger();
        when(programmingSubmissionService.existsNewerSuccessfulTestResultForParticipationAndCommitHash(anyLong(), eq("hash-tests"), any())).thenAnswer(invocation -> {
            matchingResultPolls.incrementAndGet();
            return false;
        });
        when(testCaseRepository.findByExerciseId(1L)).thenReturn(Set.of());

        long startNanos = System.nanoTime();
        assertThatThrownBy(() -> boundedService.persist(exercise, user, outcomeWith(Map.of("Template.cpp", "t"), Map.of("Solution.cpp", "s"), Map.of("Test.cpp", "x"), "")))
                .isInstanceOf(GenerationIncompleteException.class).hasMessageContaining("Timed out waiting for the tests-build result");
        Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);

        assertThat(elapsed).as("terminated at the bounded deadline, did not hang").isLessThan(Duration.ofSeconds(5));
        assertThat(matchingResultPolls.get()).as("kept polling for the matching TEST build result until the deadline").isGreaterThan(1);
    }

    @Test
    void persist_removesOrphanedCanonicalTestSources_soPersistedTreeMirrorsTheSandbox() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));

        Map<String, FileType> trackedTestFiles = Map.of("test/de/test/StringsTest.java", FileType.FILE, "test/de/test/SortingExampleBehaviorTest.java", FileType.FILE,
                "test/de/test/test.json", FileType.FILE, "test/de/test/OldClassTest.java", FileType.FILE, "pom.xml", FileType.FILE, "test", FileType.FOLDER);
        when(repositoryService.getFiles(any())).thenReturn(Map.of(), Map.of(), trackedTestFiles);

        Map<String, String> producedTests = Map.of("test/de/test/StringsTest.java", "...", "test/de/test/test.json", "[]", "pom.xml", "<project/>");
        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), producedTests, "");

        service.persist(exercise, user, outcome);

        verify(repositoryService).deleteFile(repository, "test/de/test/SortingExampleBehaviorTest.java");
        verify(repositoryService).deleteFile(repository, "test/de/test/OldClassTest.java");
        verify(repositoryService, never()).deleteFile(repository, "pom.xml");
        verify(repositoryService, never()).deleteFile(repository, "test/de/test/test.json");
    }

    @Test
    void persist_whenOrphanDeleteFails_abortsInsteadOfCommittingUnverifiedOverlay() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        Map<String, FileType> trackedTemplateFiles = Map.of("src/de/test/Generated.java", FileType.FILE, "src/de/test/Stale.java", FileType.FILE);
        when(repositoryService.getFiles(any())).thenReturn(trackedTemplateFiles);
        Mockito.doThrow(new java.io.IOException("locked")).when(repositoryService).deleteFile(repository, "src/de/test/Stale.java");

        GenerationOutcome outcome = outcomeWith(Map.of("src/de/test/Generated.java", "class Generated {}"), Map.of(), Map.of(), "");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class).hasMessageContaining("orphaned");

        verify(repositoryService, never()).commitChanges(any(), any());
        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(any(), any());
    }

    @Test
    void persist_preservesScaffoldedBinary_neverDeletedAsOrphanNorRewritten(@org.junit.jupiter.api.io.TempDir java.nio.file.Path workingTree) throws Exception {
        java.nio.file.Path wrapperDir = workingTree.resolve("gradle/wrapper");
        byte[] wrapperBytes = { 0x50, 0x4B, 0x03, 0x04, 0, 1, 2, (byte) 0xFF, (byte) 0x89 };
        org.apache.commons.io.FileUtils.writeByteArrayToFile(wrapperDir.resolve("gradle-wrapper.jar").toFile(), wrapperBytes);
        Path runScript = workingTree.resolve("run.sh");
        FileUtils.writeStringToFile(runScript.toFile(), "#!/bin/sh\necho old\n", StandardCharsets.UTF_8);
        assertThat(runScript.toFile().setExecutable(true, false)).isTrue();

        stubSuccessfulCheckoutAndCommits();
        when(repository.getLocalPath()).thenReturn(workingTree);
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));

        Map<String, FileType> trackedTemplateFiles = Map.of("src/de/test/BankAccount.java", FileType.FILE, "gradle/wrapper/gradle-wrapper.jar", FileType.FILE, "run.sh",
                FileType.FILE);
        when(repositoryService.getFiles(any())).thenReturn(trackedTemplateFiles, Map.of(), Map.of());
        when(gitService.getFileByName(eq(repository), anyString()))
                .thenAnswer(invocation -> java.nio.file.Files.exists(workingTree.resolve(invocation.getArgument(1, String.class)))
                        ? Optional.of(mock(de.tum.cit.aet.artemis.programming.domain.File.class))
                        : Optional.empty());
        doAnswer(invocation -> {
            java.nio.file.Files.deleteIfExists(workingTree.resolve(invocation.getArgument(1, String.class)));
            return null;
        }).when(repositoryService).deleteFile(eq(repository), anyString());
        doAnswer(invocation -> {
            Path target = workingTree.resolve(invocation.getArgument(1, String.class));
            java.nio.file.Files.createDirectories(target.getParent());
            try (InputStream content = invocation.getArgument(2)) {
                FileUtils.copyInputStreamToFile(content, target.toFile());
            }
            return null;
        }).when(repositoryService).createFile(eq(repository), anyString(), any());

        Map<String, String> producedTemplate = Map.of("src/de/test/BankAccount.java", "class BankAccount {}", "run.sh", "#!/bin/sh\necho generated\n");
        GenerationOutcome outcome = outcomeWith(producedTemplate, Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "");

        service.persist(exercise, user, outcome);

        verify(repositoryService, never()).deleteFile(repository, "gradle/wrapper/gradle-wrapper.jar");
        verify(repositoryService, never()).createFile(eq(repository), eq("gradle/wrapper/gradle-wrapper.jar"), any());
        assertThat(java.nio.file.Files.readAllBytes(wrapperDir.resolve("gradle-wrapper.jar"))).as("scaffolded wrapper jar is byte-identical").containsExactly(wrapperBytes);
        assertThat(java.nio.file.Files.isExecutable(runScript)).isTrue();
        verify(repositoryService).createFile(eq(repository), eq("src/de/test/BankAccount.java"), any());
    }

    @Test
    void persistencePreservesBinaryPathsFromTheActualFrozenOutcome(@TempDir Path workingTree) throws Exception {
        byte[] bytes = new byte[] { 0, 1, 2, 3 };
        Path binaryPath = workingTree.resolve("src/main/resources/fixture.bin");
        FileUtils.writeByteArrayToFile(binaryPath.toFile(), bytes);
        var binary = new WorkspaceFile("solution/src/main/resources/fixture.bin", bytes, false);
        var source = new WorkspaceFile("solution/src/Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8), false);
        var candidate = new WorkspaceSnapshot(List.of(binary, source));
        var seed = new GenerationSeedService.Seed(new WorkspaceSnapshot(List.of(binary)), Map.of(), new GradingContext(false, Set.of(), Set.of()),
                GenerationGrading.Snapshot.EMPTY);
        var output = new GenerationOutput(candidate, new VerificationResult(true, true, true, 1, List.of()), candidate.sha256(), SpecFidelityReport.empty(), "CONVERGED", null,
                GenerationOutput.AccountingState.INCOMPLETE, "default");
        GenerationOutcome outcome = ReflectionTestUtils.invokeMethod(GenerationOutcome.class, "received", output, seed, false);
        stubSuccessfulCheckoutAndCommits();
        when(gitService.getLocalHeadHash(repository)).thenReturn("pre-solution");
        when(gitService.commitStagedChanges(any(), anyString(), any())).thenReturn("hash-solution");
        when(repository.getLocalPath()).thenReturn(workingTree);
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        when(repositoryService.getFiles(repository)).thenReturn(Map.of("src/Main.java", FileType.FILE, "src/main/resources/fixture.bin", FileType.FILE));

        service.persist(exercise, user, outcome);

        verify(repositoryService, never()).deleteFile(repository, "src/main/resources/fixture.bin");
        verify(repositoryService, never()).createFile(eq(repository), eq("src/main/resources/fixture.bin"), any());
        assertThat(FileUtils.readFileToByteArray(binaryPath.toFile())).containsExactly(bytes);
        verify(repositoryService).createFile(eq(repository), eq("src/Main.java"), any());
    }

    @Test
    void generateDeletesStaleBinaryFromTheClearedSourceRoot(@org.junit.jupiter.api.io.TempDir Path workingTree) throws Exception {
        byte[] oldBytes = { 0, 1, 2, 3 };
        byte[] wrapperBytes = { 0, 4, 5, 6 };
        Path staleBinary = workingTree.resolve("src/main/resources/old-solution.bin");
        Path wrapperPath = workingTree.resolve("gradle/wrapper/gradle-wrapper.jar");
        FileUtils.writeByteArrayToFile(staleBinary.toFile(), oldBytes);
        FileUtils.writeByteArrayToFile(wrapperPath.toFile(), wrapperBytes);
        var oldFile = new WorkspaceFile("solution/src/main/resources/old-solution.bin", oldBytes, false);
        var wrapper = new WorkspaceFile("solution/gradle/wrapper/gradle-wrapper.jar", wrapperBytes, false);
        var seed = new GenerationSeedService.Seed(new WorkspaceSnapshot(List.of(oldFile, wrapper)).forMode(de.tum.cit.aet.artemis.hyperion.protocol.ExerciseBrief.Mode.GENERATE),
                Map.of(), new GradingContext(false, Set.of(), Set.of()), GenerationGrading.Snapshot.EMPTY);
        var source = new WorkspaceFile("solution/src/Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8), false);
        var candidate = new WorkspaceSnapshot(List.of(wrapper, source));
        var output = new GenerationOutput(candidate, new VerificationResult(true, true, true, 1, List.of()), candidate.sha256(), SpecFidelityReport.empty(), "CONVERGED", null,
                GenerationOutput.AccountingState.INCOMPLETE, "default");
        GenerationOutcome outcome = ReflectionTestUtils.invokeMethod(GenerationOutcome.class, "received", output, seed, false);
        stubSuccessfulCheckoutAndCommits();
        when(gitService.getLocalHeadHash(repository)).thenReturn("pre-solution");
        when(gitService.commitStagedChanges(any(), anyString(), any())).thenReturn("hash-solution");
        when(repository.getLocalPath()).thenReturn(workingTree);
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        when(repositoryService.getFiles(repository)).thenReturn(Map.of("src/main/resources/old-solution.bin", FileType.FILE, "gradle/wrapper/gradle-wrapper.jar", FileType.FILE));

        service.persist(exercise, user, outcome);

        assertThat(outcome.candidatePaths(RepositoryType.SOLUTION)).containsExactlyInAnyOrder("src/Main.java", "gradle/wrapper/gradle-wrapper.jar");
        verify(repositoryService).deleteFile(repository, "src/main/resources/old-solution.bin");
        verify(repositoryService, never()).deleteFile(repository, "gradle/wrapper/gradle-wrapper.jar");
        assertThat(FileUtils.readFileToByteArray(wrapperPath.toFile())).containsExactly(wrapperBytes);
    }

    @Test
    void persist_deletesOrphanedHarnessNamedFilesOutsideTheTestsRepository() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        when(repositoryService.getFiles(any())).thenReturn(Map.of("pom.xml", FileType.FILE), Map.of("package.json", FileType.FILE), Map.of());

        service.persist(exercise, user,
                outcomeWith(Map.of("src/de/test/Template.java", "t"), Map.of("src/de/test/Solution.java", "s"), Map.of("test/de/test/SolutionTest.java", "x"), ""));

        verify(repositoryService).deleteFile(repository, "pom.xml");
        verify(repositoryService).deleteFile(repository, "package.json");
    }

    @Test
    void persist_keepsARepositoryFileNamedProblemStatementDistinctFromExerciseMetadata() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        when(repositoryService.getFiles(repository)).thenReturn(Map.of("problem-statement.md", FileType.FILE));
        when(gitService.getLocalHeadHash(repository)).thenReturn("pre-tests");
        when(gitService.commitStagedChanges(any(), anyString(), any())).thenReturn("hash-tests");
        exerciseProblemStatement.set("old statement");

        service.persist(exercise, user, outcomeWith(Map.of(), Map.of(), Map.of("problem-statement.md", "stale duplicate", "Test.java", "x"), "new statement"));

        verify(repositoryService).createFile(eq(repository), eq("problem-statement.md"), any());
        verify(programmingExerciseRepository).updateProblemStatementAndTitleIfUnchanged(1L, "new statement", null, "old statement", null);
    }

    @Test
    void persist_problemStatementUnchanged_doesNotRewriteIt() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "same statement");
        exerciseProblemStatement.set("same statement");

        service.persist(exercise, user, outcome);

        verify(programmingExerciseRepository, never()).updateProblemStatementAndTitleIfUnchanged(anyLong(), any(), any(), any(), any());
    }

    @Test
    void resyncAfterRevert_refusesToRestoreMetadataWhenItChangedAfterTheRevertStarted() {
        ProgrammingExercise currentExercise = new ProgrammingExercise();
        currentExercise.setProblemStatement("manual edit");
        currentExercise.setTitle("Adapted Title");
        when(programmingExerciseRepository.findById(1L)).thenReturn(Optional.of(currentExercise));

        boolean result = service.resyncAfterRevertWithSignal(exercise, user, null, "old statement", "Old Title", "adapted statement", "Adapted Title", Map.of(),
                GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY, () -> true);

        assertThat(result).isFalse();
        verify(programmingExerciseRepository, never()).updateProblemStatementAndTitleIfUnchanged(anyLong(), any(), any(), any(), any());
        verify(programmingExerciseTaskService, never()).updateTasksFromProblemStatement(any());
        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(any(), any());
    }

    @Test
    void resyncAfterRevert_usesExactCurrentMetadataForNormalizedSafeRestore() {
        ProgrammingExercise currentExercise = new ProgrammingExercise();
        currentExercise.setProblemStatement("adapted statement\r\n");
        currentExercise.setTitle("Adapted Title ");
        when(programmingExerciseRepository.findById(1L)).thenReturn(Optional.of(currentExercise));
        when(programmingExerciseRepository.updateProblemStatementAndTitleIfUnchanged(1L, "old statement", "Old Title", "adapted statement\r\n", "Adapted Title")).thenReturn(1);

        boolean result = service.resyncAfterRevertWithSignal(exercise, user, null, "old statement", "Old Title", "adapted statement\n", "Adapted Title", Map.of(),
                GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY, () -> true);

        assertThat(result).isTrue();
        verify(programmingExerciseRepository).updateProblemStatementAndTitleIfUnchanged(1L, "old statement", "Old Title", "adapted statement\r\n", "Adapted Title");
        verify(programmingExerciseTaskService).updateTasksFromProblemStatement(exercise);
        verify(exerciseVersionService).createExerciseVersionOrThrow(exercise, user);
    }

    @Test
    void resyncAfterRevert_recordsCallerCapturedBranchHeadsInTheVersion() {
        ProgrammingExercise currentExercise = new ProgrammingExercise();
        currentExercise.setProblemStatement("adapted statement");
        currentExercise.setTitle("Adapted Title");
        when(programmingExerciseRepository.findById(1L)).thenReturn(Optional.of(currentExercise));
        when(programmingExerciseRepository.updateProblemStatementAndTitleIfUnchanged(1L, "old statement", "Old Title", "adapted statement", "Adapted Title")).thenReturn(1);
        Map<RepositoryType, String> revertedHeads = Map.of(RepositoryType.TEMPLATE, "release-template", RepositoryType.SOLUTION, "release-solution", RepositoryType.TESTS,
                "release-tests");

        boolean result = service.resyncAfterRevertWithSignal(exercise, user, null, "old statement", "Old Title", "adapted statement", "Adapted Title", revertedHeads,
                GenerationGrading.Snapshot.EMPTY, GenerationGrading.Snapshot.EMPTY, () -> true);

        assertThat(result).isTrue();
        verify(exerciseVersionService).createExerciseVersionOrThrow(exercise, user, revertedHeads);
    }

    @Test
    void canRestoreProblemStatementAndTitle_refusesPersistedManualMetadataEdit() {
        ProgrammingExercise currentExercise = new ProgrammingExercise();
        currentExercise.setProblemStatement("manual edit");
        currentExercise.setTitle("Adapted Title");
        when(programmingExerciseRepository.findById(1L)).thenReturn(Optional.of(currentExercise));

        boolean result = service.canRestoreProblemStatementAndTitle(exercise, "old statement", "Old Title", "adapted statement", "Adapted Title");

        assertThat(result).isFalse();
    }

    @Test
    void canRestoreProblemStatementAndTitle_allowsOnlyNormalizedPersistedMetadataDifference() {
        ProgrammingExercise currentExercise = new ProgrammingExercise();
        currentExercise.setProblemStatement("adapted statement\r\n");
        currentExercise.setTitle("Adapted Title ");
        when(programmingExerciseRepository.findById(1L)).thenReturn(Optional.of(currentExercise));

        boolean result = service.canRestoreProblemStatementAndTitle(exercise, "old statement", "Old Title", "adapted statement\n", "Adapted Title");

        assertThat(result).isTrue();
    }

    @Test
    void canRestoreProblemStatementAndTitle_refusesMissingExerciseRow() {
        when(programmingExerciseRepository.findById(1L)).thenReturn(Optional.empty());

        boolean result = service.canRestoreProblemStatementAndTitle(exercise, "old statement", "Old Title", "adapted statement", "Adapted Title");

        assertThat(result).isFalse();
    }

    @Test
    void canRestoreProblemStatementAndTitle_refusesMixedExpectedAndTargetMetadataState() {
        ProgrammingExercise currentExercise = new ProgrammingExercise();
        currentExercise.setProblemStatement("adapted statement");
        currentExercise.setTitle("Old Title");
        when(programmingExerciseRepository.findById(1L)).thenReturn(Optional.of(currentExercise));

        boolean result = service.canRestoreProblemStatementAndTitle(exercise, "old statement", "Old Title", "adapted statement", "Adapted Title");

        assertThat(result).isFalse();
    }

    @Test
    void persistExcludesRepositoryCopiesUntilFailedSaveCompensationFinishes() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        var templateHead = new AtomicReference<>("pre-template");
        var solutionHead = new AtomicReference<>("pre-solution");
        var copied = new AtomicInteger();
        var rejectedCopies = new AtomicInteger();
        when(gitService.getLastCommitHash(templateUri, "main")).thenAnswer(_ -> templateHead.get());
        when(gitService.getLastCommitHash(solutionUri, "main")).thenAnswer(_ -> solutionHead.get());
        when(gitService.getLastCommitHash(testsUri, "main")).thenReturn("pre-tests");
        try (var reader = Executors.newSingleThreadExecutor()) {
            Callable<Map<String, String>> copyRepositories = () -> {
                String token = liveSaves.claimReader(1L);
                try {
                    copied.incrementAndGet();
                    return Map.of("template", templateHead.get(), "solution", solutionHead.get());
                }
                finally {
                    liveSaves.releaseReader(1L, token);
                }
            };
            Runnable assertCopyRejected = () -> {
                var attempt = reader.submit(copyRepositories);
                assertThatThrownBy(() -> attempt.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(ConflictException.class);
                assertThat(copied).hasValue(0);
                rejectedCopies.incrementAndGet();
            };
            doAnswer(_ -> {
                templateHead.set("hash-template");
                assertCopyRejected.run();
                return null;
            }).when(gitService).pushCommitWithLease(repository, "hash-template", "main", "pre-template");
            doThrow(new org.eclipse.jgit.api.errors.NoHeadException("solution push failed")).when(gitService).pushCommitWithLease(repository, "hash-solution", "main",
                    "pre-solution");
            doAnswer(_ -> {
                assertThat(templateHead).hasValue("hash-template");
                assertCopyRejected.run();
                templateHead.set("pre-template");
                return null;
            }).when(gitService).resetToCommitAndForcePush(repository, "pre-template", "hash-template", "main");

            var outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of(), "");
            assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOfSatisfying(GenerationIncompleteException.class,
                    failure -> assertThat(failure.liveExerciseChanged()).isFalse());

            assertThat(rejectedCopies).hasValue(2);
            assertThat(liveSaves.getSlotInfo(1L)).isEmpty();
            assertThat(reader.submit(copyRepositories).get(5, TimeUnit.SECONDS)).containsExactlyInAnyOrderEntriesOf(Map.of("template", "pre-template", "solution", "pre-solution"));
            assertThat(copied).hasValue(1);
            verify(gitService).resetToCommitAndForcePush(repository, "pre-template", "hash-template", "main");
        }
    }

    @Test
    void persist_propagatesMidSequenceCommitFailure_andDoesNotCreateVersion() throws Exception {
        Repository repository = mock(Repository.class);
        stubRepositoryWorkingTree(repository);
        when(gitService.getOrCheckoutRepositoryOnBranch(any(LocalVCRepositoryUri.class), any(Path.class), eq("main"))).thenReturn(repository);
        when(gitService.getFileByName(any(), any())).thenReturn(Optional.empty());
        when(repositoryService.getFiles(any())).thenReturn(Map.of());
        when(gitService.getLocalHeadHash(repository)).thenReturn("template-pre", "solution-pre", "solution-post");
        when(gitService.commitStagedChanges(any(), anyString(), any())).thenReturn("template-post", "solution-post");
        Mockito.doNothing().doThrow(new org.eclipse.jgit.api.errors.NoHeadException("boom")).when(gitService).pushCommitWithLease(any(), anyString(), anyString(), anyString());
        when(gitService.getLastCommitHash(solutionUri, "main")).thenReturn("solution-pre");

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class).hasMessageContaining("Failed to commit");
        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(any(), any());
        verify(gitService).resetToOriginHead(repository);
    }

    @Test
    void persist_revertsCommitWhenPushSucceededButCommitCallReportedFailure() throws Exception {
        Repository repository = mock(Repository.class);
        stubRepositoryWorkingTree(repository);
        when(gitService.getOrCheckoutRepositoryOnBranch(any(LocalVCRepositoryUri.class), any(Path.class), eq("main"))).thenReturn(repository);
        when(gitService.getFileByName(any(), any())).thenReturn(Optional.empty());
        when(repositoryService.getFiles(any())).thenReturn(Map.of());
        when(gitService.getLocalHeadHash(repository)).thenReturn("template-before", "template-after");
        when(gitService.commitStagedChanges(any(), anyString(), any())).thenReturn("template-after");
        when(gitService.getLastCommitHash(templateUri, "main")).thenReturn("template-after");
        Mockito.doThrow(new org.eclipse.jgit.api.errors.NoHeadException("push result was lost")).when(gitService).pushCommitWithLease(any(), anyString(), anyString(), anyString());

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class);
        verify(gitService).resetToCommitAndForcePush(repository, "template-before", "template-after", "main");
        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(any(), any());
    }

    @Test
    void persist_surfacesManualReviewWhenRemoteAdvancedAfterAmbiguousCommitFailure() throws Exception {
        Repository repository = mock(Repository.class);
        stubRepositoryWorkingTree(repository);
        when(gitService.getOrCheckoutRepositoryOnBranch(any(LocalVCRepositoryUri.class), any(Path.class), eq("main"))).thenReturn(repository);
        when(gitService.getFileByName(any(), any())).thenReturn(Optional.empty());
        when(repositoryService.getFiles(any())).thenReturn(Map.of());
        when(gitService.getLocalHeadHash(repository)).thenReturn("template-before", "template-after");
        when(gitService.commitStagedChanges(any(), anyString(), any())).thenReturn("template-after");
        when(gitService.getLastCommitHash(templateUri, "main")).thenReturn("manual-after");
        Mockito.doThrow(new org.eclipse.jgit.api.errors.NoHeadException("push result was lost")).when(gitService).pushCommitWithLease(any(), anyString(), anyString(), anyString());

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOfSatisfying(GenerationIncompleteException.class, thrown -> {
            assertThat(thrown).hasMessageContaining("requires manual review");
            // The local commit landed but the remote branch could not be confirmed at its pre-persist state, so the live exercise is reported as changed and the best-known
            // (unconfirmed) commit hash is surfaced rather than an empty commit map.
            assertThat(thrown.liveExerciseChanged()).isTrue();
            assertThat(thrown.savedRepositoryCommits()).containsExactly(Map.entry(RepositoryType.TEMPLATE, "template-after"));
        });
        verify(gitService, never()).resetToCommitAndForcePush(any(), any(), any(), any());
    }

    @Test
    void persist_compensatesAlreadyCommittedReposInReverseOrder_whenLaterRepositoryFails() throws Exception {
        Repository repository = mock(Repository.class);
        stubRepositoryWorkingTree(repository);
        when(gitService.getOrCheckoutRepositoryOnBranch(any(LocalVCRepositoryUri.class), any(Path.class), eq("main"))).thenReturn(repository);
        when(gitService.getFileByName(any(), any())).thenReturn(Optional.empty());
        when(repositoryService.getFiles(any())).thenReturn(Map.of());
        when(gitService.getLocalHeadHash(repository)).thenReturn("tmpl-pre", "sol-pre", "tests-pre", "tests-post");
        when(gitService.commitStagedChanges(any(), anyString(), any())).thenReturn("tmpl-post", "sol-post", "tests-post");
        when(gitService.getLastCommitHash(templateUri, "main")).thenReturn("tmpl-post");
        when(gitService.getLastCommitHash(solutionUri, "main")).thenReturn("sol-post");
        when(gitService.getLastCommitHash(testsUri, "main")).thenReturn("tests-pre");
        Mockito.doNothing().doNothing().doThrow(new org.eclipse.jgit.api.errors.NoHeadException("tests boom")).when(gitService).pushCommitWithLease(any(), anyString(), anyString(),
                anyString());

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class);

        InOrder order = Mockito.inOrder(gitService);
        order.verify(gitService).resetToCommitAndForcePush(repository, "sol-pre", "sol-post", "main");
        order.verify(gitService).resetToCommitAndForcePush(repository, "tmpl-pre", "tmpl-post", "main");
        verify(gitService, never()).resetToCommitAndForcePush(any(), eq("tests-pre"), any(), any());
        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(any(), any());
    }

    @Test
    void persist_compensatesOnExerciseRepositoryBranch() throws Exception {
        String exerciseBranch = "release";
        ProgrammingExerciseBuildConfig buildConfig = mock(ProgrammingExerciseBuildConfig.class);
        when(buildConfig.getBranch()).thenReturn(exerciseBranch);
        when(buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(exercise.getId())).thenReturn(buildConfig);
        Repository repository = mock(Repository.class);
        stubRepositoryWorkingTree(repository);
        when(gitService.getOrCheckoutRepositoryOnBranch(any(LocalVCRepositoryUri.class), any(Path.class), eq(exerciseBranch))).thenReturn(repository);
        when(gitService.getFileByName(any(), any())).thenReturn(Optional.empty());
        when(repositoryService.getFiles(any())).thenReturn(Map.of());
        when(gitService.getLocalHeadHash(repository)).thenReturn("template-pre", "solution-pre", "solution-post");
        when(gitService.commitStagedChanges(any(), anyString(), any())).thenReturn("template-post", "solution-post");
        when(gitService.getLastCommitHash(solutionUri, exerciseBranch)).thenReturn("solution-pre");
        when(gitService.getLastCommitHash(templateUri, exerciseBranch)).thenReturn("template-post");
        Mockito.doNothing().doThrow(new org.eclipse.jgit.api.errors.NoHeadException("boom")).when(gitService).pushCommitWithLease(any(), anyString(), anyString(), anyString());

        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of(), "");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class);
        verify(gitService).resetToCommitAndForcePush(repository, "template-pre", "template-post", exerciseBranch);
    }

    @Test
    void persist_whenProducedFilesHaveNoRepository_failsInsteadOfSilentlyDroppingThem() {
        when(exercise.getRepositoryURI(RepositoryType.TEMPLATE)).thenReturn(null);
        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of(), Map.of(), "");

        assertThatThrownBy(() -> service.persist(exercise, user, outcome)).isInstanceOf(GenerationIncompleteException.class)
                .hasMessageContaining("exercise repository is unavailable");

        verify(exerciseVersionService, never()).createExerciseVersionOrThrow(any(), any());
    }

    @Test
    void persist_writesVerifiedSourceBytesWithoutPostVerificationNormalization() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        String dirty = "public class X {\n    // verified bytes are committed unchanged\n    String message() { return \"size must be non‑negative\"; }\n}\n";

        service.persist(exercise, user, outcomeWith(Map.of("Template.java", "t"), Map.of("X.java", dirty), Map.of("Test.java", "x"), ""));

        ArgumentCaptor<InputStream> captor = ArgumentCaptor.forClass(InputStream.class);
        verify(repositoryService, atLeastOnce()).createFile(any(), eq("X.java"), captor.capture());
        String written = new String(captor.getValue().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(written).isEqualTo(dirty);
    }

    @ParameterizedTest
    @ValueSource(strings = { "# X", "# Stack<T>", "# **Roman Numerals**", "# Invalid: title", "No heading" })
    void persist_invalidGeneratedTitle_preservesBriefDerivedTitle(String statement) throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        exerciseProblemStatement.set("");
        exerciseTitle.set("Generic Stack");
        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), statement);

        service.persist(exercise, user, outcome);

        verify(programmingExerciseRepository).updateProblemStatementAndTitleIfUnchanged(1L, statement, "Generic Stack", "", "Generic Stack");
        verify(exercise, never()).setTitle(any());
    }

    @Test
    void persist_fromScratchGeneration_reconcilesTitleFromGeneratedH1() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));

        exerciseProblemStatement.set("");
        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "# Roman Numerals\n\nConvert 1..3999.");

        service.persist(exercise, user, outcome);

        verify(programmingExerciseRepository).updateProblemStatementAndTitleIfUnchanged(1L, "# Roman Numerals\n\nConvert 1..3999.", "Roman Numerals", "", null);
        verify(exercise).setTitle("Roman Numerals");
    }

    @Test
    void persist_adaptGeneration_keepsTheInstructorTitle_neverReconcilesFromH1() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));

        exerciseProblemStatement.set("# Old Title\n\nold body");
        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "# Brand New Heading\n\nnew body");

        service.persist(exercise, user, outcome);

        verify(exercise, never()).setTitle(any());
        verify(programmingExerciseRepository).updateProblemStatementAndTitleIfUnchanged(1L, "# Brand New Heading\n\nnew body", null, "# Old Title\n\nold body", null);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void replacesTheCopiedTitleOnlyOnANewPythonVariant(boolean inPlace) throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(exercise.getProgrammingLanguage()).thenReturn(ProgrammingLanguage.PYTHON);
        when(exercise.getProjectType()).thenReturn(null);
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        exerciseProblemStatement.set("# Bus fares");
        exerciseTitle.set("Bus fares variant");
        GenerationOutcome outcome = outcomeWith(Map.of("fare.py", "starter"), Map.of("fare.py", "solution"), Map.of("behavior/test_exercise.py", "tests"), "# Bicycle rental");

        when(outcome.isStructuredRevision()).thenReturn(inPlace);
        service.persist(exercise, user, outcome, "# Bus fares", "Bus fares variant", "job-1", GenerationMode.ADAPT, () -> true);

        verify(programmingExerciseRepository).updateProblemStatementAndTitleIfUnchanged(1L, "# Bicycle rental", inPlace ? "Bus fares variant" : "Bicycle rental", "# Bus fares",
                "Bus fares variant");
    }

    @Test
    void persist_adaptWithBlankProblemStatementStillKeepsTheInstructorTitle() throws Exception {
        stubSuccessfulCheckoutAndCommits();
        when(participationService.retrieveSolutionParticipation(exercise)).thenReturn(mock(ProgrammingExerciseParticipation.class));
        exerciseProblemStatement.set("");
        exerciseTitle.set("Instructor title");
        GenerationOutcome outcome = outcomeWith(Map.of("Template.java", "t"), Map.of("Solution.java", "s"), Map.of("Test.java", "x"), "# Generated heading\n\nnew body");

        service.persist(exercise, user, outcome, "", "Instructor title", "job-1", GenerationMode.ADAPT, () -> true);

        verify(programmingExerciseRepository).updateProblemStatementAndTitleIfUnchanged(1L, "# Generated heading\n\nnew body", "Instructor title", "", "Instructor title");
        verify(exercise, never()).setTitle("Generated heading");
    }
}
