package de.tum.cit.aet.artemis.exercise.participation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.repository.ParticipantScoreRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultGradeRepository;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

/**
 * Pins which submission and which result of a participation the course grade score queries report.
 * <p>
 * Those queries select the relevant row by excluding every newer one with a correlated {@code NOT EXISTS}. The rules
 * are easy to break while reformulating them, so each of them is characterised here:
 * <ul>
 * <li>the latest submission of a participation wins,</li>
 * <li>the latest result of that submission wins,</li>
 * <li>except for quizzes, where the <i>first</i> submission wins,</li>
 * <li>and a requested AI feedback of a programming exercise, which is not graded, never wins.</li>
 * </ul>
 */
class StudentParticipationGradeScoreTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "gradescorequery";

    private static final ZonedDateTime REFERENCE_TIME = ZonedDateTime.parse("2026-01-01T12:00:00Z");

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private QuizExerciseUtilService quizExerciseUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ResultGradeRepository resultGradeRepository;

    @Autowired
    private ParticipantScoreRepository participantScoreRepository;

    @Autowired
    private ResultTestRepository resultRepository;

    @Autowired
    private TeamRepository teamRepository;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);
    }

    @Test
    void shouldReportOnlyTheResultOfTheLatestSubmission() {
        Course course = textExerciseUtilService.addCourseWithOneReleasedTextExercise(TEST_PREFIX + "latest-submission");
        TextExercise exercise = (TextExercise) course.getExercises().iterator().next();
        StudentParticipation participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student1");
        addSubmissionWithResult(participation, REFERENCE_TIME.minusHours(3), REFERENCE_TIME.minusHours(2), 50.0);
        addSubmissionWithResult(participation, REFERENCE_TIME.minusHours(1), REFERENCE_TIME.minusMinutes(30), 80.0);

        var grades = studentParticipationRepository.findIndividualGradesByCourseId(course.getId());

        assertThat(grades).extracting(CourseGradeScoreDTO::score).containsExactly(80.0);
    }

    @Test
    void shouldReportOnlyTheLatestResultOfTheLatestSubmission() {
        Course course = textExerciseUtilService.addCourseWithOneReleasedTextExercise(TEST_PREFIX + "latest-result");
        TextExercise exercise = (TextExercise) course.getExercises().iterator().next();
        StudentParticipation participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student1");
        var submission = addSubmissionWithResult(participation, REFERENCE_TIME.minusHours(1), REFERENCE_TIME.minusMinutes(50), 50.0);
        participationUtilService.addResultToSubmission(submission, AssessmentType.MANUAL, null, 80.0, true, REFERENCE_TIME.minusMinutes(10));

        var grades = studentParticipationRepository.findIndividualGradesByCourseId(course.getId());

        assertThat(grades).extracting(CourseGradeScoreDTO::score).containsExactly(80.0);
    }

    /**
     * A student requests AI feedback before the first build finishes. The AI feedback scores 0%, and its
     * generation finishes after the build reported 60%, so it is the result completed last.
     */
    @Test
    void shouldNotReportARequestedAiFeedbackOfAProgrammingExercise() {
        Course course = programmingExerciseUtilService.addCourseWithOneProgrammingExercise();
        ProgrammingExercise exercise = (ProgrammingExercise) course.getExercises().iterator().next();
        StudentParticipation participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student1");
        var submission = new ProgrammingSubmission();
        submission.setSubmissionDate(REFERENCE_TIME.minusHours(1));
        submission.setSubmitted(true);
        var savedSubmission = participationUtilService.addSubmission(participation, submission);
        participationUtilService.addResultToSubmission(savedSubmission, AssessmentType.AUTOMATIC_ATHENA, null, 0.0, true, REFERENCE_TIME.minusMinutes(10));
        participationUtilService.addResultToSubmission(savedSubmission, AssessmentType.AUTOMATIC, null, 60.0, true, REFERENCE_TIME.minusMinutes(30));
        long studentId = userUtilService.getUserByLogin(TEST_PREFIX + "student1").getId();

        assertThat(studentParticipationRepository.findIndividualGradesByCourseId(course.getId())).extracting(CourseGradeScoreDTO::score).containsExactly(60.0);
        assertThat(studentParticipationRepository.findIndividualGradesByCourseIdAndStudentId(Set.of(course.getId()), studentId)).extracting(CourseGradeScoreDTO::score)
                .containsExactly(60.0);
        assertThat(studentParticipationRepository.findIndividualGradesForCourseOverview(Set.of(exercise.getId()), studentId, REFERENCE_TIME)).extracting(CourseGradeScoreDTO::score)
                .containsExactly(60.0);
    }

    /**
     * The same order for the grade published to an LMS: the successful AI feedback with 0% completes after the build reported 60%.
     */
    @Test
    void shouldNotPublishARequestedAiFeedbackOfAProgrammingExerciseAsGrade() {
        Course course = programmingExerciseUtilService.addCourseWithOneProgrammingExercise();
        ProgrammingExercise exercise = (ProgrammingExercise) course.getExercises().iterator().next();
        StudentParticipation participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student1");
        var submission = new ProgrammingSubmission();
        submission.setSubmissionDate(REFERENCE_TIME.minusHours(1));
        submission.setSubmitted(true);
        var savedSubmission = participationUtilService.addSubmission(participation, submission);
        Result buildResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, REFERENCE_TIME.minusMinutes(30), savedSubmission, true, true, 60.0);
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA, REFERENCE_TIME.minusMinutes(10), savedSubmission, true, true, 0.0);

        assertThat(resultGradeRepository.findLatestGradeRelevantResultWithCompletionDate(participation.getId())).get().extracting(Result::getId).isEqualTo(buildResult.getId());
    }

    /**
     * The same for the last score behind competency progress: a rebuild of the same commit raises 0% to 100%, and a later AI feedback
     * scores 0%. As the newest result, it would otherwise reset the last score to 0.
     */
    @Test
    void shouldNotUseARequestedAiFeedbackOfAProgrammingExerciseAsLastScore() {
        Course course = programmingExerciseUtilService.addCourseWithOneProgrammingExercise();
        ProgrammingExercise exercise = (ProgrammingExercise) course.getExercises().iterator().next();
        StudentParticipation participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student1");
        var submission = new ProgrammingSubmission();
        submission.setSubmissionDate(REFERENCE_TIME.minusHours(1));
        submission.setSubmitted(true);
        var savedSubmission = participationUtilService.addSubmission(participation, submission);
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, REFERENCE_TIME.minusMinutes(40), savedSubmission, true, true, 0.0);
        Result rebuildResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, REFERENCE_TIME.minusMinutes(30), savedSubmission, true, true, 100.0);
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA, REFERENCE_TIME.minusMinutes(10), savedSubmission, true, true, 0.0);

        participantScoreScheduleService.scheduleTask(exercise.getId(), participation.getParticipant().getId(), null);
        participantScoreScheduleService.executeScheduledTasks();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(participantScoreRepository.findAllByExercise(exercise)).singleElement().satisfies(score -> {
            assertThat(score.getLastResult()).isNotNull().extracting(Result::getId).isEqualTo(rebuildResult.getId());
            assertThat(score.getLastScore()).isEqualTo(100.0);
            assertThat(score.getLastRatedScore()).isEqualTo(100.0);
        }));
        await().atMost(Duration.ofSeconds(5)).until(participantScoreScheduleService::isIdle);
    }

    /**
     * A result without an assessment type is no AI feedback, so leaving out AI feedback must keep it: otherwise its participant score would be deleted.
     */
    @Test
    void shouldKeepAProgrammingResultWithoutAssessmentTypeForTheParticipantScore() {
        Course course = programmingExerciseUtilService.addCourseWithOneProgrammingExercise();
        ProgrammingExercise exercise = (ProgrammingExercise) course.getExercises().iterator().next();
        StudentParticipation participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student1");
        var submission = new ProgrammingSubmission();
        submission.setSubmissionDate(REFERENCE_TIME.minusHours(1));
        submission.setSubmitted(true);
        var savedSubmission = participationUtilService.addSubmission(participation, submission);
        Result result = participationUtilService.addResultToSubmission(null, REFERENCE_TIME.minusMinutes(30), savedSubmission, true, true, 60.0);
        long studentId = userUtilService.getUserByLogin(TEST_PREFIX + "student1").getId();

        assertThat(resultRepository.getResultsOrderedByParticipationIdLegalSubmissionIdResultIdDescForStudent(exercise.getId(), studentId)).extracting(Result::getId)
                .containsExactly(result.getId());
        assertThat(resultRepository.getRatedResultsOrderedByParticipationIdLegalSubmissionIdResultIdDescForStudent(exercise.getId(), studentId)).extracting(Result::getId)
                .containsExactly(result.getId());
    }

    /**
     * Quiz submissions are stored in reverse order, so the grade queries deliberately pick the earliest submission of a
     * quiz participation instead of the latest one.
     */
    @Test
    void shouldReportTheFirstSubmissionForQuizzes() {
        Course course = quizExerciseUtilService.addCourseWithOneQuizExercise(TEST_PREFIX + "first-submission");
        QuizExercise exercise = (QuizExercise) course.getExercises().iterator().next();
        StudentParticipation participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student1");
        addQuizSubmissionWithResult(participation, REFERENCE_TIME.minusHours(3), REFERENCE_TIME.minusHours(2), 30.0);
        addQuizSubmissionWithResult(participation, REFERENCE_TIME.minusHours(1), REFERENCE_TIME.minusMinutes(30), 90.0);

        var grades = studentParticipationRepository.findIndividualQuizGradesByCourseId(course.getId());

        assertThat(grades).extracting(CourseGradeScoreDTO::score).containsExactly(30.0);
    }

    @ParameterizedTest
    @CsvSource(value = { "false,MANUAL", "true,MANUAL", "false,NULL", "true,NULL" }, nullValues = "NULL")
    void shouldKeepOfficialGradesDuringAndAfterAthenaGeneration(boolean teamExercise, AssessmentType officialType) {
        Course course = programmingExerciseUtilService.addCourseWithOneProgrammingExercise();
        ProgrammingExercise exercise = (ProgrammingExercise) course.getExercises().iterator().next();
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        StudentParticipation participation;
        if (teamExercise) {
            Team team = new Team();
            team.setShortName(TEST_PREFIX + "athena");
            team.setExercise(exercise);
            team.addStudents(student);
            team = teamRepository.save(team);
            participation = participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        }
        else {
            participation = participationUtilService.createAndSaveParticipationForExercise(exercise, student.getLogin());
        }
        var submission = addSubmissionWithResult(participation, REFERENCE_TIME.minusHours(1), REFERENCE_TIME.minusMinutes(30), 80.0);
        var official = resultRepository.findDistinctBySubmissionId(submission.getId()).orElseThrow();
        official.setAssessmentType(officialType);
        resultRepository.save(official);
        Result ai = new Result().submission(submission).assessmentType(AssessmentType.AUTOMATIC_ATHENA).rated(true);
        ai.setExerciseId(exercise.getId());
        ai = resultRepository.save(ai);
        assertOfficialGrade(course, exercise, student.getId(), teamExercise);

        ai.setCompletionDate(REFERENCE_TIME.minusMinutes(10));
        ai.setSuccessful(true);
        ai = resultRepository.save(ai);
        assertOfficialGrade(course, exercise, student.getId(), teamExercise);

        ai.setScore(60.0);
        ai.setSuccessful(true);
        resultRepository.save(ai);
        assertOfficialGrade(course, exercise, student.getId(), teamExercise);

        resultRepository.deleteById(official.getId());
        if (teamExercise) {
            assertThat(studentParticipationRepository.findTeamGradesByCourseId(course.getId())).isEmpty();
            assertThat(studentParticipationRepository.findTeamGradesByCourseIdAndStudentId(Set.of(course.getId()), student.getId())).isEmpty();
            assertThat(studentParticipationRepository.findTeamGradesForCourseOverview(Set.of(exercise.getId()), student.getId(), REFERENCE_TIME)).isEmpty();
        }
        else {
            assertThat(studentParticipationRepository.findIndividualGradesByCourseId(course.getId())).isEmpty();
            assertThat(studentParticipationRepository.findIndividualGradesByCourseIdAndStudentId(Set.of(course.getId()), student.getId())).isEmpty();
            assertThat(studentParticipationRepository.findIndividualGradesForCourseOverview(Set.of(exercise.getId()), student.getId(), REFERENCE_TIME)).isEmpty();
        }
    }

    @ParameterizedTest
    @CsvSource(value = { "AUTOMATIC,NULL,NULL", "AUTOMATIC,20,true", "AUTOMATIC,NULL,false", "NULL,20,true" }, nullValues = "NULL")
    void plagiarismSelectionIgnoresAthena(AssessmentType officialType, Double aiScore, Boolean successful) {
        Course course = programmingExerciseUtilService.addCourseWithOneProgrammingExercise();
        ProgrammingExercise exercise = (ProgrammingExercise) course.getExercises().iterator().next();
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student1");
        var submission = addSubmissionWithResult(participation, REFERENCE_TIME.minusHours(1), REFERENCE_TIME.minusMinutes(30), 80.0);
        var official = resultRepository.findDistinctBySubmissionId(submission.getId()).orElseThrow();
        official.setAssessmentType(officialType);
        resultRepository.save(official);
        var ai = new Result().submission(submission).assessmentType(AssessmentType.AUTOMATIC_ATHENA).rated(true).score(aiScore);
        ai.setExerciseId(exercise.getId());
        ai.setSuccessful(successful);
        ai.setCompletionDate(REFERENCE_TIME);
        ai = resultRepository.save(ai);

        assertThat(studentParticipationRepository.findAllForPlagiarism(exercise.getId(), 50)).extracting(StudentParticipation::getId).containsExactly(participation.getId());
        assertThat(studentParticipationRepository.findAllForPlagiarism(exercise.getId(), 90)).isEmpty();
        assertThat(resultRepository.findById(ai.getId())).isPresent();

        resultRepository.deleteById(official.getId());
        assertThat(studentParticipationRepository.findAllForPlagiarism(exercise.getId(), 10)).isEmpty();
        assertThat(studentParticipationRepository.findAllForPlagiarism(exercise.getId(), 0)).extracting(StudentParticipation::getId).containsExactly(participation.getId());
    }

    @Test
    void assessmentPublicationUsesOfficialScoreWhenAthenaIsNewer() {
        var course = programmingExerciseUtilService.addCourseWithOneProgrammingExercise();
        var exercise = (ProgrammingExercise) course.getExercises().iterator().next();
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student1");
        var submission = addSubmissionWithResult(participation, REFERENCE_TIME.minusHours(1), REFERENCE_TIME.minusMinutes(30), 80.0);
        var official = resultRepository.findDistinctBySubmissionId(submission.getId()).orElseThrow();
        official.setAssessmentType(AssessmentType.MANUAL);
        resultRepository.save(official);

        var ai = new Result().submission(submission).assessmentType(AssessmentType.AUTOMATIC_ATHENA).rated(true).score(60.0).completionDate(REFERENCE_TIME);
        ai.setExerciseId(exercise.getId());
        ai.setSuccessful(true);
        resultRepository.save(ai);

        assertThat(studentParticipationRepository.findAssessmentPublicationRecipients(exercise.getId())).singleElement()
                .satisfies(recipient -> assertThat(recipient.score()).isEqualTo(80.0));
    }

    @ParameterizedTest
    @CsvSource({ "false", "true" })
    void successfulTextAthenaAssessmentRemainsInCourseGrades(boolean teamExercise) {
        Course course = textExerciseUtilService.addCourseWithOneReleasedTextExercise(TEST_PREFIX + "text-athena");
        TextExercise exercise = (TextExercise) course.getExercises().iterator().next();
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        StudentParticipation participation;
        if (teamExercise) {
            Team team = new Team();
            team.setShortName(TEST_PREFIX + "text-athena");
            team.setExercise(exercise);
            team.addStudents(student);
            team = teamRepository.save(team);
            participation = participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        }
        else {
            participation = participationUtilService.createAndSaveParticipationForExercise(exercise, student.getLogin());
        }
        var submission = addSubmissionWithResult(participation, REFERENCE_TIME.minusHours(1), REFERENCE_TIME.minusMinutes(30), 80.0);
        var result = resultRepository.findDistinctBySubmissionId(submission.getId()).orElseThrow();
        result.setAssessmentType(AssessmentType.AUTOMATIC_ATHENA);
        result.setSuccessful(true);
        resultRepository.save(result);
        assertOfficialGrade(course, exercise, student.getId(), teamExercise);
    }

    private void assertOfficialGrade(Course course, Exercise exercise, long studentId, boolean teamExercise) {
        var courseGrades = teamExercise ? studentParticipationRepository.findTeamGradesByCourseId(course.getId())
                : studentParticipationRepository.findIndividualGradesByCourseId(course.getId());
        var studentGrades = teamExercise ? studentParticipationRepository.findTeamGradesByCourseIdAndStudentId(Set.of(course.getId()), studentId)
                : studentParticipationRepository.findIndividualGradesByCourseIdAndStudentId(Set.of(course.getId()), studentId);
        // The overview publishes manual grades only after the assessment due date.
        var calculationTime = exercise.getAssessmentDueDate() == null ? REFERENCE_TIME : exercise.getAssessmentDueDate().plusSeconds(1);
        var overviewGrades = teamExercise ? studentParticipationRepository.findTeamGradesForCourseOverview(Set.of(exercise.getId()), studentId, calculationTime)
                : studentParticipationRepository.findIndividualGradesForCourseOverview(Set.of(exercise.getId()), studentId, calculationTime);
        assertThat(courseGrades).extracting(CourseGradeScoreDTO::score).containsExactly(80.0);
        assertThat(studentGrades).extracting(CourseGradeScoreDTO::score).containsExactly(80.0);
        assertThat(overviewGrades).extracting(CourseGradeScoreDTO::score).containsExactly(80.0);
    }

    private Submission addSubmissionWithResult(StudentParticipation participation, ZonedDateTime submissionDate, ZonedDateTime completionDate, double score) {
        Submission submission = participation.getExercise() instanceof ProgrammingExercise ? new ProgrammingSubmission() : new TextSubmission();
        submission.setSubmissionDate(submissionDate);
        submission.setSubmitted(true);
        var savedSubmission = participationUtilService.addSubmission(participation, submission);
        participationUtilService.addResultToSubmission(savedSubmission, AssessmentType.MANUAL, null, score, true, completionDate);
        return savedSubmission;
    }

    private void addQuizSubmissionWithResult(StudentParticipation participation, ZonedDateTime submissionDate, ZonedDateTime completionDate, double score) {
        var submission = new QuizSubmission();
        submission.setSubmissionDate(submissionDate);
        submission.setSubmitted(true);
        var savedSubmission = participationUtilService.addSubmission(participation, submission);
        participationUtilService.addResultToSubmission(savedSubmission, AssessmentType.AUTOMATIC, null, score, true, completionDate);
    }
}
