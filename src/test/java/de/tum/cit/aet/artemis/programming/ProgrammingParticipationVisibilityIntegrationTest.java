package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.StringJoiner;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.test.context.support.WithMockUser;

import tools.jackson.databind.JsonNode;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;

/**
 * Pins who sees which result and which feedback of a programming participation at which point in time.
 * <p>
 * Every line of an expected table is one viewer. Its columns are the endpoint for the latest result, the endpoint for all results, the endpoint for the latest result alone and
 * the lookup by repository name. A cell holds the status and the visible results: the assessment type, the visible feedback and the numbers of passed and visible tests.
 * {@code named} means that the response identifies the participant, {@code staff} that it contains the grading instructions of the exercise.
 */
class ProgrammingParticipationVisibilityIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "progpartvisibility";

    private static final String PARTICIPATIONS_URL = "/api/programming/programming-exercise-participations";

    private static final String GRADING_INSTRUCTIONS = "Rubric for assessors";

    private static final List<String> VIEWERS = List.of("student1", "student2", "tutor1", "editor1", "instructor1");

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private TeamRepository teamRepository;

    private ProgrammingExercise exercise;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 3, 1, 1, 2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void beforeTheStartOfTheExercise() throws Exception {
        createCourseExercise(1, 5, null);
        var participation = addParticipation("student1");
        addResults(participation, AssessmentType.AUTOMATIC);

        assertVisibility(participation,
                """
                        student1: 403 | 403 | 200 AUTOMATIC[always, test1=passed]1/1 named | 403
                        student2: 403 | 403 | 403 | 403
                        tutor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 403
                        editor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 403
                        instructor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 403
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void beforeTheDueDate() throws Exception {
        createCourseExercise(-5, 1, null);
        var participation = addParticipation("student1");
        addResults(participation, AssessmentType.AUTOMATIC);

        assertVisibility(participation,
                """
                        student1: 200 AUTOMATIC[always, test1=passed]1/1 named | 200 AUTOMATIC[always, test1=passed]1/1 named | 200 AUTOMATIC[always, test1=passed]1/1 named | 200 named
                        student2: 403 | 403 | 403 | 403
                        tutor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        editor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        instructor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void afterTheDueDateWhileAnotherStudentCanStillSubmit() throws Exception {
        createCourseExercise(-5, -2, -1);
        var participation = addParticipation("student1");
        addResults(participation, AssessmentType.AUTOMATIC, AssessmentType.SEMI_AUTOMATIC);
        setIndividualDueDate(addParticipation("student2"), 1);

        assertVisibility(participation,
                """
                        student1: 200 SEMI_AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 AUTOMATIC[always, test1=passed]1/1 SEMI_AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 SEMI_AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 named
                        student2: 403 | 403 | 403 | 403
                        tutor1: 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        editor1: 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        instructor1: 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void beforeTheIndividualDueDateOfTheOwner() throws Exception {
        createCourseExercise(-5, -2, -1);
        var participation = addParticipation("student1");
        addResults(participation, AssessmentType.AUTOMATIC, AssessmentType.SEMI_AUTOMATIC);
        setIndividualDueDate(participation, 1);

        assertVisibility(participation,
                """
                        student1: 200 SEMI_AUTOMATIC[always, test1=passed]1/1 named | 200 AUTOMATIC[always, test1=passed]1/1 SEMI_AUTOMATIC[always, test1=passed]1/1 named | 200 SEMI_AUTOMATIC[always, test1=passed]1/1 named | 200 named
                        student2: 403 | 403 | 403 | 403
                        tutor1: 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        editor1: 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        instructor1: 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void afterTheDueDateWithoutTestNames() throws Exception {
        createCourseExercise(-5, -2, null);
        exercise.setShowTestNamesToStudents(false);
        exercise = programmingExerciseRepository.save(exercise);
        var participation = addParticipation("student1");
        addResults(participation, AssessmentType.AUTOMATIC);

        assertVisibility(participation,
                """
                        student1: 200 AUTOMATIC[always, late, unnamed=failed, unnamed=passed]1/2 named | 200 AUTOMATIC[always, late, unnamed=failed, unnamed=passed]1/2 named | 200 AUTOMATIC[always, late, unnamed=failed, unnamed=passed]1/2 named | 200 named
                        student2: 403 | 403 | 403 | 403
                        tutor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        editor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        instructor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void beforeTheAssessmentDueDate() throws Exception {
        createCourseExercise(-5, -2, 1);
        var participation = addParticipation("student1");
        addResults(participation, AssessmentType.AUTOMATIC, AssessmentType.SEMI_AUTOMATIC);

        assertVisibility(participation,
                """
                        student1: 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 named
                        student2: 403 | 403 | 403 | 403
                        tutor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        editor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        instructor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void afterTheAssessmentDueDate() throws Exception {
        createCourseExercise(-5, -2, -1);
        var participation = addParticipation("student1");
        addResults(participation, AssessmentType.AUTOMATIC, AssessmentType.SEMI_AUTOMATIC);

        assertVisibility(participation,
                """
                        student1: 200 SEMI_AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 SEMI_AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 SEMI_AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 named
                        student2: 403 | 403 | 403 | 403
                        tutor1: 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        editor1: 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        instructor1: 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void athenaFeedbackBeforeTheAssessmentDueDate() throws Exception {
        createCourseExercise(-5, 1, 2);
        var participation = addParticipation("student1");
        addResults(participation, AssessmentType.AUTOMATIC, AssessmentType.AUTOMATIC_ATHENA);

        assertVisibility(participation,
                """
                        student1: 200 AUTOMATIC[always, test1=passed]1/1 AUTOMATIC_ATHENA[test1=passed]1/1 named | 200 AUTOMATIC[always, test1=passed]1/1 AUTOMATIC_ATHENA[test1=passed]1/1 named | 200 AUTOMATIC_ATHENA[test1=passed]1/1 named | 200 named
                        student2: 403 | 403 | 403 | 403
                        tutor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 AUTOMATIC_ATHENA[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 AUTOMATIC_ATHENA[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC_ATHENA[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        editor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 AUTOMATIC_ATHENA[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 AUTOMATIC_ATHENA[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC_ATHENA[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        instructor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 AUTOMATIC_ATHENA[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 AUTOMATIC_ATHENA[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC_ATHENA[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whileABuildIsRunning() throws Exception {
        createCourseExercise(-5, 1, null);
        var participation = addParticipation("student1");
        addResults(participation, AssessmentType.AUTOMATIC, AssessmentType.AUTOMATIC);
        var runningBuild = resultRepository.findAllBySubmissionParticipationExerciseId(exercise.getId()).stream()
                .max((first, second) -> Long.compare(first.getId(), second.getId())).orElseThrow();
        runningBuild.setCompletionDate(null);
        resultRepository.save(runningBuild);

        assertVisibility(participation,
                """
                        student1: 200 AUTOMATIC[always, test1=passed]1/1 named | 200 AUTOMATIC[always, test1=passed]1/1 named | 200 AUTOMATIC[always, test1=passed]1/1 named | 200 named
                        student2: 403 | 403 | 403 | 403
                        tutor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        editor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        instructor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void participationOfATeam() throws Exception {
        createCourseExercise(-5, -2, -1);
        exercise.setMode(ExerciseMode.TEAM);
        exercise = programmingExerciseRepository.save(exercise);
        var team = new Team();
        team.setName("Student team");
        team.setShortName(TEST_PREFIX + "team");
        team.setExercise(exercise);
        // student1 and student3 are the members, student2 is a student of another team
        team.addStudents(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        team.addStudents(userUtilService.getUserByLogin(TEST_PREFIX + "student3"));
        team = teamRepository.save(team);
        var participation = participationUtilService.addTeamParticipationForProgrammingExercise(exercise, team);
        addResults(participation, AssessmentType.AUTOMATIC, AssessmentType.SEMI_AUTOMATIC);

        assertVisibility(participation, List.of("student1", "student2", "student3", "tutor1", "editor1", "instructor1"),
                """
                        student1: 200 SEMI_AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 SEMI_AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 SEMI_AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 named
                        student2: 403 | 403 | 403 | 403
                        student3: 200 SEMI_AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 SEMI_AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 SEMI_AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 named
                        tutor1: 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        editor1: 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        instructor1: 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 SEMI_AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceParticipation() throws Exception {
        createCourseExercise(-5, -2, null);
        var participation = addParticipation("student1");
        addResults(participation, AssessmentType.AUTOMATIC);
        participation.setPracticeMode(true);
        programmingExerciseStudentParticipationRepository.save(participation);

        assertVisibility(participation,
                """
                        student1: 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 named
                        student2: 403 | 403 | 403 | 403
                        tutor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        editor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        instructor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void duringTheExam() throws Exception {
        createExamExercise(1);
        var participation = addParticipation("student1");
        addResults(participation, AssessmentType.AUTOMATIC);

        assertVisibility(participation,
                """
                        student1: 200 AUTOMATIC[test1=passed]1/1 named | 200 AUTOMATIC[test1=passed]1/1 named | 200 AUTOMATIC[test1=passed]1/1 named | 200 named
                        student2: 403 | 403 | 403 | 403
                        tutor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        editor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        instructor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void afterTheExamBeforeThePublicationOfTheResults() throws Exception {
        createExamExercise(4);
        var participation = addParticipation("student1");
        addResults(participation, AssessmentType.AUTOMATIC, AssessmentType.SEMI_AUTOMATIC);

        assertVisibility(participation, """
                student1: 200 named | 200 named | 200 nothing | 200 named
                student2: 403 | 403 | 403 | 403
                tutor1: 200 staff | 200 staff | 200 nothing | 403
                editor1: 200 staff | 200 staff | 200 nothing | 403
                instructor1: 200 named staff | 200 named staff | 200 nothing | 200 named
                """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void afterThePublicationOfTheExamResults() throws Exception {
        createExamExercise(11);
        var participation = addParticipation("student1");
        addResults(participation, AssessmentType.AUTOMATIC, AssessmentType.SEMI_AUTOMATIC);

        assertVisibility(participation,
                """
                        student1: 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 named
                        student2: 403 | 403 | 403 | 403
                        tutor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        editor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        instructor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void duringAPracticeExam() throws Exception {
        var participation = addPracticeExamParticipation(false);
        addResults(participation, AssessmentType.AUTOMATIC);

        assertVisibility(participation,
                """
                        student1: 200 AUTOMATIC[test1=passed]1/1 named | 200 AUTOMATIC[test1=passed]1/1 named | 200 AUTOMATIC[test1=passed]1/1 named | 200 named
                        student2: 403 | 403 | 403 | 403
                        tutor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        editor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        instructor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void afterTheSubmissionOfAPracticeExam() throws Exception {
        var participation = addPracticeExamParticipation(true);
        addResults(participation, AssessmentType.AUTOMATIC);

        assertVisibility(participation,
                """
                        student1: 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 AUTOMATIC[always, late, test1=passed, test3=failed]1/2 named | 200 named
                        student2: 403 | 403 | 403 | 403
                        tutor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        editor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        instructor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRunOfAnExam() throws Exception {
        createExamExercise(1);
        Exam exam = exercise.getExerciseGroup().getExam();
        studentExamRepository.save(examUtilService.generateTestRunForInstructor(exam, userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"), List.of(exercise)));
        var participation = addParticipation("instructor1");
        assertThat(participation.isTestRun()).isTrue();
        addResults(participation, AssessmentType.AUTOMATIC, AssessmentType.SEMI_AUTOMATIC);

        // instructor1 conducts the test run and sees what a student sees, instructor2 assesses it
        assertVisibility(participation, List.of("student1", "tutor1", "editor1", "instructor1", "instructor2"),
                """
                        student1: 403 | 403 | 403 | 403
                        tutor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        editor1: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 staff | 403
                        instructor1: 200 AUTOMATIC[always, test1=passed]1/1 named staff | 200 AUTOMATIC[always, test1=passed]1/1 named staff | 200 AUTOMATIC[always, test1=passed]1/1 named staff | 200 named
                        instructor2: 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 AUTOMATIC[always, late, never, test1=passed, test2=invisible, test3=failed]0/0 named staff | 200 named
                        """);
    }

    private void createCourseExercise(int startInDays, int dueInDays, Integer assessmentDueInDays) {
        var course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndTestCases(TEST_PREFIX);
        exercise = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class);
        exercise.setReleaseDate(ZonedDateTime.now().minusDays(6));
        exercise.setStartDate(ZonedDateTime.now().plusDays(startInDays));
        exercise.setDueDate(ZonedDateTime.now().plusDays(dueInDays));
        exercise.setAssessmentDueDate(assessmentDueInDays == null ? null : ZonedDateTime.now().plusDays(assessmentDueInDays));
        saveExercise();
    }

    private void createExamExercise(int hoursSinceStart) {
        var start = ZonedDateTime.now().minusHours(hoursSinceStart);
        exercise = programmingExerciseUtilService.addEnrolledCourseExamExerciseGroupWithProgrammingExerciseAndExamDates(start.minusHours(1), start, start.plusHours(2),
                start.plusHours(10), TEST_PREFIX + "student1", 2 * 60 * 60, TEST_PREFIX);
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(exercise);
        saveExercise();
    }

    private ProgrammingExerciseStudentParticipation addPracticeExamParticipation(boolean submitted) {
        createExamExercise(1);
        Exam exam = exercise.getExerciseGroup().getExam();
        // An exam cannot change its mode while it has student exams.
        studentExamRepository.deleteAll(studentExamRepository.findByExamId(exam.getId()));
        exam.setExamMode(ExamMode.PRACTICE);
        exam = examRepository.save(exam);
        var participation = addParticipation("student1");
        StudentExam studentExam = examUtilService.addStudentExamWithUser(exam, TEST_PREFIX + "student1");
        studentExam.addExercise(exercise);
        studentExam.setStudentParticipations(Set.of(participation));
        studentExam.setStartedAndStartDate(ZonedDateTime.now().minusMinutes(30));
        studentExam.setSubmitted(submitted);
        studentExamRepository.saveWithStartAndHandIn(studentExam);
        return participation;
    }

    private void saveExercise() {
        exercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        exercise.setShowTestNamesToStudents(true);
        exercise.setGradingInstructions(GRADING_INSTRUCTIONS);
        exercise = programmingExerciseRepository.save(exercise);
    }

    private ProgrammingExerciseStudentParticipation addParticipation(String login) {
        return participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + login);
    }

    private void setIndividualDueDate(ProgrammingExerciseStudentParticipation participation, int dueInDays) {
        participation.setIndividualDueDate(ZonedDateTime.now().plusDays(dueInDays));
        programmingExerciseStudentParticipationRepository.save(participation);
    }

    /** Adds one submission with one result of each given type. Every result has stored feedback and the feedback of three tests, with all three kinds of visibility. */
    private void addResults(ProgrammingExerciseStudentParticipation participation, AssessmentType... assessmentTypes) {
        Submission submission = participationUtilService.addSubmission(participation, ParticipationFactory.generateProgrammingSubmission(true));
        List<ProgrammingExerciseTestCase> testCases = programmingExerciseUtilService.addTestCasesToProgrammingExercise(exercise);
        testCases.get(1).setVisibility(Visibility.NEVER);
        testCaseRepository.save(testCases.get(1));
        for (int round = 0; round < assessmentTypes.length; round++) {
            Result result = participationUtilService.addResultToSubmission(assessmentTypes[round], ZonedDateTime.now().minusMinutes(10 - round), submission, TEST_PREFIX + "tutor1",
                    new ArrayList<>(
                            List.of(storedFeedback("always", Visibility.ALWAYS), storedFeedback("late", Visibility.AFTER_DUE_DATE), storedFeedback("never", Visibility.NEVER))));
            participationUtilService.addTestCaseFeedbackToResult(result, testCases.get(0), true, "passed");
            participationUtilService.addTestCaseFeedbackToResult(result, testCases.get(1), true, "invisible");
            participationUtilService.addTestCaseFeedbackToResult(result, testCases.get(2), false, "failed");
        }
    }

    private static Feedback storedFeedback(String text, Visibility visibility) {
        return new Feedback().type(FeedbackType.MANUAL_UNREFERENCED).credits(1.0).detailText(text).visibility(visibility);
    }

    private void assertVisibility(ProgrammingExerciseStudentParticipation participation, String expected) throws Exception {
        assertVisibility(participation, VIEWERS, expected);
    }

    private void assertVisibility(ProgrammingExerciseStudentParticipation participation, List<String> viewers, String expected) throws Exception {
        String url = PARTICIPATIONS_URL + "/" + participation.getId();
        String repositoryUri = participation.getRepositoryUri();
        String repositoryName = repositoryUri.substring(repositoryUri.lastIndexOf('/') + 1).replace(".git", "");
        var actual = new StringBuilder();
        for (String viewer : viewers) {
            userUtilService.changeUser(TEST_PREFIX + viewer);
            var row = new StringJoiner(" | ", viewer + ": ", "\n");
            row.add(describe(url + "/student-participation-with-latest-result-and-feedbacks"));
            row.add(describe(url + "/student-participation-with-all-results"));
            row.add(describe(url + "/latest-result-with-feedbacks"));
            row.add(describe(PARTICIPATIONS_URL + "?repoName=" + repositoryName));
            actual.append(row);
        }
        assertThat(actual.toString()).isEqualTo(expected);
    }

    private String describe(String url) throws Exception {
        MockHttpServletResponse response = request.performMvcRequest(get(url)).andReturn().getResponse();
        String body = response.getContentAsString();
        if (response.getStatus() != 200 || body.isEmpty()) {
            return response.getStatus() + (response.getStatus() == 200 ? " nothing" : "");
        }
        JsonNode json = objectMapper.readTree(body);
        var description = new StringJoiner(" ").add("200");
        List<String> results = new ArrayList<>();
        if (json.has("feedbacks") || json.has("assessmentType")) {
            results.add(describeResult(json));
        }
        json.path("submissions").forEach(submission -> submission.path("results").forEach(result -> results.add(describeResult(result))));
        results.stream().sorted().forEach(description::add);
        if (body.contains("participantIdentifier")) {
            description.add("named");
        }
        if (body.contains(GRADING_INSTRUCTIONS)) {
            description.add("staff");
        }
        return description.toString();
    }

    private static String describeResult(JsonNode result) {
        List<String> feedback = StreamSupport.stream(result.path("feedbacks").spliterator(), false).map(item -> {
            String text = item.path("detailText").asString("");
            return item.has("testCase") ? item.path("testCase").path("testName").asString("unnamed") + "=" + text : text;
        }).sorted().toList();
        return result.path("assessmentType").asString("") + feedback + result.path("passedTestCaseCount").asInt(-1) + "/" + result.path("testCaseCount").asInt(-1);
    }
}
