package de.tum.cit.aet.artemis.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.assessment.service.CourseScoreCalculationService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CoursesForDashboardDTO;
import de.tum.cit.aet.artemis.course.service.CourseService;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.conduction.StudentExamForConductionDTO;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exam.util.SubmitStudentExamRequests;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.notification.domain.CourseNotification;
import de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationStatus;
import de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationStatusType;
import de.tum.cit.aet.artemis.notification.test_repository.CourseNotificationTestRepository;
import de.tum.cit.aet.artemis.notification.test_repository.UserCourseNotificationStatusTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class DatabaseQueryCountTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "databasequerycount";

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private CourseNotificationTestRepository notificationRepository;

    @Autowired
    private UserCourseNotificationStatusTestRepository statusRepository;

    @Autowired
    private CourseService courseService;

    @Autowired
    private CourseScoreCalculationService scores;

    @Autowired
    private ParticipationUtilService participations;

    @Autowired
    private StudentParticipationTestRepository studentParticipations;

    @Autowired
    private ExerciseService exerciseService;

    private static final int NUMBER_OF_TUTORS = 1;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, 2, NUMBER_OF_TUTORS, 0, 0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetAllCoursesForDashboardRealisticQueryCount() throws Exception {
        // Tests the amount of DB calls for a 'realistic' call to courses/for-dashboard. We should aim to maintain or lower the amount of DB calls, and be aware if they increase
        // TODO: add team exercises, do not make all quizzes active
        // TODO: add 1. tutorial groups with a 2. tutorial group configuration, 3. competencies and 4. prerequisites and make sure those are not loaded in the database
        var courses = courseUtilService.createEnrolledCoursesWithExercisesAndLecturesAndLectureUnits(TEST_PREFIX, true, true, NUMBER_OF_TUTORS);

        for (int i = 0; i < 4; i++) {
            courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        }
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var other = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var active = courses.getFirst();
        for (var status : List.of(UserCourseNotificationStatusType.UNSEEN, UserCourseNotificationStatusType.SEEN)) {
            var notification = notificationRepository.save(new CourseNotification(active, (short) 1, ZonedDateTime.now(), ZonedDateTime.now().plusDays(1)));
            statusRepository.save(new UserCourseNotificationStatus(notification, student, status));
            statusRepository.save(new UserCourseNotificationStatus(notification, other, UserCourseNotificationStatusType.UNSEEN));
        }
        var dashboard = assertThatDb(() -> request.get("/api/course/courses/for-dashboard", HttpStatus.OK, CoursesForDashboardDTO.class)).hasBeenCalledAtMostTimes(8);
        assertThat(dashboard.courses()).hasSize(5).allSatisfy(entry -> assertThat(entry.courseNotificationCount()).isEqualTo(entry.course().id() == active.getId() ? 1L : 0L));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void dashboardReadsTeamAssignmentsOnceAcrossCourses() throws Exception {
        for (int i = 0; i < 6; i++) {
            var course = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("team exercise " + i, TEST_PREFIX);
            var exercise = ExerciseUtilService.getFirstExerciseWithType(course, TextExercise.class);
            exercise.setMode(ExerciseMode.TEAM);
            exerciseRepository.save(exercise);
        }
        var dashboard = assertThatDb(() -> request.get("/api/course/courses/for-dashboard", HttpStatus.OK, CoursesForDashboardDTO.class)).hasBeenCalledAtMostTimes(9);
        assertThat(dashboard.courses()).hasSize(6);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void dashboardMatchesTheEntityResponseForGradedWorkAcrossCourses() {
        for (int i = 0; i < 3; i++) {
            var course = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Graded exercise " + i, TEST_PREFIX);
            var exercise = ExerciseUtilService.getFirstExerciseWithType(course, TextExercise.class);
            exercise.setDueDate(ZonedDateTime.now().minusHours(2));
            exercise.setAssessmentDueDate(ZonedDateTime.now().minusHours(1));
            exercise.setProblemStatement("Large statement".repeat(200));
            exercise.setGradingInstructions("For assessors");
            exercise.setExampleSolution("Published example");
            exercise.setExampleSolutionPublicationDate(ZonedDateTime.now().minusMinutes(5));
            exerciseRepository.save(exercise);
            var participation = participations.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student1");
            participations.createSubmissionAndResult(participation, 80, true);
        }
        var viewer = userTestRepository.getUserWithCourseRolesAndAuthorities();
        var projected = assertThatDb(() -> courseService.findAllForDashboardWithExercisesForUser(viewer)).hasBeenCalledAtMostTimes(3);
        assertThat(projected).hasSize(3);
        var reference = courseRepository.findAllForDashboardWhereUserHasAnyRole(viewer.getId(), ZonedDateTime.now());
        for (var course : reference) {
            var exercises = exerciseRepository.findByCourseIdIn(Set.of(course.getId()));
            course.setExercises(exercises);
            var rows = studentParticipations.getAllParticipationsOfUserInExercises(viewer, exercises, false);
            exercises.forEach(exercise -> {
                exerciseService.filterExerciseForCourseDashboard(exercise, rows, true);
                exercise.filterSensitiveInformation();
            });
            course.setLectures(Set.of());
            course.setExams(Set.of());
            var expected = scores.getScoresAndParticipationResults(course, null, viewer.getId(), 0, Map.of());
            var actual = projected.stream().filter(candidate -> candidate.getId().equals(course.getId())).findFirst().orElseThrow();
            var response = scores.getScoresAndParticipationResults(actual, null, viewer.getId(), 0, Map.of());
            assertThat(response.participationResults()).singleElement().satisfies(result -> assertThat(result.score()).isEqualTo(80.0));
            assertThat(response.totalScores().studentScores().absoluteScore()).isPositive();
            assertThat(response).isEqualTo(expected);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceExamQueryCount() throws Exception {
        Course course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        StudentExam studentExam = examUtilService.addStudentExamForActiveExamWithUser(course, TEST_PREFIX + "student1");

        // Measured, and pinned at the measured value so a new query fails the build rather than being absorbed by slack.
        assertThatDb(() -> startWorkingOnExam(studentExam)).hasBeenCalledAtMostTimes(6);
        assertThatDb(() -> submitExam(studentExam)).hasBeenCalledAtMostTimes(2);
    }

    private StudentExamForConductionDTO startWorkingOnExam(StudentExam studentExam) throws Exception {
        return request.postWithResponseBody("/api/exam/courses/" + studentExam.getExam().getCourse().getId() + "/exams/" + studentExam.getExam().getId() + "/student-exams/"
                + studentExam.getId() + "/conduction", null, StudentExamForConductionDTO.class, HttpStatus.OK);
    }

    private Void submitExam(StudentExam studentExam) throws Exception {
        request.postWithoutLocation("/api/exam/courses/" + studentExam.getExam().getCourse().getId() + "/exams/" + studentExam.getExam().getId() + "/student-exams/submit",
                SubmitStudentExamRequests.of(studentExam), HttpStatus.OK, null);
        return null;
    }
}
