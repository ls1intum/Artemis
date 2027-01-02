package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.core.util.CourseUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.ActiveCourseDTO;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.ExamUserTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;
import io.micrometer.core.instrument.MeterRegistry;

class MetricsBeanTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "metricsbeans";

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private MetricsBean metricsBean;

    @Autowired
    private CourseUtilService courseUtilService;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private QuizExerciseUtilService quizExerciseUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private UserTestRepository userRepository;

    @Autowired
    private UserCourseRoleTestRepository userCourseRoleTestRepository;

    @Autowired
    private ExamUserTestRepository examUserRepository;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @BeforeEach
    void setUpMetricsTest() {
        SecurityUtils.setAuthorizationObject();

    }

    @Test
    void testMetricsSetupPreservesExistingExamAndExerciseDates() {
        var course = courseUtilService.createCourse();
        var future = ZonedDateTime.now().plusDays(2).withNano(0);
        var exam = examUtilService.addExam(course, future, future.plusDays(1), future.plusDays(2));
        var exercise = textExerciseUtilService.createIndividualTextExercise(course, future, future.plusHours(1), future.plusDays(1), future.plusDays(2));

        // Simulate the next metrics test starting while another test's fixtures remain in the shared database.
        setUpMetricsTest();
        metricsBean.updatePublicArtemisMetrics();
        metricsBean.recalculateMetrics();

        var persistedExam = examRepository.findByIdElseThrow(exam.getId());
        assertThat(persistedExam.getStartDate().toInstant()).isEqualTo(exam.getStartDate().toInstant());
        assertThat(persistedExam.getEndDate().toInstant()).isEqualTo(exam.getEndDate().toInstant());
        var persistedExercise = exerciseRepository.findByIdElseThrow(exercise.getId());
        assertThat(persistedExercise.getReleaseDate().toInstant()).isEqualTo(exercise.getReleaseDate().toInstant());
        assertThat(persistedExercise.getStartDate().toInstant()).isEqualTo(exercise.getStartDate().toInstant());
        assertThat(persistedExercise.getDueDate().toInstant()).isEqualTo(exercise.getDueDate().toInstant());
    }

    @Test
    void testPublicMetricsUpdatedWhenTriggered() {
        metricsBean.updatePublicArtemisMetrics();
        var courseCountBefore = courseRepository.count();
        userUtilService.addUsers(TEST_PREFIX, 3, 0, 0, 0);
        courseUtilService.createCourse();

        // This is still the old value because the update function has not been called yet
        assertMetricEquals(courseCountBefore, "artemis.statistics.public.courses");

        metricsBean.updatePublicArtemisMetrics();

        // After the update: the course is returned
        assertMetricEquals(courseCountBefore + 1, "artemis.statistics.public.courses");
    }

    @Test
    void testPublicMetricsActiveUsers() {
        var users = userUtilService.addUsers(TEST_PREFIX + "active", 3, 0, 0, 0);

        var course1 = textExerciseUtilService.addEnrolledCourseWithOneFinishedTextExercise(TEST_PREFIX);

        var textExercise = ExerciseUtilService.getFirstExerciseWithType(course1, TextExercise.class);
        textExercise.setStartDate(ZonedDateTime.now().minusDays(40));

        metricsBean.updatePublicArtemisMetrics();
        double baselineActive1Day = getMetricValue("artemis.statistics.public.active_users", "period", "1");
        double baselineActive7Days = getMetricValue("artemis.statistics.public.active_users", "period", "7");
        double baselineActive14Days = getMetricValue("artemis.statistics.public.active_users", "period", "14");
        double baselineActive30Days = getMetricValue("artemis.statistics.public.active_users", "period", "30");

        var result1 = participationUtilService.createParticipationSubmissionAndResult(textExercise.getId(), users.getFirst(), 10.0, 0.0, 50, true);
        result1.getSubmission().setSubmissionDate(ZonedDateTime.now().minusMinutes(10));
        submissionRepository.save(result1.getSubmission());

        var result2 = participationUtilService.createParticipationSubmissionAndResult(textExercise.getId(), users.get(1), 10.0, 0.0, 50, true);
        result2.getSubmission().setSubmissionDate(ZonedDateTime.now().minusDays(5));
        submissionRepository.save(result2.getSubmission());

        var result3 = participationUtilService.createParticipationSubmissionAndResult(textExercise.getId(), users.get(2), 10.0, 0.0, 50, true);
        result3.getSubmission().setSubmissionDate(ZonedDateTime.now().minusDays(20));
        submissionRepository.save(result3.getSubmission());

        metricsBean.updatePublicArtemisMetrics();

        assertMetricEquals(baselineActive1Day + 1, "artemis.statistics.public.active_users", "period", "1");
        assertMetricEquals(baselineActive7Days + 2, "artemis.statistics.public.active_users", "period", "7");
        assertMetricEquals(baselineActive14Days + 2, "artemis.statistics.public.active_users", "period", "14");
        assertMetricEquals(baselineActive30Days + 3, "artemis.statistics.public.active_users", "period", "30");
    }

    @Test
    void testPublicMetricsCourses() {
        var activeCourse = courseUtilService.createCourse();
        activateCourse(activeCourse);
        courseRepository.save(activeCourse);

        var inactiveCourse = courseUtilService.createCourse();
        inactiveCourse.setStartDate(ZonedDateTime.now().minusDays(2));
        inactiveCourse.setEndDate(ZonedDateTime.now().minusDays(1));
        courseRepository.save(inactiveCourse);

        metricsBean.updatePublicArtemisMetrics();

        long totalNumberOfCourses = courseRepository.count();
        long numberOfActiveCourses = countActiveCourses();

        // Assert that there is at least one non-active course in the database so that the values returned from the metrics are different
        assertThat(numberOfActiveCourses).isNotEqualTo(totalNumberOfCourses);

        assertMetricEquals(totalNumberOfCourses, "artemis.statistics.public.courses");
        assertMetricEquals(numberOfActiveCourses, "artemis.statistics.public.active_courses");
    }

    @Test
    void testPublicMetricsFilterTestCourses() {
        var activeCourse = courseUtilService.createCourse();
        activateCourse(activeCourse);
        courseRepository.save(activeCourse);

        var testCourse = courseUtilService.createCourse();
        activateCourse(testCourse);
        testCourse.setTestCourse(true);
        courseRepository.save(testCourse);

        metricsBean.updatePublicArtemisMetrics();

        long totalNumberOfCourses = courseRepository.count();
        long numberOfActiveCourses = countActiveCourses();

        assertMetricEquals(totalNumberOfCourses, "artemis.statistics.public.courses");
        assertMetricEquals(numberOfActiveCourses, "artemis.statistics.public.active_courses");
    }

    private long countActiveCourses() {
        final Set<ActiveCourseDTO> activeCourses = courseRepository.findAllActiveWithoutTestCourses(ZonedDateTime.now());
        return activeCourses.size();
    }

    @Test
    void testPublicMetricsExams() {
        var users = userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);
        var courseWithActiveExam = courseUtilService.createCourse();
        courseWithActiveExam = examUtilService.createCourseWithExamAndExerciseGroupAndExercises(courseWithActiveExam, users.getFirst());
        var activeExam = examRepository.findByCourseId(courseWithActiveExam.getId()).getFirst();
        activeExam.setStartDate(ZonedDateTime.now().minusDays(1));
        activeExam.setEndDate(ZonedDateTime.now().plusDays(1));
        examRepository.save(activeExam);

        var courseWithInactiveExam = courseUtilService.createCourse();
        courseWithInactiveExam = examUtilService.createCourseWithExamAndExerciseGroupAndExercises(courseWithInactiveExam, users.getFirst());
        var inactiveExam = examRepository.findByCourseId(courseWithInactiveExam.getId()).getFirst();
        inactiveExam.setStartDate(ZonedDateTime.now().minusDays(2));
        inactiveExam.setEndDate(ZonedDateTime.now().minusDays(1));
        examRepository.save(inactiveExam);

        metricsBean.updatePublicArtemisMetrics();

        long totalNumberOfExams = examRepository.count();
        long numberOfActiveExams = examRepository.countAllActiveExams(ZonedDateTime.now());

        // Assert that there is at least one non-active exam in the database so that the values returned from the metrics are different
        assertThat(numberOfActiveExams).isNotEqualTo(totalNumberOfExams);

        assertMetricEquals(totalNumberOfExams, "artemis.statistics.public.exams");
        assertMetricEquals(numberOfActiveExams, "artemis.statistics.public.active_exams");
    }

    @Test
    void testPublicMetricsCourseAndExamStudents() {
        var users = userUtilService.addUsers(TEST_PREFIX, 3, 0, 0, 0);

        var course1 = courseUtilService.createCourse();
        course1.setTitle("Course 1");
        course1.setSemester("SS23");
        course1 = courseRepository.save(course1);
        var exam1 = examUtilService.addExamWithModellingAndTextAndFileUploadAndQuizAndEmptyGroup(course1);
        exam1.setStartDate(ZonedDateTime.now().minusMinutes(1));
        exam1.setTitle("exam" + UUID.randomUUID());
        examRepository.save(exam1);
        examUtilService.addStudentExamWithUser(exam1, users.getFirst());
        examUtilService.addStudentExamWithUser(exam1, users.get(1));

        var course2 = courseUtilService.createCourse();
        course2.setSemester("WS 2023/24");
        course2 = courseRepository.save(course2);
        var exam2 = examUtilService.addExamWithModellingAndTextAndFileUploadAndQuizAndEmptyGroup(course2);
        exam2.setTitle("exam" + UUID.randomUUID());
        exam2.setStartDate(ZonedDateTime.now().minusMinutes(1));
        examRepository.save(exam2);
        examUtilService.addStudentExamWithUser(exam2, users.getFirst());

        userUtilService.enrollUserInCourse(users.getFirst(), course1, CourseRole.STUDENT);
        userUtilService.enrollUserInCourse(users.get(1), course1, CourseRole.STUDENT);
        userUtilService.enrollUserInCourse(users.get(2), course1, CourseRole.STUDENT);
        userUtilService.enrollUserInCourse(users.get(2), course2, CourseRole.STUDENT);

        metricsBean.updatePublicArtemisMetrics();

        String course1Id = Long.toString(course1.getId());
        String course2Id = Long.toString(course2.getId());

        assertMetricEquals(3, "artemis.statistics.public.course_students", "courseId", course1Id, "courseName", course1.getTitle(), "semester", "SS23");
        assertMetricEquals(1, "artemis.statistics.public.course_students", "courseId", course2Id, "courseName", course2.getTitle(), "semester", "WS 2023/24");

        assertMetricEquals(2, "artemis.statistics.public.exam_students", "courseId", course1Id, "courseName", course1.getTitle(), "examId", Long.toString(exam1.getId()),
                "examName", exam1.getTitle(), "semester", "SS23");
        assertMetricEquals(1, "artemis.statistics.public.exam_students", "courseId", course2Id, "examId", Long.toString(exam2.getId()), "examName", exam2.getTitle(), "semester",
                "WS 2023/24");
    }

    @Test
    void testPublicMetricsExercises() {
        metricsBean.updatePublicArtemisMetrics();
        double baselineActiveQuizzes = getMetricValue("artemis.statistics.public.active_exercises", "exerciseType", ExerciseType.QUIZ.toString());
        double baselineActiveTexts = getMetricValue("artemis.statistics.public.active_exercises", "exerciseType", ExerciseType.TEXT.toString());
        double baselineQuizzes = getMetricValue("artemis.statistics.public.exercises", "exerciseType", ExerciseType.QUIZ.toString());
        double baselineTexts = getMetricValue("artemis.statistics.public.exercises", "exerciseType", ExerciseType.TEXT.toString());

        var course1 = courseUtilService.createCourse();
        // Active quiz
        course1.addExercises(exerciseRepository
                .save(QuizExerciseFactory.generateQuizExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(1), QuizMode.SYNCHRONIZED, course1)));
        // Not active quiz (in past)
        course1.addExercises(exerciseRepository
                .save(QuizExerciseFactory.generateQuizExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().minusHours(1), QuizMode.SYNCHRONIZED, course1)));

        // Active text exercise
        course1.addExercises(exerciseRepository.save(
                textExerciseUtilService.createIndividualTextExercise(course1, ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(1), ZonedDateTime.now().plusDays(1))));
        // Not active text exercise (in future)
        course1.addExercises(exerciseRepository.save(
                textExerciseUtilService.createIndividualTextExercise(course1, ZonedDateTime.now().plusDays(1), ZonedDateTime.now().plusDays(2), ZonedDateTime.now().plusDays(3))));

        courseRepository.save(course1);

        metricsBean.updatePublicArtemisMetrics();

        assertMetricEquals(baselineActiveQuizzes + 1, "artemis.statistics.public.active_exercises", "exerciseType", ExerciseType.QUIZ.toString());
        assertMetricEquals(baselineActiveTexts + 1, "artemis.statistics.public.active_exercises", "exerciseType", ExerciseType.TEXT.toString());

        assertMetricEquals(baselineQuizzes + 2, "artemis.statistics.public.exercises", "exerciseType", ExerciseType.QUIZ.toString());
        assertMetricEquals(baselineTexts + 2, "artemis.statistics.public.exercises", "exerciseType", ExerciseType.TEXT.toString());
    }

    @Test
    void testPrometheusMetricsExercises() {
        var users = userUtilService.addUsers(TEST_PREFIX, 6, 0, 0, 0);
        metricsBean.calculateActiveUserMetrics();
        metricsBean.recalculateMetrics();
        double baselineQuizDueCount = getMetricValue("artemis.scheduled.exercises.due.count", "exerciseType", ExerciseType.QUIZ.toString(), "range", "15");
        double baselineQuizDueStudents = getMetricValue("artemis.scheduled.exercises.due.student_multiplier", "exerciseType", ExerciseType.QUIZ.toString(), "range", "15");
        double baselineQuizDueActiveStudents = getMetricValue("artemis.scheduled.exercises.due.student_multiplier.active.14", "exerciseType", ExerciseType.QUIZ.toString(), "range",
                "15");
        double baselineQuizReleaseCount = getMetricValue("artemis.scheduled.exercises.release.count", "exerciseType", ExerciseType.QUIZ.toString(), "range", "15");
        double baselineQuizReleaseStudents = getMetricValue("artemis.scheduled.exercises.release.student_multiplier", "exerciseType", ExerciseType.QUIZ.toString(), "range", "15");
        double baselineQuizReleaseActiveStudents = getMetricValue("artemis.scheduled.exercises.release.student_multiplier.active.14", "exerciseType", ExerciseType.QUIZ.toString(),
                "range", "15");
        double baselineTextReleaseCount = getMetricValue("artemis.scheduled.exercises.release.count", "exerciseType", ExerciseType.TEXT.toString(), "range", "15");

        // 3 in course 1
        var course1 = courseUtilService.createCourse();
        userUtilService.enrollUserInCourse(users.getFirst(), course1, CourseRole.STUDENT);
        userUtilService.enrollUserInCourse(users.get(1), course1, CourseRole.STUDENT);
        userUtilService.enrollUserInCourse(users.get(2), course1, CourseRole.STUDENT);

        course1.addExercises(exerciseRepository
                .save(QuizExerciseFactory.generateQuizExercise(ZonedDateTime.now().plusMinutes(5), ZonedDateTime.now().plusMinutes(55), QuizMode.SYNCHRONIZED, course1)));
        course1.addExercises(exerciseRepository
                .save(QuizExerciseFactory.generateQuizExercise(ZonedDateTime.now().plusMinutes(1), ZonedDateTime.now().plusMinutes(3), QuizMode.SYNCHRONIZED, course1)));
        course1.addExercises(exerciseRepository
                .save(textExerciseUtilService.createIndividualTextExercise(course1, ZonedDateTime.now().plusMinutes(1), ZonedDateTime.now().plusMinutes(12), null)));
        courseRepository.save(course1);

        metricsBean.recalculateMetrics();

        // Only one of the two quizzes ends in the next 15 minutes
        assertMetricEquals(baselineQuizDueCount + 1, "artemis.scheduled.exercises.due.count", "exerciseType", ExerciseType.QUIZ.toString(), "range", "15");
        assertMetricEquals(baselineQuizDueStudents + 3, "artemis.scheduled.exercises.due.student_multiplier", "exerciseType", ExerciseType.QUIZ.toString(), "range", "15");

        // No active users
        assertMetricEquals(baselineQuizDueActiveStudents, "artemis.scheduled.exercises.due.student_multiplier.active.14", "exerciseType", ExerciseType.QUIZ.toString(), "range",
                "15");

        // Add activity to user
        quizExerciseUtilService.saveQuizSubmission(ExerciseUtilService.getFirstExerciseWithType(course1, QuizExercise.class), ParticipationFactory.generateQuizSubmission(true),
                users.getFirst().getLogin());

        // We have to first refresh the active users and then the metrics to ensure the data is updated correctly
        metricsBean.calculateActiveUserMetrics();
        metricsBean.recalculateMetrics();

        // Should now have one active user
        assertMetricEquals(baselineQuizDueActiveStudents + 1, "artemis.scheduled.exercises.due.student_multiplier.active.14", "exerciseType", ExerciseType.QUIZ.toString(), "range",
                "15");

        // Two quizzes are released within the next 15 minutes, but have the same users (-> Users are only counted once)
        assertMetricEquals(baselineQuizReleaseCount + 2, "artemis.scheduled.exercises.release.count", "exerciseType", ExerciseType.QUIZ.toString(), "range", "15");
        assertMetricEquals(baselineQuizReleaseStudents + 3, "artemis.scheduled.exercises.release.student_multiplier", "exerciseType", ExerciseType.QUIZ.toString(), "range", "15");

        // Add activity to another user
        quizExerciseUtilService.saveQuizSubmission(ExerciseUtilService.getFirstExerciseWithType(course1, QuizExercise.class), ParticipationFactory.generateQuizSubmission(true),
                users.get(1).getLogin());

        // We have to first refresh the active users and then the metrics to ensure the data is updated correctly
        metricsBean.calculateActiveUserMetrics();
        metricsBean.recalculateMetrics();

        // Should now have two active users
        assertMetricEquals(baselineQuizReleaseActiveStudents + 2, "artemis.scheduled.exercises.release.student_multiplier.active.14", "exerciseType", ExerciseType.QUIZ.toString(),
                "range", "15");

        var course2 = courseUtilService.createCourse();
        userUtilService.enrollUserInCourse(users.get(3), course2, CourseRole.STUDENT);
        userUtilService.enrollUserInCourse(users.get(4), course2, CourseRole.STUDENT);
        userUtilService.enrollUserInCourse(users.get(5), course2, CourseRole.STUDENT);
        course2.addExercises(
                exerciseRepository.save(QuizExerciseFactory.generateQuizExercise(ZonedDateTime.now(), ZonedDateTime.now().plusMinutes(3), QuizMode.SYNCHRONIZED, course2)));
        courseRepository.save(course2);

        metricsBean.recalculateMetrics();

        // 2 quizzes end within the next 15 minutes, and are in two different courses -> 6 different users in total
        assertMetricEquals(baselineQuizDueCount + 2, "artemis.scheduled.exercises.due.count", "exerciseType", ExerciseType.QUIZ.toString(), "range", "15");
        assertMetricEquals(baselineQuizDueStudents + 6, "artemis.scheduled.exercises.due.student_multiplier", "exerciseType", ExerciseType.QUIZ.toString(), "range", "15");

        // One text exercise is released within the next 30 minutes
        assertMetricEquals(baselineTextReleaseCount + 1, "artemis.scheduled.exercises.release.count", "exerciseType", ExerciseType.TEXT.toString(), "range", "15");
    }

    @Test
    void testPrometheusMetricsExams() {
        // Capture baseline metric values before creating test data
        metricsBean.recalculateMetrics();
        double baselineReleaseCount = getMetricValue("artemis.scheduled.exams.release.count", "range", "15");
        double baselineReleaseStudents = getMetricValue("artemis.scheduled.exams.release.student_multiplier", "range", "15");
        double baselineDueCount = getMetricValue("artemis.scheduled.exams.due.count", "range", "15");
        double baselineDueStudents = getMetricValue("artemis.scheduled.exams.due.student_multiplier", "range", "15");
        double baselineExerciseDueCount = getMetricValue("artemis.scheduled.exercises.due.count", "exerciseType", ExerciseType.QUIZ.toString(), "range", "15");

        var users = userUtilService.addUsers(TEST_PREFIX, 3, 0, 0, 0);
        var course = courseUtilService.createCourse();
        var exam1 = examUtilService.addExam(course, ZonedDateTime.now(), ZonedDateTime.now().plusMinutes(2), ZonedDateTime.now().plusMinutes(10));
        var registeredExamUser1 = new ExamUser();
        registeredExamUser1.setUser(users.getFirst());
        registeredExamUser1.setExam(exam1);
        registeredExamUser1 = examUserRepository.save(registeredExamUser1);
        exam1.addExamUser(registeredExamUser1);

        var registeredExamUser2 = new ExamUser();
        registeredExamUser2.setUser(users.get(1));
        registeredExamUser2.setExam(exam1);
        registeredExamUser2 = examUserRepository.save(registeredExamUser2);
        exam1.addExamUser(registeredExamUser2);

        exam1 = examRepository.save(exam1);

        examUtilService.addExerciseGroupsAndExercisesToExam(exam1, false);
        courseRepository.save(course);

        var exam2 = examUtilService.addExam(course, ZonedDateTime.now(), ZonedDateTime.now().plusMinutes(5), ZonedDateTime.now().plusMinutes(12));
        var registeredExamUser3 = new ExamUser();
        registeredExamUser3.setUser(users.getFirst());
        registeredExamUser3.setExam(exam2);
        registeredExamUser3 = examUserRepository.save(registeredExamUser3);
        exam2.addExamUser(registeredExamUser3);

        exam2 = examRepository.save(exam2);

        examUtilService.addExerciseGroupsAndExercisesToExam(exam2, false);
        courseRepository.save(course);

        metricsBean.recalculateMetrics();

        // Two exams start within the next 15 minutes, but have the same users (-> Users are only counted once)
        assertMetricEquals(baselineReleaseCount + 2, "artemis.scheduled.exams.release.count", "range", "15");
        assertMetricEquals(baselineReleaseStudents + 2, "artemis.scheduled.exams.release.student_multiplier", "range", "15");

        // Two exams ends within the next 120 minutes
        assertMetricEquals(baselineDueCount + 2, "artemis.scheduled.exams.due.count", "range", "15");
        assertMetricEquals(baselineDueStudents + 2, "artemis.scheduled.exams.due.student_multiplier", "range", "15"); // 2 + 1 students are registered for the exam, but they are
                                                                                                                      // duplicated users

        var registeredExamUser4 = new ExamUser();
        registeredExamUser4.setUser(users.get(2));
        registeredExamUser4.setExam(exam2);
        registeredExamUser4 = examUserRepository.save(registeredExamUser4);
        exam2.addExamUser(registeredExamUser4);

        examRepository.save(exam2);

        metricsBean.recalculateMetrics();

        // Two exams start within the next 15 minutes, but have the same users (-> Users are only counted once)
        assertMetricEquals(baselineReleaseCount + 2, "artemis.scheduled.exams.release.count", "range", "15");
        assertMetricEquals(baselineReleaseStudents + 2 + 1, "artemis.scheduled.exams.release.student_multiplier", "range", "15");

        // Exam exercises are not returned in the exercises metrics
        assertMetricEquals(baselineExerciseDueCount + 0, "artemis.scheduled.exercises.due.count", "exerciseType", ExerciseType.QUIZ.toString(), "range", "15");
    }

    @Test
    void testEnsureCourseInformationIsSet() {
        var course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        course.setTitle(null);
        course.setShortName("metricCourseShort");
        course.setSemester("SS23");

        courseRepository.save(course);

        metricsBean.updatePublicArtemisMetrics();

        var metricValue = meterRegistry.get("artemis.statistics.public.course_students").tags("semester", "SS23", "courseName", "CoursemetricCourseShort").gauge().value();
        assertThat(metricValue).isGreaterThan(0L);
    }

    private void assertMetricEquals(double expectedValue, String metricName, String... tags) {
        var gauge = meterRegistry.get(metricName).tags(tags).gauge();
        assertThat(gauge.value()).isEqualTo(expectedValue);
    }

    private double getMetricValue(String metricName, String... tags) {
        try {
            return meterRegistry.get(metricName).tags(tags).gauge().value();
        }
        catch (Exception e) {
            // If metric doesn't exist yet, return 0
            return 0.0;
        }
    }

    private void activateCourse(final Course course) {
        course.setStartDate(ZonedDateTime.now().minusDays(1));
        course.setEndDate(ZonedDateTime.now().plusDays(1));
    }
}
