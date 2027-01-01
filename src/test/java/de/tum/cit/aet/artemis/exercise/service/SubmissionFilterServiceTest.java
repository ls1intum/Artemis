package de.tum.cit.aet.artemis.exercise.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.GradingResultRowDTO;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.fileupload.util.FileUploadExerciseFactory;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.modeling.util.ModelingExerciseFactory;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;

class SubmissionFilterServiceTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "filtersubmissionservice";

    @Autowired
    private SubmissionFilterService submissionFilterService;

    private Map<ExerciseType, Exercise> exerciseByType;

    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);
        var course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        var textExercise = TextExerciseFactory.generateTextExercise(null, null, null, course);
        var modelingExercise = ModelingExerciseFactory.generateModelingExercise(null, null, null, null, course);
        var quizExercise = QuizExerciseFactory.generateQuizExercise(null, null, null, course);
        var fileUploadExercise = FileUploadExerciseFactory.generateFileUploadExercise(null, null, null, null, course);
        var programmingExercise = ProgrammingExerciseFactory.generateProgrammingExercise(null, null, course);

        exerciseByType = new HashMap<>();
        exerciseByType.put(ExerciseType.TEXT, textExercise);
        exerciseByType.put(ExerciseType.MODELING, modelingExercise);
        exerciseByType.put(ExerciseType.QUIZ, quizExercise);
        exerciseByType.put(ExerciseType.FILE_UPLOAD, fileUploadExercise);
        exerciseByType.put(ExerciseType.PROGRAMMING, programmingExercise);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void shouldNotFindSubmissionWhenEmpty(boolean ignoreAssessmentDueDate) {
        var submissions = submissionFilterService.getLatestSubmissionWithResult(Set.of(), ignoreAssessmentDueDate);
        assertThat(submissions).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void shouldNotFindSubmissionWhenNull(boolean ignoreAssessmentDueDate) {
        var submissions = submissionFilterService.getLatestSubmissionWithResult(null, ignoreAssessmentDueDate);
        assertThat(submissions).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(ExerciseType.class)
    void shouldNotFindSubmissionsWithoutResult(ExerciseType exerciseType) {
        var exercise = exerciseByType.get(exerciseType);
        var participation = new StudentParticipation().exercise(exercise);
        var submission = getSubmissionBasedOnExerciseType(exerciseType);
        submission.setSubmissionDate(ZonedDateTime.now());
        submission.setParticipation(participation);

        var optionalSubmission = submissionFilterService.getLatestSubmissionWithResult(Set.of(submission), true);

        // programming exercises follow different rules
        if (!ExerciseType.PROGRAMMING.equals(exerciseType)) {
            assertThat(optionalSubmission).isEmpty();
        }
    }

    @ParameterizedTest
    @EnumSource(ExerciseType.class)
    void shouldNotFindSubmissionsWithUnratedResult(ExerciseType exerciseType) {
        var exercise = exerciseByType.get(exerciseType);
        var participation = new StudentParticipation().exercise(exercise);
        var submission = getSubmissionBasedOnExerciseType(exerciseType);
        submission.setSubmissionDate(ZonedDateTime.now());
        submission.setParticipation(participation);
        submission.setResults(Set.of(new Result().rated(false)));

        var optionalSubmission = submissionFilterService.getLatestSubmissionWithResult(Set.of(submission), true);

        assertThat(optionalSubmission).isEmpty();
    }

    @Test
    void dashboardUsesOfficialBuildResultWhenManualAssessmentIsPending() {
        var participation = new StudentParticipation().exercise(exerciseByType.get(ExerciseType.PROGRAMMING));
        var submission = new ProgrammingSubmission();
        submission.setParticipation(participation);
        var build = new Result().assessmentType(AssessmentType.AUTOMATIC).rated(true).score(80D).completionDate(ZonedDateTime.now());
        build.setId(1L);
        var athena = new Result().assessmentType(AssessmentType.AUTOMATIC_ATHENA).rated(true).successful(true).score(20D);
        athena.setId(2L);
        var draft = new Result().assessmentType(AssessmentType.MANUAL).rated(false);
        draft.setId(3L);
        submission.setResults(Set.of(build, athena, draft));

        assertThat(submissionFilterService.getLatestSubmissionWithResult(Set.of(submission), false)).contains(submission);
        assertThat(submission.getLatestGradingResult()).isSameAs(build);
    }

    @Test
    void exportComparesOnlySubmissionsWithAnEligibleResult() {
        var latestDate = ZonedDateTime.parse("2026-01-01T12:00:00Z");
        var latest = new GradingResultRowDTO(1L, 10L, latestDate, true, 1L, AssessmentType.AUTOMATIC, true, true, latestDate);
        var undatedWithUnratedResult = new GradingResultRowDTO(1L, 11L, null, true, 2L, AssessmentType.AUTOMATIC, false, true, latestDate);
        var earlier = new GradingResultRowDTO(1L, 12L, latestDate.minusHours(1), true, 3L, AssessmentType.AUTOMATIC, true, true, latestDate.minusHours(1));

        var exercise = exerciseByType.get(ExerciseType.PROGRAMMING);
        assertThat(submissionFilterService.getLatestResultForExport(List.of(latest, undatedWithUnratedResult, earlier), exercise)).contains(latest);
    }

    @Test
    void exportUsesLatestBuildResultWhileManualAssessmentIsPending() {
        var date = ZonedDateTime.parse("2026-01-01T12:00:00Z");
        var build = new GradingResultRowDTO(1L, 10L, date, true, 1L, AssessmentType.AUTOMATIC, true, true, date);
        var athena = new GradingResultRowDTO(1L, 10L, date, true, 2L, AssessmentType.AUTOMATIC_ATHENA, true, true, date);
        var draft = new GradingResultRowDTO(1L, 10L, date, true, 3L, AssessmentType.MANUAL, false, null, null);

        assertThat(submissionFilterService.getLatestResultForExport(List.of(build, athena, draft), exerciseByType.get(ExerciseType.PROGRAMMING))).contains(build);
        assertThat(submissionFilterService.getLatestResultForExport(List.of(athena), exerciseByType.get(ExerciseType.TEXT))).contains(athena);
        assertThat(submissionFilterService.getLatestResultForExport(List.of(athena, draft), exerciseByType.get(ExerciseType.TEXT))).isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = false)
    void shouldKeepPriorManualGradeWithoutRemovingAthenaHistory(Boolean successful) {
        var participation = new StudentParticipation().exercise(exerciseByType.get(ExerciseType.TEXT));
        var submission = new TextSubmission();
        submission.setParticipation(participation);
        submission.setSubmissionDate(ZonedDateTime.now().minusHours(1));
        var manual = new Result().assessmentType(AssessmentType.MANUAL).rated(true).score(70D).completionDate(ZonedDateTime.now().minusMinutes(1));
        manual.setId(1L);
        var unfinished = new Result().assessmentType(AssessmentType.AUTOMATIC_ATHENA).rated(false).successful(successful).completionDate(ZonedDateTime.now().plusMinutes(5));
        unfinished.setId(2L);
        submission.setResults(Set.of(manual, unfinished));

        var selected = submissionFilterService.getLatestSubmissionWithResult(Set.of(submission), true);

        assertThat(selected).contains(submission);
        assertThat(submission.getLatestResult()).isSameAs(unfinished);
        assertThat(submission.getResults()).containsExactlyInAnyOrder(manual, unfinished);
    }

    @ParameterizedTest
    @EnumSource(ExerciseType.class)
    void shouldNotFindSubmissionWhenAssessmentDueDateIsNotOver(ExerciseType exerciseType) {
        var exercise = exerciseByType.get(exerciseType);
        exercise.setAssessmentDueDate(ZonedDateTime.now().plusDays(1));
        var participation = new StudentParticipation().exercise(exercise);
        var submission = getSubmissionBasedOnExerciseType(exerciseType);
        submission.setSubmissionDate(ZonedDateTime.now());
        submission.setParticipation(participation);
        submission.setResults(Set.of(new Result().rated(true)));

        var optionalSubmission = submissionFilterService.getLatestSubmissionWithResult(Set.of(submission), false);

        // programming exercises follow different rules
        if (!ExerciseType.PROGRAMMING.equals(exerciseType)) {
            assertThat(optionalSubmission).isEmpty();
        }
    }

    @ParameterizedTest
    @EnumSource(ExerciseType.class)
    void shouldFindSubmission(ExerciseType exerciseType) {
        var exercise = exerciseByType.get(exerciseType);
        exercise.setDueDate(ZonedDateTime.now().minusDays(1));
        var participation = new StudentParticipation().exercise(exercise);
        var submission = getSubmissionBasedOnExerciseType(exerciseType);
        submission.setSubmissionDate(ZonedDateTime.now());
        submission.setParticipation(participation);
        submission.setResults(Set.of(new Result().rated(true).completionDate(ZonedDateTime.now())));

        var optionalSubmission = submissionFilterService.getLatestSubmissionWithResult(Set.of(submission), false);

        assertThat(optionalSubmission).isNotEmpty();
    }

    @ParameterizedTest
    @EnumSource(ExerciseType.class)
    void shouldFindSubmissionWhenAssessmentDueDateIsIgnored(ExerciseType exerciseType) {
        var exercise = exerciseByType.get(exerciseType);
        exercise.setAssessmentDueDate(ZonedDateTime.now().plusDays(1));
        var participation = new StudentParticipation().exercise(exercise);
        var submission = getSubmissionBasedOnExerciseType(exerciseType);
        submission.setSubmissionDate(ZonedDateTime.now());
        submission.setParticipation(participation);
        submission.setResults(Set.of(new Result().rated(true)));

        var optionalSubmission = submissionFilterService.getLatestSubmissionWithResult(Set.of(submission), true);

        // quiz exercises have no assessment due date
        if (!ExerciseType.QUIZ.equals(exerciseType)) {
            assertThat(optionalSubmission).isPresent().get().isEqualTo(submission);
        }
    }

    @ParameterizedTest
    @EnumSource(ExerciseType.class)
    void shouldGetTheLatestSubmission(ExerciseType exerciseType) {
        var exercise = exerciseByType.get(exerciseType);
        exercise.setDueDate(ZonedDateTime.now());
        var participation = new StudentParticipation().exercise(exercise);
        Set<Submission> submissions = new java.util.HashSet<>();
        Submission expectedLatestSubmission = null;

        for (int i = 0; i < 3; i++) {
            var submission = getSubmissionBasedOnExerciseType(exerciseType);
            // i + 1 one to make sure that the submission date is before the due date
            submission.setSubmissionDate(ZonedDateTime.now().minusDays(i + 1));
            // ids in the order of submission date
            submission.setId(2L - i);
            submission.setParticipation(participation);
            submission.setResults(Set.of(new Result().rated(true).completionDate(ZonedDateTime.now().minusDays(i + 1))));
            submissions.add(submission);
            if (i == 0) {
                expectedLatestSubmission = submission;
            }
        }

        var latestSubmission = submissionFilterService.getLatestSubmissionWithResult(submissions, false);
        assertThat(latestSubmission).isPresent().get().isEqualTo(expectedLatestSubmission);
    }

    /// PROGRAMMING SUBMISSIONS ///

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void shouldFindAppropriateProgrammingSubmissionRespectingIndividualDueDate(boolean isSubmissionAfterIndividualDueDate) {
        var exercise = exerciseByType.get(ExerciseType.PROGRAMMING);
        exercise.setDueDate(ZonedDateTime.now());
        var submission = new ProgrammingSubmission();
        submission.setType(SubmissionType.OTHER);
        if (isSubmissionAfterIndividualDueDate) {
            submission.setSubmissionDate(ZonedDateTime.now().plusHours(26));
        }
        else {
            // submission time after exercise due date but before individual due date
            submission.setSubmissionDate(ZonedDateTime.now().plusHours(1));
        }
        var participation = new ProgrammingExerciseStudentParticipation();
        participation.setSubmissions(Set.of(submission));
        exercise.setStudentParticipations(Set.of(participation));
        participation.setIndividualDueDate(ZonedDateTime.now().plusDays(1));
        participation.setExercise(exercise);
        submission.setParticipation(participation);
        Optional<Submission> latestValidSubmission = submissionFilterService.getLatestSubmissionWithResult(participation.getSubmissions(), false);
        if (isSubmissionAfterIndividualDueDate) {
            assertThat(latestValidSubmission).isEmpty();
        }
        else {
            assertThat(latestValidSubmission).isPresent().get().isEqualTo(submission);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void shouldOnlyReturnRatedProgrammingSubmissions(boolean isRated) {
        var exercise = exerciseByType.get(ExerciseType.PROGRAMMING);
        var result = new Result().rated(isRated);
        var submission = new ProgrammingSubmission().submissionDate(ZonedDateTime.now().plusDays(1));
        submission.setResults(Set.of(result));
        var participation = new StudentParticipation().exercise(exercise);
        participation.setSubmissions(Set.of(submission));
        submission.setParticipation(participation);
        Optional<Submission> latestValidSubmission = submissionFilterService.getLatestSubmissionWithResult(participation.getSubmissions(), false);
        if (isRated) {
            assertThat(latestValidSubmission).isPresent().get().isEqualTo(submission);
        }
        else {
            assertThat(latestValidSubmission).isEmpty();
        }
    }

    @ParameterizedTest
    @EnumSource(AssessmentType.class)
    void shouldReturnSubmissionWithCompletedResult_AssessmentDueDatePassed(AssessmentType assessmentType) {
        var exercise = exerciseByType.get(ExerciseType.PROGRAMMING);
        exercise.setAssessmentDueDate(ZonedDateTime.now().minusHours(1));
        var result = new Result().rated(true).assessmentType(assessmentType).completionDate(ZonedDateTime.now().minusHours(1));
        var submission = new ProgrammingSubmission().submissionDate(ZonedDateTime.now().plusDays(1));
        submission.setResults(Set.of(result));
        var participation = new StudentParticipation().exercise(exercise);
        participation.setSubmissions(Set.of(submission));
        submission.setParticipation(participation);
        Optional<Submission> latestValidSubmission = submissionFilterService.getLatestSubmissionWithResult(participation.getSubmissions(), false);
        assertThat(latestValidSubmission).isPresent().get().isEqualTo(submission);
    }

    @Test
    void shouldFindLatestAutomaticProgrammingSubmission_beforeAssessmentDueDate() {
        var programmingExercise = exerciseByType.get(ExerciseType.PROGRAMMING);
        programmingExercise.setAssessmentDueDate(ZonedDateTime.now().plusHours(3));

        var submissionWithoutManualAssessment = new ProgrammingSubmission();
        submissionWithoutManualAssessment.setId(1L);
        var submissionWithManualAssessment = new ProgrammingSubmission();
        submissionWithManualAssessment.setId(2L);
        var firstResult = new Result().rated(true).completionDate(ZonedDateTime.now()).assessmentType(AssessmentType.AUTOMATIC);
        firstResult.setId(1L);
        var secondResult = new Result().rated(true).score(1.0).completionDate(ZonedDateTime.now().plusHours(1)).assessmentType(AssessmentType.AUTOMATIC);
        secondResult.setId(2L);
        var retriggeredSecondResult = new Result().rated(true).score(1.0).completionDate(ZonedDateTime.now().plusHours(1).plusMinutes(30)).assessmentType(AssessmentType.AUTOMATIC);
        retriggeredSecondResult.setId(3L);
        var secondResultWithManualAssessment = new Result().score(2.0).rated(true).completionDate(ZonedDateTime.now().plusHours(2)).assessmentType(AssessmentType.SEMI_AUTOMATIC);
        secondResultWithManualAssessment.setId(4L);

        submissionWithoutManualAssessment.setResults(Set.of(firstResult));
        submissionWithManualAssessment.setResults(Set.of(secondResult, retriggeredSecondResult, secondResultWithManualAssessment));
        Set<Submission> submissions = Set.of(submissionWithoutManualAssessment, submissionWithManualAssessment);
        submissions.forEach(s -> s.setParticipation(new StudentParticipation().exercise(programmingExercise)));
        var submission = submissionFilterService.getLatestSubmissionWithResult(submissions, false);
        assertThat(submission).isPresent().get().isEqualTo(submissionWithManualAssessment);
        assertThat(submission.get().getResults()).hasSize(1);
        assertThat(submission.get().getFirstResult()).isEqualTo(retriggeredSecondResult);
    }

    @Test
    void shouldFindLatestAutomaticProgrammingSubmissionManualAssessment_beforeAssessmentDueDate() {
        var programmingExercise = exerciseByType.get(ExerciseType.PROGRAMMING);
        programmingExercise.setAssessmentDueDate(ZonedDateTime.now().plusHours(3));

        var submissionWithManualAssessment = new ProgrammingSubmission();
        submissionWithManualAssessment.setId(2L);
        var firstResult = new Result().rated(true).completionDate(ZonedDateTime.now()).assessmentType(AssessmentType.AUTOMATIC);
        firstResult.setId(1L);
        var secondResult = new Result().rated(true).score(1.0).completionDate(ZonedDateTime.now().plusHours(1)).assessmentType(AssessmentType.AUTOMATIC);
        secondResult.setId(2L);
        var secondResultWithManualAssessment = new Result().score(2.0).rated(true).completionDate(ZonedDateTime.now().plusHours(2)).assessmentType(AssessmentType.SEMI_AUTOMATIC);
        secondResultWithManualAssessment.setId(4L);

        Result[] resultsArray = new Result[] { firstResult, secondResult, null, secondResultWithManualAssessment };

        submissionWithManualAssessment.setResults(new HashSet<>(Arrays.asList(resultsArray)));
        Set<Submission> submissions = Set.of(submissionWithManualAssessment);
        submissions.forEach(s -> s.setParticipation(new StudentParticipation().exercise(programmingExercise)));
        var submission = submissionFilterService.getLatestSubmissionWithResult(submissions, false);
        assertThat(submission).isPresent().get().isEqualTo(submissionWithManualAssessment);
        assertThat(submission.get().getResults()).hasSize(1);
        assertThat(submission.get().getFirstResult()).isEqualTo(secondResult);
    }

    /**
     * When a tutor starts assessing, an empty manual result without a rating and completion date is created for the submission.
     * It must not hide the rated automatic result of the submission from the student, neither before nor after the assessment due date.
     */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void shouldFindLatestAutomaticProgrammingSubmission_whileManualAssessmentIsInProgress(boolean hasAssessmentDueDate) {
        var programmingExercise = exerciseByType.get(ExerciseType.PROGRAMMING);
        programmingExercise.setAssessmentDueDate(hasAssessmentDueDate ? ZonedDateTime.now().plusHours(3) : null);

        var submission = new ProgrammingSubmission().submissionDate(ZonedDateTime.now().minusDays(1));
        submission.setId(1L);
        var automaticResult = new Result().rated(true).score(0.0).completionDate(ZonedDateTime.now().minusHours(5)).assessmentType(AssessmentType.AUTOMATIC);
        automaticResult.setId(1L);
        var emptyManualResult = new Result().assessmentType(AssessmentType.MANUAL);
        emptyManualResult.setId(2L);

        submission.setResults(Set.of(automaticResult, emptyManualResult));
        submission.setParticipation(new StudentParticipation().exercise(programmingExercise));
        var latestSubmission = submissionFilterService.getLatestSubmissionWithResult(Set.of(submission), false);
        assertThat(latestSubmission).isPresent().get().isEqualTo(submission);
        assertThat(latestSubmission.get().getResults()).containsExactly(automaticResult);
    }

    /**
     * A multi-container rebuild's result stays without a completion date until its last container has finished. Before the assessment due date, the student keeps
     * seeing the finished automatic result instead of the running build's partial feedback.
     */
    @Test
    void shouldFindTheFinishedAutomaticResult_whileARebuildIsRunningBeforeTheAssessmentDueDate() {
        var programmingExercise = exerciseByType.get(ExerciseType.PROGRAMMING);
        programmingExercise.setAssessmentDueDate(ZonedDateTime.now().plusHours(3));

        var submission = new ProgrammingSubmission().submissionDate(ZonedDateTime.now().minusDays(1));
        submission.setId(1L);
        var automaticResult = new Result().rated(true).score(50.0).completionDate(ZonedDateTime.now().minusHours(5)).assessmentType(AssessmentType.AUTOMATIC);
        automaticResult.setId(1L);
        var manualResult = new Result().rated(true).score(80.0).completionDate(ZonedDateTime.now().minusHours(1)).assessmentType(AssessmentType.SEMI_AUTOMATIC);
        manualResult.setId(2L);
        var runningBuild = new Result().rated(true).assessmentType(AssessmentType.AUTOMATIC);
        runningBuild.setId(3L);

        submission.setResults(Set.of(automaticResult, manualResult, runningBuild));
        submission.setParticipation(new StudentParticipation().exercise(programmingExercise));
        var latestSubmission = submissionFilterService.getLatestSubmissionWithResult(Set.of(submission), false);
        assertThat(latestSubmission).isPresent().get().isEqualTo(submission);
        assertThat(latestSubmission.get().getResults()).containsExactly(automaticResult);
    }

    /** The grade export keeps the finished assessment while a multi-container rebuild of the same submission is running. */
    @Test
    void shouldExportTheFinishedAssessment_whileARebuildIsRunning() {
        var submissionDate = ZonedDateTime.now().minusDays(1);
        var manualResult = new GradingResultRowDTO(1L, 1L, submissionDate, true, 1L, AssessmentType.SEMI_AUTOMATIC, true, true, ZonedDateTime.now().minusHours(2));
        var runningBuild = new GradingResultRowDTO(1L, 1L, submissionDate, true, 2L, AssessmentType.AUTOMATIC, true, null, null);

        assertThat(submissionFilterService.getLatestResultForExport(List.of(manualResult, runningBuild), exerciseByType.get(ExerciseType.PROGRAMMING))).contains(manualResult);
    }

    @Test
    void shouldNotFindProgrammingSubmission_whileManualAssessmentIsInProgress_AutomaticResultNotRated() {
        var programmingExercise = exerciseByType.get(ExerciseType.PROGRAMMING);
        programmingExercise.setAssessmentDueDate(ZonedDateTime.now().plusHours(3));

        var submission = new ProgrammingSubmission().submissionDate(ZonedDateTime.now().minusDays(1));
        submission.setId(1L);
        var automaticResult = new Result().rated(false).score(0.0).completionDate(ZonedDateTime.now().minusHours(5)).assessmentType(AssessmentType.AUTOMATIC);
        automaticResult.setId(1L);
        var emptyManualResult = new Result().assessmentType(AssessmentType.MANUAL);
        emptyManualResult.setId(2L);

        submission.setResults(Set.of(automaticResult, emptyManualResult));
        submission.setParticipation(new StudentParticipation().exercise(programmingExercise));
        assertThat(submissionFilterService.getLatestSubmissionWithResult(Set.of(submission), false)).isEmpty();
    }

    @Test
    void shouldNotFindProgrammingSubmission_beforeAssessmentDueDate_AutomaticResultDeleted() {
        var programmingExercise = exerciseByType.get(ExerciseType.PROGRAMMING);
        programmingExercise.setAssessmentDueDate(ZonedDateTime.now().plusHours(3));

        var submissionWithManualAssessment = new ProgrammingSubmission();
        submissionWithManualAssessment.setId(2L);
        var secondResultWithManualAssessment = new Result().score(2.0).rated(true).completionDate(ZonedDateTime.now().plusHours(2)).assessmentType(AssessmentType.SEMI_AUTOMATIC);

        submissionWithManualAssessment.setResults(Set.of(secondResultWithManualAssessment));
        Set<Submission> submissions = Set.of(submissionWithManualAssessment);
        submissions.forEach(s -> s.setParticipation(new StudentParticipation().exercise(programmingExercise)));
        var submission = submissionFilterService.getLatestSubmissionWithResult(submissions, false);
        assertThat(submission).isEmpty();
    }

    /// QUIZ SUBMISSIONS ///

    @Test
    void shouldNotFindQuizSubmissionForExamExercise() {
        var quizExercise = exerciseByType.get(ExerciseType.QUIZ);
        // make it an exam exercise
        quizExercise.setExerciseGroup(new ExerciseGroup());
        quizExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        var participation = new StudentParticipation().exercise(quizExercise);
        var submission = new QuizSubmission();
        submission.setParticipation(participation);
        var optionalSubmission = submissionFilterService.getLatestSubmissionWithResult(Set.of(submission), false);
        assertThat(optionalSubmission).isEmpty();
    }

    @Test
    void shouldNotFindQuizSubmissionWithResultThatHasNoDueDate() {
        var quizExercise = exerciseByType.get(ExerciseType.QUIZ);
        quizExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        var participation = new StudentParticipation().exercise(quizExercise);
        var submission = new QuizSubmission();
        submission.setParticipation(participation);
        submission.setResults(Set.of(new Result()));
        var optionalSubmission = submissionFilterService.getLatestSubmissionWithResult(Set.of(submission), false);
        assertThat(optionalSubmission).isEmpty();
    }

    private Submission getSubmissionBasedOnExerciseType(ExerciseType exerciseType) {
        return switch (exerciseType) {
            case TEXT -> new TextSubmission();
            case MODELING -> new ModelingSubmission();
            case QUIZ -> new QuizSubmission();
            case FILE_UPLOAD -> new FileUploadSubmission();
            case PROGRAMMING -> new ProgrammingSubmission();
        };
    }
}
