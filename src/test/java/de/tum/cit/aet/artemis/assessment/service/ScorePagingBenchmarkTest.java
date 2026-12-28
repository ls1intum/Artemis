package de.tum.cit.aet.artemis.assessment.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.function.BiPredicate;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.assessment.dto.score.CourseScoreRowDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScorePageRequestDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO.ExerciseResultDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO.StudentResultDTO;
import de.tum.cit.aet.artemis.exam.service.ExamScoreTable;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeInformationDTO.StudentCoursePointsDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentDTO;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

/** Isolate snapshot retrieval, decoding and ordering from grade calculation and HTTP authorization. */
@EnabledIfEnvironmentVariable(named = "ARTEMIS_RUN_READ_BENCHMARKS", matches = "true")
class ScorePagingBenchmarkTest extends AbstractSpringIntegrationIndependentTest {

    private static final Logger log = LoggerFactory.getLogger(ScorePagingBenchmarkTest.class);

    @Autowired
    private ScorePageService service;

    @ParameterizedTest
    @ValueSource(ints = { 500, 1000 })
    void benchmark(int students) {
        var exams = new ArrayList<StudentResultDTO>();
        var courses = new ArrayList<CourseScoreRowDTO>();
        for (long id = 1; id <= students; id++) {
            String login = "student" + (10000 + id);
            var student = new StudentDTO(id, login, "Test", "Student" + id, "Test Student" + id, "r" + id, login + "@example.invalid");
            var results = new HashMap<Long, ExerciseResultDTO>();
            double sum = 0;
            for (long exercise = 1; exercise <= 10; exercise++) {
                double points = (17 * exercise + 3 * id) % 11;
                sum += points;
                results.put(exercise, new ExerciseResultDTO(exercise, "Exam exercise " + exercise, 10.0, points * 10, points, true));
            }
            exams.add(new StudentResultDTO(id, student.name(), student.email(), login, student.registrationNumber(), true, sum, sum, "3.0", null, sum >= 50, null, null, results,
                    null, 100.0));
            var byType = new EnumMap<ExerciseType, Double>(ExerciseType.class);
            for (var type : ExerciseType.values()) {
                byType.put(type, sum / 5);
            }
            courses.add(new CourseScoreRowDTO(student, new StudentCoursePointsDTO(sum, sum, 0.0, byType), sum, sum, 50, 21, false));
        }
        measure("exam", exams, StudentResultDTO.class, "login", ExamScoreTable.order("login"), Comparator.comparingLong(StudentResultDTO::userId),
                (request, row) -> ExamScoreTable.matches(request, row, 2));
        measure("course", courses, CourseScoreRowDTO.class, "student.login", CourseScoreTable.order("student.login"), Comparator.comparingLong(row -> row.student().id()),
                CourseScoreTable::matches);
    }

    private <T> void measure(String name, List<T> rows, Class<T> type, String sort, Comparator<T> order, Comparator<T> tie, BiPredicate<ScorePageRequestDTO, T> matches) {
        String scope = name + ":" + rows.size();
        var first = service.page(1L, scope, new ScorePageRequestDTO(0, 50, sort, true, null, null, null, null, null), type, () -> new ScorePageService.Table<>(rows, "ready"),
                row -> true, order, tie);
        var meter = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        for (int i = -5; i < 12; i++) {
            int page = (i + 5) % (rows.size() / 50);
            var request = new ScorePageRequestDTO(page, 50, sort, true, null, null, null, null, first.snapshot());
            queryInterceptor.startQueryCount();
            long bytes = meter.getCurrentThreadAllocatedBytes();
            long cpu = meter.getCurrentThreadCpuTime();
            long start = System.nanoTime();
            var response = service.page(1L, scope, request, type, () -> {
                throw new AssertionError("Recalculated a cached score table");
            }, row -> matches.test(request, row), order, tie);
            long elapsed = System.nanoTime() - start;
            long cost = meter.getCurrentThreadCpuTime() - cpu;
            long allocated = meter.getCurrentThreadAllocatedBytes() - bytes;
            assertThat(response.rows()).isEqualTo(rows.subList(page * 50, page * 50 + 50));
            assertThat(response.summary()).isNull();
            assertThat(queryInterceptor.getQueryCount()).isZero();
            if (i >= 0) {
                log.info("SCORE_PAGE,{},{},{},{},{},{}", name, rows.size(), i, elapsed, cost, allocated);
            }
        }
    }
}
