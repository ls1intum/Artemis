package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.exercise.web.ExerciseWebsocketTopics.EDITOR_SYNCHRONIZATION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.lang.reflect.RecordComponent;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.communication.util.ConversationUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseVersion;
import de.tum.cit.aet.artemis.exercise.domain.review.CommentThread;
import de.tum.cit.aet.artemis.exercise.domain.review.CommentThreadLocationType;
import de.tum.cit.aet.artemis.exercise.domain.review.ReviewThreadSyncAction;
import de.tum.cit.aet.artemis.exercise.dto.synchronization.ExerciseEditorSyncEventType;
import de.tum.cit.aet.artemis.exercise.dto.synchronization.ExerciseEditorSyncTarget;
import de.tum.cit.aet.artemis.exercise.dto.synchronization.ExerciseNewCommitAlertDTO;
import de.tum.cit.aet.artemis.exercise.dto.synchronization.ExerciseNewVersionAlertDTO;
import de.tum.cit.aet.artemis.exercise.dto.synchronization.ExerciseReviewThreadUpdateDTO;
import de.tum.cit.aet.artemis.exercise.dto.versioning.ExerciseSnapshotDTO;
import de.tum.cit.aet.artemis.exercise.dto.versioning.ProgrammingExerciseSnapshotDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseVersionTestRepository;
import de.tum.cit.aet.artemis.exercise.repository.review.CommentThreadRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseVersionUtilService;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.repository.FileUploadExerciseRepository;
import de.tum.cit.aet.artemis.fileupload.util.FileUploadExerciseUtilService;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.test_repository.ModelingExerciseTestRepository;
import de.tum.cit.aet.artemis.modeling.util.ModelingExerciseUtilService;
import de.tum.cit.aet.artemis.programming.AbstractProgrammingIntegrationLocalCILocalVCTestBase;
import de.tum.cit.aet.artemis.programming.domain.AuxiliaryRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPenaltyPolicy;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.SubmissionPolicyRepository;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.test_repository.QuizExerciseTestRepository;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseUtilService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.repository.TextExerciseRepository;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class ExerciseVersionServiceTest extends AbstractProgrammingIntegrationLocalCILocalVCTestBase {

    private static final String TEST_PREFIX = "exerciseversiontest";

    private static final Logger log = LoggerFactory.getLogger(ExerciseVersionServiceTest.class);

    @Autowired
    private ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository;

    @Autowired
    private ExerciseVersionTestRepository exerciseVersionRepository;

    @Autowired
    private JsonMapper objectMapper;

    @Autowired
    private CommentThreadRepository commentThreadRepository;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private QuizExerciseUtilService quizExerciseUtilService;

    @Autowired
    private ModelingExerciseUtilService modelingExerciseUtilService;

    @Autowired
    private FileUploadExerciseUtilService fileUploadExerciseUtilService;

    @Autowired
    private QuizExerciseTestRepository quizExerciseRepository;

    @Autowired
    private TextExerciseRepository textExerciseRepository;

    @Autowired
    private ModelingExerciseTestRepository modelingExerciseRepository;

    @Autowired
    private FileUploadExerciseRepository fileUploadExerciseRepository;

    @Autowired
    private SubmissionPolicyRepository submissionPolicyRepository;

    @Autowired
    private ExerciseVersionService exerciseVersionService;

    @Autowired
    private ExerciseVersionUtilService exerciseVersionUtilService;

    @Autowired
    private ChannelRepository channelRepository;

    @Autowired
    private ConversationUtilService conversationUtilService;

    @Override
    protected String getTestPrefix() {
        return TEST_PREFIX;
    }

    @AfterEach
    void tearDown() {
        exerciseVersionRepository.deleteAll();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void queuedCompleteSnapshotCannotReadRepositoryHeadsDuringSave() throws Exception {
        ProgrammingExercise exercise = createProgrammingExercise();
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "instructor1").orElseThrow();
        exerciseVersionService.createExerciseVersionSynchronously(exercise, author);
        exercise.setTitle(exercise.getTitle() + " updated");
        programmingExerciseRepository.saveAndFlush(exercise);
        Set<String> repositoryUris = Set.of(exercise.getTemplateParticipation().getRepositoryUri(), exercise.getSolutionParticipation().getRepositoryUri(),
                exercise.getTestRepositoryUri());
        var provider = org.mockito.Mockito.mock(de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider.class);
        org.mockito.Mockito
                .when(provider.<String, de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.GenerationLiveSaveService.LiveSaveSlot>getMap(
                        de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.GenerationLiveSaveService.MAP_NAME))
                .thenReturn(new de.tum.cit.aet.artemis.core.service.distributed.local.LocalMap<>());
        var liveSave = new de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.GenerationLiveSaveService(provider, true);
        var queued = new java.util.ArrayList<Runnable>();
        Object originalExecutor = org.springframework.test.util.ReflectionTestUtils.getField(exerciseVersionService, "exerciseVersionExecutor");
        Object originalApi = org.springframework.test.util.ReflectionTestUtils.getField(exerciseVersionService, "liveSaveApi");
        org.springframework.test.util.ReflectionTestUtils.setField(exerciseVersionService, "exerciseVersionExecutor", (java.util.concurrent.Executor) queued::add);
        org.springframework.test.util.ReflectionTestUtils.setField(exerciseVersionService, "liveSaveApi",
                java.util.Optional.of(new de.tum.cit.aet.artemis.hyperion.api.HyperionExerciseMutationApi(liveSave)));
        var saving = new java.util.concurrent.CountDownLatch(1);
        var finishSave = new java.util.concurrent.CountDownLatch(1);
        try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            exerciseVersionService.createExerciseVersion(exercise, author);
            assertThat(queued).hasSize(1);
            long versionsBefore = exerciseVersionRepository.findAllByExerciseId(exercise.getId()).size();
            long headReadsBefore = org.mockito.Mockito.mockingDetails(gitServiceSpy).getInvocations().stream().filter(
                    invocation -> invocation.getMethod().getName().equals("getLastCommitHash") && repositoryUris.contains(String.valueOf((Object) invocation.getArgument(0))))
                    .count();
            var save = executor.submit(() -> {
                String token = liveSave.claim(exercise.getId());
                try {
                    saving.countDown();
                    assertThat(finishSave.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                }
                finally {
                    liveSave.release(exercise.getId(), token);
                }
                return null;
            });
            try {
                assertThat(saving.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                queued.removeFirst().run();
                assertThat(exerciseVersionRepository.findAllByExerciseId(exercise.getId())).hasSize((int) versionsBefore);
                assertThat(org.mockito.Mockito.mockingDetails(gitServiceSpy).getInvocations().stream().filter(
                        invocation -> invocation.getMethod().getName().equals("getLastCommitHash") && repositoryUris.contains(String.valueOf((Object) invocation.getArgument(0))))
                        .count()).isEqualTo(headReadsBefore);
            }
            finally {
                finishSave.countDown();
            }
            save.get(10, java.util.concurrent.TimeUnit.SECONDS);
            exerciseVersionService.createExerciseVersion(exercise, author);
            assertThat(queued).hasSize(1);
            queued.removeFirst().run();
            assertThat(exerciseVersionRepository.findAllByExerciseId(exercise.getId())).hasSize((int) versionsBefore + 1);
            assertThat(org.mockito.Mockito.mockingDetails(gitServiceSpy).getInvocations().stream().filter(
                    invocation -> invocation.getMethod().getName().equals("getLastCommitHash") && repositoryUris.contains(String.valueOf((Object) invocation.getArgument(0))))
                    .count()).isGreaterThan(headReadsBefore);
            assertThat(exerciseVersionRepository.findTopByExerciseIdOrderByCreatedDateDesc(exercise.getId()).orElseThrow().getExerciseSnapshot().programmingData()).isNotNull();
        }
        finally {
            org.springframework.test.util.ReflectionTestUtils.setField(exerciseVersionService, "exerciseVersionExecutor", originalExecutor);
            org.springframework.test.util.ReflectionTestUtils.setField(exerciseVersionService, "liveSaveApi", originalApi);
        }
    }

    @ParameterizedTest
    @EnumSource(ExerciseType.class)
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateExerciseVersionOnCreate(ExerciseType exerciseType) {
        Exercise exercise = createExerciseByType(exerciseType);
        exerciseVersionService.createExerciseVersion(exercise);
        exerciseVersionUtilService.verifyExerciseVersionCreated(exercise.getId(), TEST_PREFIX + "instructor1", exerciseType);
    }

    @ParameterizedTest
    @EnumSource(ExerciseType.class)
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateExerciseVersionOrThrow_returnsTheCreatedVersionId(ExerciseType exerciseType) {
        Exercise exercise = createExerciseByType(exerciseType);
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "instructor1").orElseThrow();

        Long returnedVersionId = exerciseVersionService.createExerciseVersionOrThrow(exercise, author);

        ExerciseVersion persistedVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(exercise.getId(), TEST_PREFIX + "instructor1", exerciseType);
        assertThat(returnedVersionId).isNotNull().isEqualTo(persistedVersion.getId());
    }

    @ParameterizedTest
    @EnumSource(ExerciseType.class)
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateExerciseVersionOrThrow_returnsNullWhenSnapshotIsUnchanged(ExerciseType exerciseType) {
        Exercise exercise = createExerciseByType(exerciseType);
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "instructor1").orElseThrow();
        Long firstVersionId = exerciseVersionService.createExerciseVersionOrThrow(exercise, author);
        assertThat(firstVersionId).isNotNull();

        Long secondVersionId = exerciseVersionService.createExerciseVersionOrThrow(exercise, author);

        assertThat(secondVersionId).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createExerciseVersionSynchronouslyUsesExactCallerCapturedCommitIds() {
        ProgrammingExercise exercise = createProgrammingExercise();
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "instructor1").orElseThrow();
        String exactTemplateCommit = "a".repeat(40);
        String exactSolutionCommit = "b".repeat(40);
        String exactTestsCommit = "c".repeat(40);

        exerciseVersionService.createExerciseVersionOrThrow(exercise, author,
                Map.of(RepositoryType.TEMPLATE, exactTemplateCommit, RepositoryType.SOLUTION, exactSolutionCommit, RepositoryType.TESTS, exactTestsCommit));

        ProgrammingExerciseSnapshotDTO snapshot = exerciseVersionRepository.findTopByExerciseIdOrderByCreatedDateDesc(exercise.getId()).orElseThrow().getExerciseSnapshot()
                .programmingData();
        assertThat(snapshot.templateParticipation().commitId()).isEqualTo(exactTemplateCommit);
        assertThat(snapshot.solutionParticipation().commitId()).isEqualTo(exactSolutionCommit);
        assertThat(snapshot.testsCommitId()).isEqualTo(exactTestsCommit);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createExerciseVersionOfCommitOrThrowRecordsThePushedCommit() {
        ProgrammingExercise exercise = createProgrammingExercise();
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "instructor1").orElseThrow();
        String pushedTestsCommit = "d".repeat(40);

        Long versionId = exerciseVersionService.createExerciseVersionOfCommitOrThrow(exercise, author, RepositoryType.TESTS, null, pushedTestsCommit);

        assertThat(versionId).isNotNull();
        assertThat(exerciseVersionRepository.findById(versionId).orElseThrow().getExerciseSnapshot().programmingData().testsCommitId()).isEqualTo(pushedTestsCommit);
        // An unchanged snapshot counts as success.
        assertThat(exerciseVersionService.createExerciseVersionOfCommitOrThrow(exercise, author, RepositoryType.TESTS, null, pushedTestsCommit)).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createExerciseVersionOfCommitOrThrowPropagatesAFailedCapture() {
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "instructor1").orElseThrow();
        ProgrammingExercise missing = new ProgrammingExercise();
        missing.setId(Long.MAX_VALUE);

        // The log-only variant swallows the failure, the push variant reports it.
        exerciseVersionService.createExerciseVersionSynchronously(missing, author, RepositoryType.TESTS, null, "e".repeat(40));
        assertThatExceptionOfType(IllegalStateException.class)
                .isThrownBy(() -> exerciseVersionService.createExerciseVersionOfCommitOrThrow(missing, author, RepositoryType.TESTS, null, "e".repeat(40)));
        assertThat(exerciseVersionRepository.findAllByExerciseId(Long.MAX_VALUE)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(ExerciseType.class)
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateExerciseVersionOnUpdate(ExerciseType exerciseType) throws Exception {
        Exercise exercise = createExerciseByType(exerciseType);
        exerciseVersionService.createExerciseVersion(exercise);
        ExerciseVersion previousVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(exercise.getId(), TEST_PREFIX + "instructor1", exerciseType);

        ExerciseVersionUtilService.updateExercise(exercise);
        Exercise updatedExercise = updateExerciseByType(exercise);
        saveExerciseByType(updatedExercise);
        exerciseVersionService.createExerciseVersion(updatedExercise);

        var versions = exerciseVersionRepository.findAllByExerciseId(updatedExercise.getId());
        assertThat(versions).hasSizeGreaterThan(1);

        ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(exercise.getId(), TEST_PREFIX + "instructor1", exerciseType);
        assertThat(newVersion.getId()).isNotEqualTo(previousVersion.getId());

        ExerciseSnapshotDTO snapshot = newVersion.getExerciseSnapshot();
        assertThat(snapshot).isNotNull();

        Exercise fetchedExercise = fetchExerciseForComparison(exercise);
        ExerciseSnapshotDTO expectedSnapshot = ExerciseSnapshotDTO.of(fetchedExercise,
                programmingExerciseBuildConfigRepository.findByProgrammingExerciseId(fetchedExercise.getId()).orElse(null),
                ExerciseVersionCommitHashResolver.resolveForExercise(fetchedExercise, gitService));
        // Compare via JSON strings to avoid null vs empty list mismatches from @JsonInclude(NON_EMPTY) round-trip
        assertThat(objectMapper.writeValueAsString(snapshot)).isEqualTo(objectMapper.writeValueAsString(expectedSnapshot));
        assertThat(objectMapper.writeValueAsString(snapshot)).isNotEqualTo(objectMapper.writeValueAsString(previousVersion.getExerciseSnapshot()));
    }

    @ParameterizedTest
    @EnumSource(value = ExerciseType.class, names = "QUIZ", mode = EnumSource.Mode.EXCLUDE)
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateExerciseVersionOnInvalidUpdate(ExerciseType exerciseType) throws Exception {
        Exercise exercise = createExerciseByType(exerciseType);
        exerciseVersionService.createExerciseVersion(exercise);
        ExerciseVersion previousVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(exercise.getId(), TEST_PREFIX + "instructor1", exerciseType);

        // save again to db without changing versionable data
        Course newCourse = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        exercise.setCourse(newCourse);
        saveExerciseByType(exercise);
        exerciseVersionService.createExerciseVersion(exercise);

        var versions = exerciseVersionRepository.findAllByExerciseId(exercise.getId());
        assertThat(versions).isNotEmpty();

        ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(exercise.getId(), TEST_PREFIX + "instructor1", exerciseType);
        assertThat(newVersion.getId()).isEqualTo(previousVersion.getId());

        ExerciseSnapshotDTO snapshot = newVersion.getExerciseSnapshot();
        assertThat(snapshot).isNotNull();

        Exercise fetchedExercise = fetchExerciseForComparison(exercise);
        ExerciseSnapshotDTO expectedSnapshot = ExerciseSnapshotDTO.of(fetchedExercise,
                programmingExerciseBuildConfigRepository.findByProgrammingExerciseId(fetchedExercise.getId()).orElse(null),
                ExerciseVersionCommitHashResolver.resolveForExercise(fetchedExercise, gitService));
        // Compare via JSON strings to avoid null vs empty list mismatches from @JsonInclude(NON_EMPTY) round-trip
        assertThat(objectMapper.writeValueAsString(snapshot)).isEqualTo(objectMapper.writeValueAsString(expectedSnapshot));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateExerciseVersionOnNullExercise() {
        var previousCount = exerciseVersionRepository.count();
        exerciseVersionService.createExerciseVersion(null);
        var afterCount = exerciseVersionRepository.count();
        assertThat(afterCount).isEqualTo(previousCount);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateExerciseVersionOnNullExerciseId() {
        Exercise exercise = createExerciseByType(ExerciseType.TEXT);
        exercise.setId(null);
        var previousCount = exerciseVersionRepository.count();
        exerciseVersionService.createExerciseVersion(exercise);
        var afterCount = exerciseVersionRepository.count();
        assertThat(afterCount).isEqualTo(previousCount);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateExerciseVersionOnNullUser() {
        Exercise exercise = createExerciseByType(ExerciseType.TEXT);
        var previousCount = exerciseVersionRepository.count();
        exerciseVersionService.createExerciseVersion(exercise, null);
        var afterCount = exerciseVersionRepository.count();
        assertThat(afterCount).isEqualTo(previousCount);
    }

    /**
     * {@code findForVersioningById} was changed from a single {@code @EntityGraph} (which produced a Cartesian product of
     * the independent {@code @OneToMany} collections) to a base query plus one lean query per large collection, merged in
     * Java. This test guards that refactor: it asserts every collection that versioning relies on is fully loaded, using
     * ground-truth counts from the setup helpers (not another {@code findForVersioningById} call), so a collection that the
     * multi-query fetch failed to load or merge would fail here rather than silently drop data from the version snapshot.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testFindForVersioningByIdLoadsAllIndependentCollections() {
        // Set up a programming exercise with the independent collections that previously formed the Cartesian product:
        // test cases, tasks (each linked to its test cases) and static code analysis categories.
        ProgrammingExercise exercise = programmingExerciseUtilService.addCourseWithOneProgrammingExerciseAndStaticCodeAnalysisCategories();
        var createdTestCases = programmingExerciseUtilService.addTestCasesToProgrammingExercise(exercise);
        // Reload so the in-memory exercise carries its test cases; addTasksToProgrammingExercise builds one task per test case.
        exercise = programmingExerciseRepository.findForVersioningById(exercise.getId()).orElseThrow();
        programmingExerciseUtilService.addTasksToProgrammingExercise(exercise);

        ProgrammingExercise fetched = programmingExerciseRepository.findForVersioningById(exercise.getId()).orElseThrow();

        // Each independent collection is fully loaded; the counts are ground truth from the setup, so a short/dropped
        // collection fails here.
        assertThat(fetched.getTestCases()).hasSize(createdTestCases.size());
        assertThat(fetched.getTasks()).hasSize(createdTestCases.size());
        // tasks.testCases must be loaded too (the deepest part of the former Cartesian product): exactly one test case per task.
        assertThat(fetched.getTasks()).allSatisfy(task -> assertThat(task.getTestCases()).hasSize(1));
        assertThat(fetched.getTasks().stream().mapToLong(task -> task.getTestCases().size()).sum()).isEqualTo(createdTestCases.size());
        // The static code analysis categories created by the helper are loaded as well.
        assertThat(fetched.getStaticCodeAnalysisCategories()).isNotEmpty();
        // A to-one association from the base query is present, confirming the base query still loads its own attribute paths.
        assertThat(programmingExerciseUtilService.buildConfigOf(fetched)).isNotNull();
    }

    private Exercise createExerciseByType(ExerciseType exerciseType) {
        return switch (exerciseType) {
            case TEXT -> createTextExercise();
            case PROGRAMMING -> createProgrammingExercise();
            case QUIZ -> createQuizExercise();
            case MODELING -> createModelingExercise();
            case FILE_UPLOAD -> createFileUploadExercise();
        };
    }

    private TextExercise createTextExercise() {
        Course course = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Text", TEST_PREFIX);
        return (TextExercise) course.getExercises().iterator().next();
    }

    private ProgrammingExercise createProgrammingExercise() {

        ProgrammingExercise newProgrammingExercise = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndStaticCodeAnalysisCategories(TEST_PREFIX);
        newProgrammingExercise = programmingExerciseRepository.findForVersioningById(newProgrammingExercise.getId()).orElseThrow();
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(newProgrammingExercise);

        var penaltyPolicy = new SubmissionPenaltyPolicy();
        penaltyPolicy.setSubmissionLimit(7);
        penaltyPolicy.setExceedingPenalty(1.2);
        penaltyPolicy.setActive(true);
        penaltyPolicy.setProgrammingExercise(newProgrammingExercise);
        penaltyPolicy = submissionPolicyRepository.saveAndFlush(penaltyPolicy);
        newProgrammingExercise.setSubmissionPolicy(penaltyPolicy);
        programmingExerciseRepository.saveAndFlush(newProgrammingExercise);

        try {
            newProgrammingExercise = programmingExerciseRepository.findForVersioningById(newProgrammingExercise.getId()).orElseThrow();

            newProgrammingExercise.setAuxiliaryRepositories(new LinkedHashSet<>());

            RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, newProgrammingExercise);
            templateProgrammingExerciseParticipationRepository.save(newProgrammingExercise.getTemplateParticipation());
            solutionProgrammingExerciseParticipationRepository.save(newProgrammingExercise.getSolutionParticipation());

            newProgrammingExercise.setProjectType(ProjectType.PLAIN_GRADLE);
            programmingExerciseRepository.saveAndFlush(newProgrammingExercise);

        }
        catch (Exception e) {
            log.error("Failed to create programming exercise", e);
        }

        // Check that the repository folders were created in the file system for all
        // base repositories.
        localVCLocalCITestService.verifyRepositoryFoldersExist(newProgrammingExercise, localVCBasePath);

        newProgrammingExercise = programmingExerciseRepository.findForVersioningById(newProgrammingExercise.getId()).orElseThrow();
        return newProgrammingExercise;
    }

    private ModelingExercise createModelingExercise() {
        Course course = modelingExerciseUtilService.addEnrolledCourseWithOneModelingExercise("ClassDiagram", TEST_PREFIX);
        // Create a modeling exercise
        Exercise exercise = course.getExercises().iterator().next();
        return modelingExerciseRepository.findForVersioningById(exercise.getId()).orElseThrow();
    }

    private QuizExercise createQuizExercise() {
        Course course = quizExerciseUtilService.addEnrolledCourseWithOneQuizExercise("Title", TEST_PREFIX);
        quizExerciseRepository.flush();
        return (QuizExercise) course.getExercises().iterator().next();
    }

    private FileUploadExercise createFileUploadExercise() {
        Course course = fileUploadExerciseUtilService.addEnrolledCourseWithFileUploadExercise(TEST_PREFIX);
        fileUploadExerciseRepository.flush();
        return (FileUploadExercise) course.getExercises().iterator().next();
    }

    private Exercise fetchExerciseForComparison(Exercise exercise) {
        Exercise fetched = switch (exercise) {
            case ProgrammingExercise pExercise -> programmingExerciseRepository.findForVersioningById(exercise.getId()).orElse(pExercise);
            case QuizExercise qExercise -> quizExerciseRepository.findForVersioningById(exercise.getId()).orElse(qExercise);
            case TextExercise tExercise -> textExerciseRepository.findForVersioningById(exercise.getId()).orElse(tExercise);
            case ModelingExercise mExercise -> modelingExerciseRepository.findForVersioningById(exercise.getId()).orElse(mExercise);
            case FileUploadExercise fExercise -> fileUploadExerciseRepository.findForVersioningById(exercise.getId()).orElse(fExercise);
            default -> exercise;
        };
        // like the versioning service, read the settings an exercise does not carry by itself
        exerciseUtilService.attachTeamAssignmentConfig(fetched);
        exerciseUtilService.attachPlagiarismDetectionConfig(fetched);
        var channel = channelRepository.findChannelByExerciseId(fetched.getId());
        if (channel != null) {
            fetched.setChannelName(channel.getName());
        }
        return fetched;
    }

    private void saveExerciseByType(Exercise exercise) {
        switch (exercise) {
            case TextExercise textExercise -> textExerciseRepository.saveAndFlush(textExercise);
            case ProgrammingExercise newProgrammingExercise -> programmingExerciseRepository.saveAndFlush(newProgrammingExercise);
            case QuizExercise quizExercise -> quizExerciseRepository.saveAndFlush(quizExercise);
            case ModelingExercise modelingExercise -> modelingExerciseRepository.saveAndFlush(modelingExercise);
            case FileUploadExercise fileUploadExercise -> fileUploadExerciseRepository.saveAndFlush(fileUploadExercise);
            default -> throw new IllegalArgumentException("Unsupported exercise type");
        }
    }

    private Exercise updateExerciseByType(Exercise exercise) {
        return switch (exercise) {
            case TextExercise textExercise:
                textExercise.setExampleSolution("Updated example solution");
                yield textExercise;
            case ProgrammingExercise newProgrammingExercise:
                ProgrammingExerciseFactory.populateUnreleasedProgrammingExercise(newProgrammingExercise, exercise.getShortName(), "Updated Title", true, ProgrammingLanguage.SWIFT);
                yield newProgrammingExercise;
            case QuizExercise quizExercise:
                // emptyOutQuizExercise prepares a quiz for an import request and clears its course on the way. This
                // test saves the entity instead of posting it, so the course is put back: an exercise row belongs to a
                // course or to an exercise group, never to neither.
                Course quizCourse = quizExercise.getCourseViaExerciseGroupOrCourseMember();
                quizExerciseUtilService.emptyOutQuizExercise(quizExercise);
                quizExercise.setCourse(quizCourse);
                yield quizExercise;
            case ModelingExercise modelingExercise:
                modelingExercise.setExampleSolutionModel("Updated example solution");
                modelingExercise.setExampleSolutionExplanation("Updated example explanation");
                modelingExercise.setDiagramType(DiagramType.CommunicationDiagram);
                yield modelingExercise;
            case FileUploadExercise fileUploadExercise:
                fileUploadExercise.setExampleSolution("Updated example solution");
                fileUploadExercise.setFilePattern("Updated file pattern");
                yield fileUploadExercise;
            default:
                throw new IllegalArgumentException("Unsupported exercise type");
        };
    }

    /**
     * Ensures no synchronization messages are sent for the initial version.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testNoSynchronizationBroadcastWhenNoPreviousVersion() {
        ProgrammingExercise exercise = createProgrammingExercise();
        reset(websocketMessagingService);

        exerciseVersionService.createExerciseVersion(exercise);

        // No synchronization should be broadcast for the initial version
        verify(websocketMessagingService, never()).sendMessage(eq(EDITOR_SYNCHRONIZATION.at(exercise.getId())), any());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSynchronizationBroadcastForEveryChangedAuxiliaryRepository() throws Exception {
        ProgrammingExercise exercise = createProgrammingExercise();
        String repositoryBaseUrl = exercise.getTestRepositoryUri().substring(0, exercise.getTestRepositoryUri().lastIndexOf('/') + 1);
        AuxiliaryRepository firstRepository = createAuxiliaryRepository(exercise, "auxiliary-one",
                repositoryBaseUrl + exercise.getProjectKey().toLowerCase(java.util.Locale.ROOT) + "-auxiliary-one.git");
        AuxiliaryRepository secondRepository = createAuxiliaryRepository(exercise, "auxiliary-two",
                repositoryBaseUrl + exercise.getProjectKey().toLowerCase(java.util.Locale.ROOT) + "-auxiliary-two.git");
        exercise.setAuxiliaryRepositories(new LinkedHashSet<>(List.of(firstRepository, secondRepository)));
        programmingExerciseRepository.saveAndFlush(exercise);
        exercise = programmingExerciseRepository.findForVersioningById(exercise.getId()).orElseThrow();
        Long firstRepositoryId = exercise.getAuxiliaryRepositories().stream().filter(repo -> repo.getName().equals("auxiliary-one")).findFirst().orElseThrow().getId();
        Long secondRepositoryId = exercise.getAuxiliaryRepositories().stream().filter(repo -> repo.getName().equals("auxiliary-two")).findFirst().orElseThrow().getId();

        doReturn("first-old").when(gitServiceSpy).getLastCommitHash(argThat(uri -> uri.toString().endsWith("-auxiliary-one.git")));
        doReturn("second-old").when(gitServiceSpy).getLastCommitHash(argThat(uri -> uri.toString().endsWith("-auxiliary-two.git")));
        exerciseVersionService.createExerciseVersion(exercise);
        reset(websocketMessagingService);

        doReturn("first-new").when(gitServiceSpy).getLastCommitHash(argThat(uri -> uri.toString().endsWith("-auxiliary-one.git")));
        doReturn("second-new").when(gitServiceSpy).getLastCommitHash(argThat(uri -> uri.toString().endsWith("-auxiliary-two.git")));
        exercise = programmingExerciseRepository.findForVersioningById(exercise.getId()).orElseThrow();
        exerciseVersionService.createExerciseVersion(exercise);

        var captor = ArgumentCaptor.forClass(Object.class);
        verify(websocketMessagingService, atLeast(2)).sendMessage(eq(EDITOR_SYNCHRONIZATION.at(exercise.getId())), captor.capture());
        assertThat(captor.getAllValues()).filteredOn(ExerciseNewCommitAlertDTO.class::isInstance).map(ExerciseNewCommitAlertDTO.class::cast)
                .filteredOn(payload -> payload.target() == ExerciseEditorSyncTarget.AUXILIARY_REPOSITORY).extracting(ExerciseNewCommitAlertDTO::auxiliaryRepositoryId)
                .containsExactlyInAnyOrder(firstRepositoryId, secondRepositoryId);
    }

    private AuxiliaryRepository createAuxiliaryRepository(ProgrammingExercise exercise, String name, String repositoryUri) {
        AuxiliaryRepository repository = new AuxiliaryRepository();
        repository.setExercise(exercise);
        repository.setName(name);
        repository.setDescription(name);
        repository.setCheckoutDirectory(name);
        repository.setRepositoryUri(repositoryUri);
        return repository;
    }

    /**
     * Ensures metadata alerts are broadcast when metadata changes without commit changes.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testMetadataSynchronizationBroadcastWhenNoCommitChanges() {
        ProgrammingExercise exercise = createProgrammingExercise();
        exerciseVersionService.createExerciseVersion(exercise);
        reset(websocketMessagingService);

        // Update without changing any repository commits
        exercise.setTitle("New Title");
        programmingExerciseRepository.saveAndFlush(exercise);
        exercise = programmingExerciseRepository.findForVersioningById(exercise.getId()).orElseThrow();

        exerciseVersionService.createExerciseVersion(exercise);

        // Metadata synchronization should be broadcast when no commits have changed
        var captor = ArgumentCaptor.forClass(ExerciseNewVersionAlertDTO.class);
        verify(websocketMessagingService, times(1)).sendMessage(eq(EDITOR_SYNCHRONIZATION.at(exercise.getId())), captor.capture());
        var payload = captor.getValue();
        assertThat(payload.exerciseVersionId()).isNotNull();
        assertThat(payload.eventType()).isEqualTo(ExerciseEditorSyncEventType.NEW_EXERCISE_VERSION_ALERT);
        assertThat(payload.target()).isEqualTo(ExerciseEditorSyncTarget.EXERCISE_METADATA);
        assertThat(payload.author()).isNotNull();
        assertThat(payload.changedFields()).contains("title");
    }

    /**
     * Ensures channel name changes are reported via metadata alerts.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testMetadataSynchronizationBroadcastWhenChannelNameChanges() {
        ProgrammingExercise exercise = createProgrammingExercise();
        exerciseVersionService.createExerciseVersion(exercise);
        reset(websocketMessagingService);

        var channel = channelRepository.findChannelByExerciseId(exercise.getId());
        if (channel == null) {
            channel = conversationUtilService.addChannelToExercise(exercise);
        }
        assertThat(channel).isNotNull();
        channel.setName("exercise-updated-channel");
        channelRepository.saveAndFlush(channel);

        exerciseVersionService.createExerciseVersion(exercise);

        var captor = ArgumentCaptor.forClass(ExerciseNewVersionAlertDTO.class);
        verify(websocketMessagingService, times(1)).sendMessage(eq(EDITOR_SYNCHRONIZATION.at(exercise.getId())), captor.capture());
        var payload = captor.getValue();
        assertThat(payload.changedFields()).contains("channelName");
    }

    /**
     * Ensures auxiliary repository metadata changes are reported via metadata alerts.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testMetadataSynchronizationBroadcastWhenAuxiliaryRepositoryMetadataChanges() {
        ProgrammingExercise exercise = createProgrammingExercise();
        exerciseVersionService.createExerciseVersion(exercise);
        reset(websocketMessagingService);

        exercise = programmingExerciseRepository.findForVersioningById(exercise.getId()).orElseThrow();
        programmingExerciseUtilService.addAuxiliaryRepositoryToExercise(exercise);
        exercise = programmingExerciseRepository.findForVersioningById(exercise.getId()).orElseThrow();
        programmingExerciseRepository.saveAndFlush(exercise);

        exercise = programmingExerciseRepository.findForVersioningById(exercise.getId()).orElseThrow();
        exerciseVersionService.createExerciseVersion(exercise);

        var captor = ArgumentCaptor.forClass(ExerciseNewVersionAlertDTO.class);
        verify(websocketMessagingService, times(1)).sendMessage(eq(EDITOR_SYNCHRONIZATION.at(exercise.getId())), captor.capture());
        var payload = captor.getValue();
        assertThat(payload.changedFields()).contains("programmingData.auxiliaryRepositories");
    }

    /**
     * Ensures review thread updates are synchronized when line references change after a new exercise version.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReviewThreadSynchronizationBroadcastWhenThreadLocationChanges() {
        ProgrammingExercise exercise = createProgrammingExercise();
        exercise.setProblemStatement("line-1\nline-2\nline-3\n");
        programmingExerciseRepository.saveAndFlush(exercise);

        exerciseVersionService.createExerciseVersion(exercise);

        CommentThread thread = new CommentThread();
        thread.setExercise(exercise);
        thread.setTargetType(CommentThreadLocationType.PROBLEM_STATEMENT);
        thread.setInitialLineNumber(2);
        thread.setLineNumber(2);
        thread.setOutdated(false);
        thread.setResolved(false);
        commentThreadRepository.saveAndFlush(thread);

        reset(websocketMessagingService);

        exercise.setProblemStatement("line-1\ninserted\nline-2\nline-3\n");
        programmingExerciseRepository.saveAndFlush(exercise);
        exercise = programmingExerciseRepository.findForVersioningById(exercise.getId()).orElseThrow();

        exerciseVersionService.createExerciseVersion(exercise);

        var captor = ArgumentCaptor.forClass(ExerciseReviewThreadUpdateDTO.class);
        verify(websocketMessagingService, times(1)).sendMessage(eq(EDITOR_SYNCHRONIZATION.at(exercise.getId())), captor.capture());
        var payload = captor.getValue();

        assertThat(payload.eventType()).isEqualTo(ExerciseEditorSyncEventType.REVIEW_THREAD_UPDATE);
        assertThat(payload.target()).isEqualTo(ExerciseEditorSyncTarget.REVIEW_COMMENTS);
        assertThat(payload.action()).isEqualTo(ReviewThreadSyncAction.THREAD_UPDATED);
        assertThat(payload.thread()).isNotNull();
        assertThat(payload.thread().id()).isEqualTo(thread.getId());
        assertThat(payload.thread().lineNumber()).isEqualTo(3);
        assertThat(payload.thread().outdated()).isFalse();
    }

    /**
     * Ensures that every field in {@link ExerciseSnapshotDTO} is either tracked by
     * {@code collectChangedFields} or explicitly excluded. If this test fails, a new
     * field was added to the snapshot DTO without updating the change detection logic.
     */
    @Test
    void testCollectChangedFieldsCoversAllExerciseSnapshotFields() {
        Set<String> allFields = Arrays.stream(ExerciseSnapshotDTO.class.getRecordComponents()).map(RecordComponent::getName).collect(Collectors.toSet());

        // Fields covered by addIfChanged calls in ExerciseVersionService.collectChangedFields
        Set<String> coveredFields = Set.of("variantGroupId", "title", "shortName", "channelName", "competencyLinks", "maxPoints", "bonusPoints", "assessmentType", "releaseDate",
                "startDate", "dueDate", "assessmentDueDate", "exampleSolutionPublicationDate", "difficulty", "mode", "allowComplaintsForAutomaticAssessments",
                "includedInOverallScore", "gradingInstructions", "categories", "teamAssignmentConfig", "presentationScoreEnabled", "secondCorrectionEnabled", "gradingCriteria",
                "plagiarismDetectionConfig");

        // Fields intentionally excluded from metadata sync change detection
        Set<String> excludedFields = Set.of("id", // structural identifier, not editable metadata
                "problemStatement", // synchronized via Yjs client-to-client, not metadata sync
                "programmingData", // delegated to collectProgrammingChanges
                "textData", // exercise-type-specific sync not yet implemented
                "modelingData", // exercise-type-specific sync not yet implemented
                "quizData", // exercise-type-specific sync not yet implemented
                "fileUploadData" // exercise-type-specific sync not yet implemented
        );

        Set<String> accountedFor = new java.util.HashSet<>(coveredFields);
        accountedFor.addAll(excludedFields);
        assertThat(accountedFor).as("Every ExerciseSnapshotDTO field must be either covered or explicitly excluded in collectChangedFields").isEqualTo(allFields);
    }

    /**
     * Ensures that every field in {@link ProgrammingExerciseSnapshotDTO} is either tracked by
     * {@code collectProgrammingChanges} or explicitly excluded.
     */
    @Test
    void testCollectProgrammingChangesCoversAllProgrammingSnapshotFields() {
        Set<String> allFields = Arrays.stream(ProgrammingExerciseSnapshotDTO.class.getRecordComponents()).map(RecordComponent::getName).collect(Collectors.toSet());

        // Fields covered by addIfChanged calls in ExerciseVersionService.collectProgrammingChanges
        Set<String> coveredFields = Set.of("allowOnlineEditor", "allowOfflineIde", "allowOnlineIde", "maxStaticCodeAnalysisPenalty", "showTestNamesToStudents",
                "auxiliaryRepositories", "buildAndTestStudentSubmissionsAfterDueDate", "releaseTestsWithExampleSolution", "buildConfig");

        // Fields intentionally excluded: not editable on the exercise edit page or handled separately
        Set<String> excludedFields = Set.of("testRepositoryUri", // not editable
                "staticCodeAnalysisEnabled", // not editable after creation
                "programmingLanguage", // not editable after creation
                "packageName", // not editable after creation
                "projectKey", // not editable
                "projectType", // not editable after creation
                "templateParticipation", // repository commit, handled by determineSynchronizationForActiveEditors
                "solutionParticipation", // repository commit, handled by determineSynchronizationForActiveEditors
                "testsCommitId", // repository commit, handled by determineSynchronizationForActiveEditors
                "testCases", // not editable via metadata sync
                "tasks", // not editable via metadata sync
                "staticCodeAnalysisCategories", // not editable via metadata sync
                "submissionPolicy" // not editable on the exercise edit page
        );

        Set<String> accountedFor = new java.util.HashSet<>(coveredFields);
        accountedFor.addAll(excludedFields);
        assertThat(accountedFor).as("Every ProgrammingExerciseSnapshotDTO field must be either covered or explicitly excluded in collectProgrammingChanges").isEqualTo(allFields);
    }

    /**
     * Guard for the Atlas auto-orchestration trigger filter: every top-level {@link ExerciseSnapshotDTO}
     * field must be explicitly classified as either competency-relevant (content-bearing, SHOULD
     * trigger) or irrelevant (administrative, must NOT trigger). If a new field is added to the
     * snapshot DTO without classifying it here the test fails, forcing a deliberate decision about
     * whether it should re-arm the orchestrator.
     * <p>
     * The competency-relevant top-level fields must equal the non-{@code programmingData.*} entries of
     * {@link ExerciseVersionService#COMPETENCY_RELEVANT_FIELDS}, so the allowlist stays the single
     * source of truth.
     */
    @Test
    void testCompetencyRelevantClassificationCoversAllExerciseSnapshotFields() {
        Set<String> allFields = Arrays.stream(ExerciseSnapshotDTO.class.getRecordComponents()).map(RecordComponent::getName).collect(Collectors.toSet());

        // Content-bearing fields that SHOULD trigger an orchestration run. textData / fileUploadData
        // qualify whole because ContentExtractionService extracts every field they carry.
        Set<String> competencyRelevant = Set.of("title", "shortName", "difficulty", "categories", "problemStatement", "textData", "fileUploadData");

        // Administrative / structural fields that must NOT trigger. competencyLinks is intentionally
        // here (not content-bearing): an orchestrator-driven link edit must not re-arm the pipeline.
        Set<String> competencyIrrelevant = Set.of("variantGroupId", "id", "channelName", "competencyLinks", "maxPoints", "bonusPoints", "assessmentType", "releaseDate",
                "startDate", "dueDate", "assessmentDueDate", "exampleSolutionPublicationDate", "mode", "allowComplaintsForAutomaticAssessments", "includedInOverallScore",
                "gradingInstructions", "teamAssignmentConfig", "presentationScoreEnabled", "secondCorrectionEnabled", "gradingCriteria", "plagiarismDetectionConfig",
                // classified per-field via the dotted allowlist entries: repo commits for programmingData,
                // the extracted components for modelingData / quizData.
                "programmingData", "modelingData", "quizData");

        Set<String> classified = new HashSet<>(competencyRelevant);
        classified.addAll(competencyIrrelevant);
        assertThat(classified).as("Every ExerciseSnapshotDTO field must be classified competency-relevant or irrelevant for the Atlas trigger filter").isEqualTo(allFields);

        // The relevant top-level fields must match the allowlist (minus the per-component dotted entries).
        Set<String> allowlistTopLevel = ExerciseVersionService.COMPETENCY_RELEVANT_FIELDS.stream().filter(field -> !field.contains(".")).collect(Collectors.toSet());
        assertThat(competencyRelevant).as("COMPETENCY_RELEVANT_FIELDS must be the single source of truth for content-bearing top-level fields").isEqualTo(allowlistTopLevel);

        // competencyLinks must be excluded from the allowlist (documented non-triggering decision).
        assertThat(ExerciseVersionService.COMPETENCY_RELEVANT_FIELDS).doesNotContain("competencyLinks");
    }

    /**
     * Ensures the changed-field set carried on {@link de.tum.cit.aet.artemis.exercise.domain.event.ExerciseVersionCreatedEvent}
     * includes the content-bearing fields the Atlas filter needs (problemStatement, title) and the
     * orchestrator-irrelevant administrative changes too (so consumers can filter), while a no-op
     * change yields an empty set.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCollectChangedFieldsForEventIncludesContentFields() {
        ProgrammingExercise exercise = createProgrammingExercise();
        exercise.setProblemStatement("Original problem statement");
        programmingExerciseRepository.saveAndFlush(exercise);
        exercise = programmingExerciseRepository.findForVersioningById(exercise.getId()).orElseThrow();
        ExerciseSnapshotDTO previousSnapshot = ExerciseSnapshotDTO.of(exercise, programmingExerciseBuildConfigRepository.findByProgrammingExerciseId(exercise.getId()).orElse(null),
                ExerciseVersionCommitHashResolver.resolveForExercise(exercise, gitService));

        exercise.setProblemStatement("Rewritten problem statement covering new content");
        exercise.setTitle("Updated Title");
        exercise.setDueDate(ZonedDateTime.now().plusDays(3));
        programmingExerciseRepository.saveAndFlush(exercise);
        exercise = programmingExerciseRepository.findForVersioningById(exercise.getId()).orElseThrow();
        ExerciseSnapshotDTO newSnapshot = ExerciseSnapshotDTO.of(exercise, programmingExerciseBuildConfigRepository.findByProgrammingExerciseId(exercise.getId()).orElse(null),
                ExerciseVersionCommitHashResolver.resolveForExercise(exercise, gitService));

        Set<String> changedFields = exerciseVersionService.collectChangedFieldsForEvent(newSnapshot, previousSnapshot);

        // Content-bearing fields are present and intersect the allowlist (so the orchestrator triggers).
        assertThat(changedFields).contains("problemStatement", "title", "dueDate");
        assertThat(Collections.disjoint(changedFields, ExerciseVersionService.COMPETENCY_RELEVANT_FIELDS)).isFalse();

        // No-op: identical snapshots yield an empty changed-field set (and never trigger the orchestrator).
        Set<String> noChange = exerciseVersionService.collectChangedFieldsForEvent(newSnapshot, newSnapshot);
        assertThat(noChange).isEmpty();
        assertThat(Collections.disjoint(noChange, ExerciseVersionService.COMPETENCY_RELEVANT_FIELDS)).isTrue();
    }

    /**
     * Non-trigger coverage for the type-specific fields {@code ContentExtractionService} does not
     * extract: the modeling example-solution model and the quiz delivery settings. Editing them cannot
     * change Atlas' orchestration input, so they must not consume the course's capped daily budget.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCollectChangedFieldsForEventDoesNotTriggerOnUnextractedTypeSpecificFields() {
        ModelingExercise modelingExercise = createModelingExercise();
        ExerciseSnapshotDTO previousModeling = ExerciseSnapshotDTO.of(fetchExerciseForComparison(modelingExercise), null, null);
        modelingExercise.setExampleSolutionModel("{\"updated\": \"model\"}");
        modelingExerciseRepository.saveAndFlush(modelingExercise);
        ExerciseSnapshotDTO newModeling = ExerciseSnapshotDTO.of(fetchExerciseForComparison(modelingExercise), null, null);

        assertThat(Collections.disjoint(exerciseVersionService.collectChangedFieldsForEvent(newModeling, previousModeling), ExerciseVersionService.COMPETENCY_RELEVANT_FIELDS))
                .as("example-solution model is not extracted, so it must not arm orchestration").isTrue();

        QuizExercise quizExercise = createQuizExercise();
        ExerciseSnapshotDTO previousQuiz = ExerciseSnapshotDTO.of(fetchExerciseForComparison(quizExercise), null, null);
        quizExercise.setDuration(quizExercise.getDuration() == null ? 600 : quizExercise.getDuration() + 600);
        quizExercise.setRandomizeQuestionOrder(!Boolean.TRUE.equals(quizExercise.isRandomizeQuestionOrder()));
        quizExerciseRepository.saveAndFlush(quizExercise);
        ExerciseSnapshotDTO newQuiz = ExerciseSnapshotDTO.of(fetchExerciseForComparison(quizExercise), null, null);

        assertThat(Collections.disjoint(exerciseVersionService.collectChangedFieldsForEvent(newQuiz, previousQuiz), ExerciseVersionService.COMPETENCY_RELEVANT_FIELDS))
                .as("quiz delivery settings are not extracted, so they must not arm orchestration").isTrue();
    }

}
