package de.tum.cit.aet.artemis.course;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.management.ManagementFactory;
import java.time.DayOfWeek;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CoursesForDashboardDTO;
import de.tum.cit.aet.artemis.course.service.CourseStatsService;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;

/** Opt-in measurements. Compare the same fixture on both revisions. Timing is never a CI assertion. */
@EnabledIfEnvironmentVariable(named = "ARTEMIS_RUN_READ_BENCHMARKS", matches = "true")
class CourseReadBenchmarkTest extends AbstractSpringIntegrationIndependentTest {

    private static final String PREFIX = "coursereadbench";

    private static final String DASHBOARD = "/api/course/courses/for-dashboard";

    private static final Logger log = LoggerFactory.getLogger(CourseReadBenchmarkTest.class);

    @Autowired
    private CourseStatsService stats;

    @Autowired
    private StudentParticipationTestRepository participations;

    @Autowired
    private SubmissionTestRepository submissions;

    @ParameterizedTest
    @ValueSource(ints = { 500, 1000 })
    @WithMockUser(username = PREFIX + "student1", roles = "USER")
    void benchmark(int students) throws Exception {
        var users = userUtilService.addUsers(PREFIX, students, 0, 0, 1).stream().filter(user -> user.getLogin().startsWith(PREFIX + "student")).toList();
        assertThat(users).hasSize(students);
        var course = courseUtilService.addEnrolledEmptyCourse(PREFIX);
        course.setMaxComplaintTimeDays(7);
        course.setMaxRequestMoreFeedbackTimeDays(7);
        courseRepository.save(course);
        var end = ZonedDateTime.now().with(DayOfWeek.MONDAY).minusWeeks(1).withHour(12).withMinute(0).withSecond(0).withNano(0);
        Set<Long> ids = new HashSet<>();
        for (int i = 0; i < 34; i++) {
            ids.add(addExercise(course, users, end.minusWeeks(16 - i / 2).plusDays(4), i));
        }

        var meter = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        var reference = request.get(DASHBOARD, HttpStatus.OK, CoursesForDashboardDTO.class);
        var card = reference.courses().stream().filter(c -> c.course().id() == course.getId()).findFirst().orElseThrow();
        assertThat(card.course().exercises()).hasSize(34);
        assertThat(card.participationResults()).hasSize(34);
        var detail = stats.getStatsForDetailView(course, null);
        assertThat(detail.currentMaxAssessments()).isEqualTo(102L * students);
        long late = users.stream().filter(user -> user.getId() % 4 != 0).count();
        for (int i = -3; i < 9; i++) {
            queryInterceptor.startQueryCount();
            long start = System.nanoTime();
            var counts = submissions.countSubmittedParticipationsByExercise(ids);
            long elapsed = System.nanoTime() - start;
            assertThat(queryInterceptor.getQueryCount()).isOne();
            assertThat(counts).hasSize(ids.size()).allSatisfy(row -> {
                assertThat(row.onTime()).isEqualTo(students);
                assertThat(row.late()).isEqualTo(late);
            });
            if (i >= 0) {
                log.info("DASHBOARD_COUNTS,{},{},{}", students, i, elapsed);
            }
        }
        // Rotate the three reads so each occupies every position equally often.
        for (int i = -3; i < 9; i++) {
            for (int position = 0; position < 3; position++) {
                int task = (i + 3 + position) % 3;
                queryInterceptor.startQueryCount();
                long bytes = meter.getCurrentThreadAllocatedBytes();
                long start = System.nanoTime();
                Object response = switch (task) {
                    case 0 -> request.get(DASHBOARD, HttpStatus.OK, CoursesForDashboardDTO.class);
                    case 1 -> stats.getActiveStudents(ids, 0, 17, end);
                    default -> stats.getStatsForDetailView(course, null);
                };
                long elapsed = System.nanoTime() - start;
                long allocated = meter.getCurrentThreadAllocatedBytes() - bytes;
                switch (task) {
                    case 0 -> assertThat(response).isEqualTo(reference);
                    case 1 -> assertThat(response).isEqualTo(Collections.nCopies(17, students));
                    default -> assertThat(response).isEqualTo(detail);
                }
                if (i >= 0) {
                    log.info("COURSE_READ,{},{},{},{},{},{}", students, i, task, queryInterceptor.getQueryCount(), elapsed, allocated);
                }
            }
        }
    }

    private long addExercise(Course course, List<User> users, ZonedDateTime due, int index) {
        var exercise = TextExerciseFactory.generateTextExercise(due.minusDays(6), due, due.plusDays(1), course);
        exercise.setTitle("Weekly problem " + index);
        exercise.setProblemStatement("Explain the architecture of the system, draw a diagram and discuss the trade-offs. ".repeat(120));
        exerciseRepository.save(exercise);
        var entries = new ArrayList<StudentParticipation>();
        for (var user : users) {
            var participation = new StudentParticipation();
            participation.setExercise(exercise);
            participation.setParticipant(user);
            participation.setInitializationState(InitializationState.INITIALIZED);
            entries.add(participation);
        }
        var attempts = new ArrayList<TextSubmission>();
        for (var participation : participations.saveAll(entries)) {
            for (int day = 2; day >= 0; day--) {
                var submission = new TextSubmission();
                submission.setParticipation(participation);
                submission.setSubmissionDate(due.minusDays(day).plusHours(participation.getParticipant().getId() % 4));
                submission.setSubmitted(true);
                attempts.add(submission);
            }
        }
        var results = new ArrayList<Result>();
        for (var submission : submissions.saveAll(attempts)) {
            if (!submission.getSubmissionDate().isBefore(due)) {
                var result = new Result();
                result.setExerciseId(exercise.getId());
                result.setSubmission(submission);
                result.setCompletionDate(submission.getSubmissionDate().plusMinutes(30));
                result.setScore((double) ((submission.getId() + exercise.getId()) % 101));
                result.setAssessmentType(AssessmentType.MANUAL);
                result.setRated(true);
                results.add(result);
            }
        }
        assertThat(resultRepository.saveAll(results)).hasSize(users.size());
        return exercise.getId();
    }
}
