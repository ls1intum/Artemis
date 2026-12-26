package de.tum.cit.aet.artemis.exercise.participation;

import static org.assertj.core.api.Assertions.assertThat;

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
 * The course-wide and student-specific queries use different strategies to select the relevant rows. The rules
 * are easy to break while reformulating them, so each of them is characterised here:
 * <ul>
 * <li>the latest submission of a participation wins,</li>
 * <li>the latest result of that submission wins,</li>
 * <li>except for quizzes, where the <i>first</i> submission wins.</li>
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
    void shouldNotRestoreAnOlderGradeWhenTheLatestSubmissionHasNoResult() {
        Course course = textExerciseUtilService.addCourseWithOneReleasedTextExercise(TEST_PREFIX + "ungraded");
        var participation = participationUtilService.createAndSaveParticipationForExercise(course.getExercises().iterator().next(), TEST_PREFIX + "student1");
        addSubmissionWithResult(participation, REFERENCE_TIME.minusHours(3), REFERENCE_TIME.minusHours(2), 50.0);
        var latest = new TextSubmission();
        latest.setSubmissionDate(REFERENCE_TIME.minusHours(1));
        latest.setSubmitted(true);
        participationUtilService.addSubmission(participation, latest);

        assertThat(studentParticipationRepository.findIndividualGradesByCourseId(course.getId())).isEmpty();
    }

    @Test
    void shouldNotRestoreAnOlderGradeWhenTheLatestResultIsUnrated() {
        Course course = textExerciseUtilService.addCourseWithOneReleasedTextExercise(TEST_PREFIX + "unrated");
        var participation = participationUtilService.createAndSaveParticipationForExercise(course.getExercises().iterator().next(), TEST_PREFIX + "student1");
        var submission = addSubmissionWithResult(participation, REFERENCE_TIME.minusHours(2), REFERENCE_TIME.minusHours(1), 50.0);
        participationUtilService.addResultToSubmission(submission, AssessmentType.MANUAL, null, 80.0, false, REFERENCE_TIME.minusMinutes(10));

        assertThat(studentParticipationRepository.findIndividualGradesByCourseId(course.getId())).isEmpty();
    }

    @Test
    void shouldKeepDistinctGradesWhenTheLatestResultsHaveTheSameTimestamp() {
        Course course = textExerciseUtilService.addCourseWithOneReleasedTextExercise(TEST_PREFIX + "tied");
        var participation = participationUtilService.createAndSaveParticipationForExercise(course.getExercises().iterator().next(), TEST_PREFIX + "student1");
        var submission = addSubmissionWithResult(participation, REFERENCE_TIME.minusHours(2), REFERENCE_TIME.minusHours(1), 50.0);
        participationUtilService.addResultToSubmission(submission, AssessmentType.MANUAL, null, 80.0, true, REFERENCE_TIME.minusHours(1));

        assertThat(studentParticipationRepository.findIndividualGradesByCourseId(course.getId())).extracting(CourseGradeScoreDTO::score).containsExactlyInAnyOrder(50.0, 80.0);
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
