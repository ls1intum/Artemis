package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.communication.domain.DisplayPriority;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.domain.FeatureKind;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsageCollector;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparison;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.plagiarism.exception.ProgrammingLanguageNotSupportedForPlagiarismDetectionException;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismComparisonRepository;
import de.tum.cit.aet.artemis.plagiarism.service.ContinuousPlagiarismControlService;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismCaseService;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismDetectionService;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismPostService;
import de.tum.cit.aet.artemis.plagiarism.test_repository.PlagiarismCaseTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

class ContinuousPlagiarismControlServiceTest {

    private static final int SIMILARITY_THRESHOLD = 71;

    private static final int MINIMUM_SCORE = 12;

    private static final int MINIMUM_SIZE = 34;

    /** The settings of every exercise unless a test says otherwise: the control is on, the checks after the due date are off. */
    private static final PlagiarismDetectionConfigDTO CONFIG = new PlagiarismDetectionConfigDTO(null, true, false, 7, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE);

    private final ExerciseTestRepository exerciseRepository = mock();

    private final PlagiarismDetectionService plagiarismChecksService = mock();

    private final PlagiarismComparisonRepository plagiarismComparisonRepository = mock();

    private final PlagiarismCaseService plagiarismCaseService = mock();

    private final PlagiarismCaseTestRepository plagiarismCaseRepository = mock();

    private final PlagiarismPostService plagiarismPostService = mock();

    private final UserTestRepository userRepository = mock();

    private final PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository = mock();

    private final FeatureUsageCollector featureUsageCollector = mock();

    private final ContinuousPlagiarismControlService service = new ContinuousPlagiarismControlService(exerciseRepository, plagiarismDetectionConfigRepository,
            plagiarismChecksService, plagiarismComparisonRepository, plagiarismCaseService, plagiarismCaseRepository, plagiarismPostService, userRepository,
            Optional.of(featureUsageCollector), "https://artemis.example.org/");

    /**
     * The control only runs for a course that has an instructor to act on the findings, so every test that expects a
     * check to happen needs one. The test for the opposite case overrides this.
     */
    @BeforeEach
    void setUp() {
        when(userRepository.getInstructors(any())).thenReturn(Set.of(createUser(7L)));
        when(plagiarismDetectionConfigRepository.loadAllFor(any()))
                .thenAnswer(invocation -> invocation.<Collection<Long>>getArgument(0).stream().collect(Collectors.toMap(Function.identity(), exerciseId -> CONFIG)));
    }

    @Test
    void shouldExecuteChecks() throws IOException, ProgrammingLanguageNotSupportedForPlagiarismDetectionException {
        // given: text exercise with cpc enabled
        var textExercise = new TextExercise();
        textExercise.setCourse(new Course());
        textExercise.setId(101L);
        textExercise.setDueDate(null);

        // and: modeling exercise with cpc and post due date checks enabled
        var modelingExercise = new ModelingExercise();
        modelingExercise.setCourse(new Course());
        modelingExercise.setId(102L);
        modelingExercise.setDueDate(ZonedDateTime.now().minusDays(1));
        var modelingConfig = new PlagiarismDetectionConfigDTO(null, true, true, 7, 90, 0, 50);

        // and: programing exercise with cpc enabled
        var programmingExercise = new ProgrammingExercise();
        programmingExercise.setCourse(new Course());
        programmingExercise.setId(103L);
        programmingExercise.setDueDate(ZonedDateTime.now().plusDays(1));
        var programmingConfig = new PlagiarismDetectionConfigDTO(null, true, false, 7, 81, 22, 44);

        // and: every exercise with its own settings
        doReturn(Map.of(101L, CONFIG, 102L, modelingConfig, 103L, programmingConfig)).when(plagiarismDetectionConfigRepository).loadAllFor(any());

        // and: all exercises returned by query
        var exercises = Set.of(textExercise, modelingExercise, programmingExercise);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(exercises);

        // and: results of plagiarism checks
        var textPlagiarismResult = new PlagiarismResult();
        textPlagiarismResult.setComparisons(Set.of(createPlagiarismComparison(11, 1, 2)));
        when(plagiarismChecksService.checkTextExercise(textExercise, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE)).thenReturn(textPlagiarismResult);
        var programmingPlagiarismResult = new PlagiarismResult();
        when(plagiarismChecksService.checkProgrammingExercise(programmingExercise, 81, 22, 44)).thenReturn(programmingPlagiarismResult);

        // and: mocked behavior for plagiarism cases logic
        when(plagiarismCaseService.createOrAddToPlagiarismCaseForStudent(any(), any(), anyBoolean())).thenReturn(new PlagiarismCase(), new PlagiarismCase());

        // when
        service.executeChecks();

        // then
        verify(plagiarismChecksService).checkTextExercise(textExercise, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE);
        verify(plagiarismChecksService).checkProgrammingExercise(programmingExercise, 81, 22, 44);
    }

    @Test
    void shouldAddSubmissionsToPlagiarismCase() {
        // given: text exercise with cpc enabled
        var exercise = new TextExercise();
        exercise.setId(99L);
        exercise.setTitle("Exercise 1");
        var course = new Course();
        course.setId(42L);
        exercise.setCourse(course);
        var instructor = createUser(7L);
        when(userRepository.getInstructors(any())).thenReturn(Set.of(createUser(9L), instructor));

        var participationText1 = createStudentParticipation(1);
        var participationText2 = createStudentParticipation(2);
        var participationText3 = createStudentParticipation(3);
        var participations = Set.of(participationText1, participationText2, participationText3);
        exercise.setStudentParticipations(participations);

        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(exercise));

        // and: results of plagiarism checks
        var textPlagiarismResult = new PlagiarismResult();
        var plagiarismComparison = createPlagiarismComparison(12, 1, 2);
        textPlagiarismResult.setComparisons(Set.of(plagiarismComparison));
        when(plagiarismChecksService.checkTextExercise(exercise, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE)).thenReturn(textPlagiarismResult);

        // and: plagiarism cases created implicitly
        var plagiarismCaseA = createPlagiarismCase(exercise);
        when(plagiarismCaseService.createOrAddToPlagiarismCaseForStudent(plagiarismComparison, plagiarismComparison.getSubmissionA(), true)).thenReturn(plagiarismCaseA);
        var plagiarismCaseB = createPlagiarismCase(exercise);
        when(plagiarismCaseService.createOrAddToPlagiarismCaseForStudent(plagiarismComparison, plagiarismComparison.getSubmissionB(), true)).thenReturn(plagiarismCaseB);

        // when
        service.executeChecks();

        // then
        verify(plagiarismComparisonRepository).updatePlagiarismComparisonStatus(12L, PlagiarismStatus.CONFIRMED);
        verify(plagiarismCaseService).createOrAddToPlagiarismCaseForStudent(plagiarismComparison, plagiarismComparison.getSubmissionA(), true);
        verify(plagiarismCaseService).createOrAddToPlagiarismCaseForStudent(plagiarismComparison, plagiarismComparison.getSubmissionB(), true);
        // the control runs on a schedule, so the post is written in the name of the course instructor with the lowest id
        var posts = ArgumentCaptor.forClass(Post.class);
        verify(plagiarismPostService, times(2)).createContinuousPlagiarismControlPlagiarismCasePost(posts.capture());
        assertThat(posts.getAllValues()).hasSize(2).allSatisfy(post -> {
            assertThat(post.getAuthor()).as("the post has an author").isEqualTo(instructor);
            // the code of conduct is served from public/documents, a link to /content/documents answers 404, and the e-mail only keeps absolute links
            assertThat(post.getContent()).as("the post links the served code of conduct")
                    .contains("href=\"https://artemis.example.org/public/documents/student-code-of-conduct.pdf\"");
            assertThat(post.isVisibleForStudents()).as("the student can read the post").isTrue();
            assertThat(post.getDisplayPriority()).isEqualTo(DisplayPriority.NONE);
            assertThat(post.getCreationDate()).as("the post is dated now").isCloseTo(ZonedDateTime.now(), within(1, ChronoUnit.MINUTES));
        });
        assertThat(posts.getAllValues()).extracting(Post::getPlagiarismCase).containsExactlyInAnyOrder(plagiarismCaseA, plagiarismCaseB);
        verifyNoMoreInteractions(plagiarismComparisonRepository, plagiarismCaseService, plagiarismPostService);
    }

    @Test
    void shouldSkipTheCheckWhenTheCourseHasNoInstructor() {
        var exercise = new TextExercise();
        exercise.setId(99L);
        exercise.setTitle("Exercise 1");
        var course = new Course();
        course.setId(42L);
        exercise.setCourse(course);
        exercise.setStudentParticipations(Set.of(createStudentParticipation(1), createStudentParticipation(2)));
        when(userRepository.getInstructors(any())).thenReturn(Set.of());
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(exercise));

        service.executeChecks();

        // nobody could act on the findings, so the expensive check does not even start
        verifyNoInteractions(plagiarismChecksService, plagiarismComparisonRepository, plagiarismCaseService, plagiarismPostService);
    }

    @Test
    void shouldSkipTheCheckWhenTheExerciseHasNoCourse() {
        var exercise = new TextExercise();
        exercise.setId(99L);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(exercise));

        assertThatNoException().isThrownBy(service::executeChecks);

        verifyNoInteractions(userRepository, plagiarismChecksService, plagiarismComparisonRepository, plagiarismCaseService, plagiarismPostService);
    }

    @Test
    void shouldRemoveStalePlagiarismCase() {
        // given: text exercise with cpc enabled
        var exercise = new TextExercise();
        exercise.setId(99L);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(exercise));

        // and: results of plagiarism checks
        var textPlagiarismResult = new PlagiarismResult();
        textPlagiarismResult.setComparisons(Set.of());
        when(plagiarismChecksService.checkTextExercise(exercise, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE)).thenReturn(textPlagiarismResult);

        // and: stale plagiarism cases, one of them with a verdict
        var plagiarismCase = createPlagiarismCase(exercise);
        plagiarismCase.setId(1L);
        plagiarismCase.setPlagiarismSubmissions(Set.of());
        var plagiarismCaseWithVerdict = createPlagiarismCase(exercise);
        plagiarismCaseWithVerdict.setId(2L);
        plagiarismCaseWithVerdict.setPlagiarismSubmissions(Set.of());
        plagiarismCaseWithVerdict.setVerdict(PlagiarismVerdict.POINT_DEDUCTION);
        when(plagiarismCaseRepository.findAllCreatedByContinuousPlagiarismControlByExerciseIdWithPlagiarismSubmissions(99L))
                .thenReturn(List.of(plagiarismCase, plagiarismCaseWithVerdict));

        // when
        service.executeChecks();

        // then: only the case without a verdict is passed to the repository for a final check
        verify(plagiarismCaseRepository).deleteIfWithoutSubmissionsAndVerdict(1L);
        verify(plagiarismCaseRepository, times(0)).deleteIfWithoutSubmissionsAndVerdict(2L);
        verify(plagiarismCaseRepository, times(0)).delete(any());
        verifyNoMoreInteractions(plagiarismComparisonRepository, plagiarismCaseService, plagiarismPostService);
    }

    @Test
    void shouldNotExecuteChecksAfterDueDate() {
        // given: exercise with cpc enabled and post due data checks disabled
        var exercise = new TextExercise();
        exercise.setDueDate(ZonedDateTime.now().minusDays(1));
        exercise.setId(99L);
        doReturn(Map.of(99L, new PlagiarismDetectionConfigDTO(null, true, false, 7, 90, 0, 50))).when(plagiarismDetectionConfigRepository).loadAllFor(any());

        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(exercise));

        // when
        service.executeChecks();

        // then
        verifyNoInteractions(plagiarismChecksService, plagiarismComparisonRepository, plagiarismCaseService);
    }

    @Test
    void shouldDoNothingForFileUploadAndQuizExercises() {
        // given
        var fileUploadExercise = new FileUploadExercise();
        fileUploadExercise.setId(101L);
        var quizExercise = new QuizExercise();
        quizExercise.setId(102L);
        var exercises = Set.of(fileUploadExercise, quizExercise);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(exercises);

        // when
        service.executeChecks();

        // then
        verifyNoInteractions(plagiarismChecksService, plagiarismComparisonRepository, plagiarismCaseService);
    }

    @Test
    void preservesFindingsAndContinuesAfterAWorkerFailure() {
        var failedExercise = new TextExercise();
        failedExercise.setCourse(new Course());
        failedExercise.setId(123L);
        var nextExercise = new TextExercise();
        nextExercise.setCourse(new Course());
        nextExercise.setId(124L);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue())
                .thenReturn(new LinkedHashSet<>(List.of(failedExercise, nextExercise)));
        when(plagiarismChecksService.checkTextExercise(failedExercise, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE))
                .thenThrow(new InternalServerErrorException("JPlag is unavailable"));
        when(plagiarismChecksService.checkTextExercise(nextExercise, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE)).thenReturn(new PlagiarismResult());

        service.executeChecks();

        verify(plagiarismChecksService).checkTextExercise(nextExercise, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE);
        verify(plagiarismCaseRepository).findAllCreatedByContinuousPlagiarismControlByExerciseIdWithPlagiarismSubmissions(124L);
        verifyNoMoreInteractions(plagiarismCaseRepository);
        verifyNoInteractions(plagiarismCaseService, plagiarismComparisonRepository, plagiarismPostService);
    }

    @Test
    void shouldSilentAnyUnknownExceptionsThrown() {
        // given
        var textExercise = new TextExercise();
        textExercise.setCourse(new Course());
        textExercise.setId(101L);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(textExercise));
        when(plagiarismChecksService.checkTextExercise(textExercise, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE)).thenThrow(new IllegalStateException());

        // then
        assertThatNoException().isThrownBy(service::executeChecks);
        verifyNoInteractions(plagiarismCaseRepository, plagiarismCaseService, plagiarismComparisonRepository, plagiarismPostService);
    }

    /**
     * A silenced exception is still a failure of the feature. Recording it as a success would make the error rate of
     * continuous plagiarism control zero by construction, so a broken JPlag setup would appear on the admin page as
     * healthy usage - which is the opposite of what the error column is for.
     */
    @Test
    void shouldRecordASilencedFailureAsAFailedRun() {
        var textExercise = new TextExercise();
        textExercise.setCourse(new Course());
        textExercise.setId(123L);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(textExercise));
        when(plagiarismChecksService.checkTextExercise(textExercise, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE))
                .thenThrow(new IllegalStateException("JPlag is misconfigured"));

        service.executeChecks();

        verify(featureUsageCollector).recordUsage(eq(FeatureKind.BACKGROUND), eq("plagiarism"), eq("continuous-plagiarism-control/text"),
                eq(UserFeature.CONTINUOUS_PLAGIARISM_CONTROL), eq(FeatureInteraction.ACTION), eq(Role.ANONYMOUS), eq(true), anyLong());
    }

    /**
     * The counterpart, and the reason the failure is not derived from a null result: modeling, file upload and quiz
     * exercises have no plagiarism check at all, so they produce no result on a perfectly healthy run.
     */
    @Test
    void shouldRecordAnExerciseTypeWithoutAPlagiarismCheckAsASuccess() {
        var modelingExercise = new ModelingExercise();
        modelingExercise.setCourse(new Course());
        modelingExercise.setId(102L);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(modelingExercise));

        service.executeChecks();

        verify(featureUsageCollector).recordUsage(eq(FeatureKind.BACKGROUND), eq("plagiarism"), eq("continuous-plagiarism-control/modeling"),
                eq(UserFeature.CONTINUOUS_PLAGIARISM_CONTROL), eq(FeatureInteraction.ACTION), eq(Role.ANONYMOUS), eq(false), anyLong());
    }

    /**
     * A team submission names its team, not a student, so no plagiarism case could be created for it. Before, the lookup
     * of a user with the team's short name threw outside the silenced check and ended the whole run.
     */
    @Test
    void shouldSkipTeamExercises() {
        var teamExercise = new TextExercise();
        teamExercise.setCourse(new Course());
        teamExercise.setId(201L);
        teamExercise.setMode(ExerciseMode.TEAM);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(teamExercise));

        service.executeChecks();

        verifyNoInteractions(plagiarismChecksService, plagiarismComparisonRepository, plagiarismCaseService, plagiarismCaseRepository, plagiarismPostService,
                featureUsageCollector);
    }

    @Test
    void shouldContinueWithTheNextExerciseWhenUpdatingTheCasesOfOneFails() {
        var failingExercise = createTextExerciseWithComparison(301L, 31);
        var nextExercise = createTextExerciseWithComparison(302L, 32);
        // ordered, so that the failing exercise is handled first
        var exercises = new LinkedHashSet<Exercise>(List.of(failingExercise, nextExercise));
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(exercises);
        when(plagiarismCaseService.createOrAddToPlagiarismCaseForStudent(any(), any(), anyBoolean())).thenThrow(new IllegalStateException("no such user"))
                .thenReturn(createPlagiarismCase(nextExercise), createPlagiarismCase(nextExercise));

        assertThatNoException().isThrownBy(service::executeChecks);

        verify(plagiarismChecksService).checkTextExercise(failingExercise, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE);
        verify(plagiarismChecksService).checkTextExercise(nextExercise, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE);
        verify(plagiarismComparisonRepository).updatePlagiarismComparisonStatus(32L, PlagiarismStatus.CONFIRMED);
        // the failed case update is reported as a failed run, the next exercise as a successful one
        verify(featureUsageCollector).recordUsage(eq(FeatureKind.BACKGROUND), eq("plagiarism"), eq("continuous-plagiarism-control/text"),
                eq(UserFeature.CONTINUOUS_PLAGIARISM_CONTROL), eq(FeatureInteraction.ACTION), eq(Role.ANONYMOUS), eq(true), anyLong());
        verify(featureUsageCollector).recordUsage(eq(FeatureKind.BACKGROUND), eq("plagiarism"), eq("continuous-plagiarism-control/text"),
                eq(UserFeature.CONTINUOUS_PLAGIARISM_CONTROL), eq(FeatureInteraction.ACTION), eq(Role.ANONYMOUS), eq(false), anyLong());
    }

    @Test
    void shouldAddTheOtherComparisonsAndKeepTheCasesOfTheFailedComparisonWhenOneFails() {
        var exercise = new TextExercise();
        exercise.setId(501L);
        var course = new Course();
        course.setId(42L);
        exercise.setCourse(course);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(exercise));
        var failingComparison = createPlagiarismComparison(61, 1, 2);
        failingComparison.getSubmissionA().setStudentLogin("student1");
        failingComparison.getSubmissionB().setStudentLogin("student2");
        var nextComparison = createPlagiarismComparison(62, 3, 4);
        var result = new PlagiarismResult();
        // ordered, so that the failing comparison is handled first
        result.setComparisons(new LinkedHashSet<>(List.of(failingComparison, nextComparison)));
        when(plagiarismChecksService.checkTextExercise(exercise, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE)).thenReturn(result);
        when(plagiarismCaseService.createOrAddToPlagiarismCaseForStudent(eq(failingComparison), any(), anyBoolean())).thenThrow(new IllegalStateException("no such user"));
        when(plagiarismCaseService.createOrAddToPlagiarismCaseForStudent(eq(nextComparison), any(), anyBoolean())).thenReturn(createPlagiarismCase(exercise),
                createPlagiarismCase(exercise));
        // a case of a student of the failing comparison, and the case of a student who submitted a new solution
        var caseOfFailedComparison = createStaleCase(exercise, 71L, "student1");
        var staleCase = createStaleCase(exercise, 72L, "student9");
        when(plagiarismCaseRepository.findAllCreatedByContinuousPlagiarismControlByExerciseIdWithPlagiarismSubmissions(501L))
                .thenReturn(List.of(caseOfFailedComparison, staleCase));

        service.executeChecks();

        // the comparison after the failing one is still added and both students are notified
        verify(plagiarismCaseService).createOrAddToPlagiarismCaseForStudent(nextComparison, nextComparison.getSubmissionA(), true);
        verify(plagiarismCaseService).createOrAddToPlagiarismCaseForStudent(nextComparison, nextComparison.getSubmissionB(), true);
        verify(plagiarismPostService, times(2)).createContinuousPlagiarismControlPlagiarismCasePost(any());
        // the cases of the failing comparison miss its submissions, so they must not be removed as stale, while the others still are
        verify(plagiarismCaseRepository, never()).deleteIfWithoutSubmissionsAndVerdict(71L);
        verify(plagiarismCaseRepository).deleteIfWithoutSubmissionsAndVerdict(72L);
        verify(featureUsageCollector).recordUsage(eq(FeatureKind.BACKGROUND), eq("plagiarism"), eq("continuous-plagiarism-control/text"),
                eq(UserFeature.CONTINUOUS_PLAGIARISM_CONTROL), eq(FeatureInteraction.ACTION), eq(Role.ANONYMOUS), eq(true), anyLong());
    }

    @Test
    void shouldReportAFailedRunWhenAStudentCannotBeNotified() {
        var exercise = createTextExerciseWithComparison(503L, 64);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(exercise));
        var firstCase = createPlagiarismCase(exercise);
        firstCase.setId(78L);
        var secondCase = createPlagiarismCase(exercise);
        secondCase.setId(79L);
        when(plagiarismCaseService.createOrAddToPlagiarismCaseForStudent(any(), any(), anyBoolean())).thenReturn(firstCase, secondCase);
        doThrow(new IllegalStateException("notification unavailable")).doNothing().when(plagiarismPostService).createContinuousPlagiarismControlPlagiarismCasePost(any());

        assertThatNoException().isThrownBy(service::executeChecks);

        // the other student is still notified, and the run counts as failed
        verify(plagiarismPostService, times(2)).createContinuousPlagiarismControlPlagiarismCasePost(any());
        verify(featureUsageCollector).recordUsage(eq(FeatureKind.BACKGROUND), eq("plagiarism"), eq("continuous-plagiarism-control/text"),
                eq(UserFeature.CONTINUOUS_PLAGIARISM_CONTROL), eq(FeatureInteraction.ACTION), eq(Role.ANONYMOUS), eq(true), anyLong());
    }

    @Test
    void shouldNotifyAStudentOnceWhenBothSubmissionsOfAComparisonBelongToTheSameCase() {
        var exercise = createTextExerciseWithComparison(502L, 63);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(exercise));
        var plagiarismCase = createPlagiarismCase(exercise);
        plagiarismCase.setId(77L);
        when(plagiarismCaseService.createOrAddToPlagiarismCaseForStudent(any(), any(), anyBoolean())).thenReturn(plagiarismCase);

        service.executeChecks();

        verify(plagiarismPostService).createContinuousPlagiarismControlPlagiarismCasePost(any());
        verify(featureUsageCollector).recordUsage(eq(FeatureKind.BACKGROUND), eq("plagiarism"), eq("continuous-plagiarism-control/text"),
                eq(UserFeature.CONTINUOUS_PLAGIARISM_CONTROL), eq(FeatureInteraction.ACTION), eq(Role.ANONYMOUS), eq(false), anyLong());
    }

    @Test
    void shouldNotNotifyAgainNorNotifyACaseWithoutAStudent() {
        var exercise = createTextExerciseWithComparison(504L, 65);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(exercise));
        var notifiedCase = createPlagiarismCase(exercise);
        notifiedCase.setId(80L);
        notifiedCase.setPost(new Post());
        var caseWithoutStudent = createPlagiarismCase(exercise);
        caseWithoutStudent.setId(81L);
        caseWithoutStudent.setStudent(null);
        when(plagiarismCaseService.createOrAddToPlagiarismCaseForStudent(any(), any(), anyBoolean())).thenReturn(notifiedCase, caseWithoutStudent);

        service.executeChecks();

        verify(plagiarismPostService, never()).createContinuousPlagiarismControlPlagiarismCasePost(any());
        verify(featureUsageCollector).recordUsage(eq(FeatureKind.BACKGROUND), eq("plagiarism"), eq("continuous-plagiarism-control/text"),
                eq(UserFeature.CONTINUOUS_PLAGIARISM_CONTROL), eq(FeatureInteraction.ACTION), eq(Role.ANONYMOUS), eq(false), anyLong());
    }

    @ParameterizedTest
    @CsvSource(value = { "en,Dear", "en-GB,Dear", "de,Sehr geehrter", "de-AT,Sehr geehrter", "NULL,Dear" }, nullValues = "NULL")
    void shouldWriteThePostInTheLanguageOfTheStudent(String langKey, String salutation) {
        var exercise = createTextExerciseWithComparison(503L, 64);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(exercise));
        var plagiarismCase = createPlagiarismCase(exercise);
        plagiarismCase.setId(78L);
        plagiarismCase.getStudent().setLangKey(langKey);
        when(plagiarismCaseService.createOrAddToPlagiarismCaseForStudent(any(), any(), anyBoolean())).thenReturn(plagiarismCase);

        service.executeChecks();

        var posts = ArgumentCaptor.forClass(Post.class);
        verify(plagiarismPostService).createContinuousPlagiarismControlPlagiarismCasePost(posts.capture());
        assertThat(posts.getValue().getContent()).startsWith(salutation);
    }

    @Test
    void shouldContinueWithTheNextExerciseWhenResolvingTheAuthorFails() {
        var failingExercise = createTextExerciseWithComparison(401L, 41);
        var nextExercise = createTextExerciseWithComparison(402L, 42);
        var exercises = new LinkedHashSet<Exercise>(List.of(failingExercise, nextExercise));
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(exercises);
        when(userRepository.getInstructors(any())).thenThrow(new IllegalStateException("database unavailable")).thenReturn(Set.of(createUser(7L)));
        when(plagiarismCaseService.createOrAddToPlagiarismCaseForStudent(any(), any(), anyBoolean())).thenReturn(createPlagiarismCase(nextExercise),
                createPlagiarismCase(nextExercise));

        assertThatNoException().isThrownBy(service::executeChecks);

        verify(plagiarismChecksService, times(0)).checkTextExercise(eq(failingExercise), anyInt(), anyInt(), anyInt());
        verify(plagiarismChecksService).checkTextExercise(nextExercise, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE);
    }

    @Test
    void shouldContinueWithTheNextExerciseWhenRecordingTheUsageFails() {
        var firstExercise = createTextExerciseWithComparison(501L, 51);
        var nextExercise = createTextExerciseWithComparison(502L, 52);
        var exercises = new LinkedHashSet<Exercise>(List.of(firstExercise, nextExercise));
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(exercises);
        when(plagiarismCaseService.createOrAddToPlagiarismCaseForStudent(any(), any(), anyBoolean())).thenReturn(createPlagiarismCase(firstExercise),
                createPlagiarismCase(firstExercise), createPlagiarismCase(nextExercise), createPlagiarismCase(nextExercise));
        doThrow(new IllegalStateException("telemetry unavailable")).doNothing().when(featureUsageCollector).recordUsage(any(), any(), any(), any(), any(), any(), anyBoolean(),
                anyLong());

        assertThatNoException().isThrownBy(service::executeChecks);

        verify(plagiarismComparisonRepository).updatePlagiarismComparisonStatus(51L, PlagiarismStatus.CONFIRMED);
        verify(plagiarismComparisonRepository).updatePlagiarismComparisonStatus(52L, PlagiarismStatus.CONFIRMED);
    }

    @Test
    void shouldRemoveTheOtherStaleCasesWhenOneCannotBeRemoved() {
        var exercise = createTextExerciseWithComparison(601L, 61);
        when(exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue()).thenReturn(Set.of(exercise));
        when(plagiarismCaseService.createOrAddToPlagiarismCaseForStudent(any(), any(), anyBoolean())).thenReturn(createPlagiarismCase(exercise), createPlagiarismCase(exercise));
        var refusedCase = createPlagiarismCase(exercise);
        refusedCase.setId(11L);
        refusedCase.setPlagiarismSubmissions(Set.of());
        var staleCase = createPlagiarismCase(exercise);
        staleCase.setId(12L);
        staleCase.setPlagiarismSubmissions(Set.of());
        when(plagiarismCaseRepository.findAllCreatedByContinuousPlagiarismControlByExerciseIdWithPlagiarismSubmissions(601L)).thenReturn(List.of(refusedCase, staleCase));
        when(plagiarismCaseRepository.deleteIfWithoutSubmissionsAndVerdict(11L)).thenThrow(new IllegalStateException("foreign key violation"));

        assertThatNoException().isThrownBy(service::executeChecks);

        verify(plagiarismCaseRepository).deleteIfWithoutSubmissionsAndVerdict(12L);
        // the incomplete clean-up is reported as a failed run
        verify(featureUsageCollector).recordUsage(eq(FeatureKind.BACKGROUND), eq("plagiarism"), eq("continuous-plagiarism-control/text"),
                eq(UserFeature.CONTINUOUS_PLAGIARISM_CONTROL), eq(FeatureInteraction.ACTION), eq(Role.ANONYMOUS), eq(true), anyLong());
    }

    private TextExercise createTextExerciseWithComparison(long exerciseId, long comparisonId) {
        var exercise = new TextExercise();
        exercise.setId(exerciseId);
        var course = new Course();
        course.setId(42L);
        exercise.setCourse(course);
        var result = new PlagiarismResult();
        result.setComparisons(Set.of(createPlagiarismComparison(comparisonId, 1, 2)));
        when(plagiarismChecksService.checkTextExercise(exercise, SIMILARITY_THRESHOLD, MINIMUM_SCORE, MINIMUM_SIZE)).thenReturn(result);
        return exercise;
    }

    private static User createUser(long id) {
        var user = new User();
        user.setId(id);
        return user;
    }

    private static StudentParticipation createStudentParticipation(long submissionId) {
        var participation = new StudentParticipation();
        var submission = new TextSubmission();
        submission.setId(submissionId);
        participation.setSubmissions(Set.of(submission));
        return participation;
    }

    @SuppressWarnings("SameParameterValue")
    private static PlagiarismComparison createPlagiarismComparison(long comparisonId, long submissionIdA, long submissionIdB) {
        var comparison = new PlagiarismComparison();
        comparison.setId(comparisonId);

        var submissionA = new PlagiarismSubmission();
        submissionA.setId(100 + submissionIdA);
        submissionA.setSubmissionId(submissionIdA);
        comparison.setSubmissionA(submissionA);

        var submissionB = new PlagiarismSubmission();
        submissionA.setId(100 + submissionIdB);
        submissionB.setSubmissionId(submissionIdB);
        comparison.setSubmissionB(submissionB);

        return comparison;
    }

    private static PlagiarismCase createStaleCase(Exercise exercise, long id, String studentLogin) {
        var plagiarismCase = createPlagiarismCase(exercise);
        plagiarismCase.setId(id);
        plagiarismCase.getStudent().setLogin(studentLogin);
        plagiarismCase.setPlagiarismSubmissions(Set.of());
        return plagiarismCase;
    }

    private static PlagiarismCase createPlagiarismCase(Exercise exercise) {
        var plagiarismCase = new PlagiarismCase();
        plagiarismCase.setExercise(exercise);

        var student = new User();
        student.setFirstName("Student1");
        student.setLangKey("en");
        plagiarismCase.setStudent(student);

        var course = new Course();
        exercise.setCourse(course);

        return plagiarismCase;
    }
}
