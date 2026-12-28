package de.tum.cit.aet.artemis.assessment.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.assessment.dto.score.CourseScoreRowDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.CourseScoreSummaryDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScorePageDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScorePageRequestDTO;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeInformationDTO.StudentCoursePointsDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentDTO;

class ScorePageServiceTest {

    private long viewerId = 1L;

    private final AtomicInteger loads = new AtomicInteger();

    private ScorePageService service;

    @BeforeEach
    void setUp() {
        service = new ScorePageService(new LocalDataProviderService(), JsonObjectMapper.get());
    }

    private CourseScoreRowDTO student(int id) {
        var student = new StudentDTO(id, "student" + id, "Ada", "Lee", null, "student" + id + "@example.org");
        double points = 80 + id % 2;
        return new CourseScoreRowDTO(student, new StudentCoursePointsDTO(points, points, 0, Map.of(ExerciseType.TEXT, points)), points, points + 10, 2, 1, false);
    }

    private ScorePageDTO<CourseScoreRowDTO, CourseScoreSummaryDTO> query(String scope, int page, String search, UUID snapshot, int count) {
        var request = new ScorePageRequestDTO(page, 25, "sumPointsPerExerciseType.text", false, search, 80.0, 81.0, null, snapshot);
        return service.page(viewerId, scope, request, CourseScoreRowDTO.class, () -> {
            loads.incrementAndGet();
            return CourseScoreTable.table(IntStream.rangeClosed(1, count).mapToObj(this::student).toList());
        }, row -> CourseScoreTable.matches(request, row), CourseScoreTable.order(request.sort()), Comparator.comparingLong(row -> row.student().id()));
    }

    @Test
    void sortsGloballyAndFiltersBeforePagingWithoutReloadingOrResendingStatistics() {
        var first = query("course:1", 0, null, null, 2200);
        assertThat(first.total()).isEqualTo(2200);
        assertThat(first.rows()).hasSize(25).startsWith(student(1), student(3)).endsWith(student(49));
        assertThat(first.summary().average().overallPoints()).isEqualTo(80.5);
        assertThat(first.summary().includedPoints()).hasSize(2200).isSorted();
        assertThat(first.summary().totalPoints()).startsWith(90.0).endsWith(91.0);

        var second = query("course:1", 1, null, first.snapshot(), 0);
        assertThat(second.rows()).hasSize(25).startsWith(student(51)).doesNotContainAnyElementsOf(first.rows());
        assertThat(second.summary()).isNull();
        var last = query("course:1", 5, "  STUDENT2200@  ", first.snapshot(), 0);
        assertThat(last.page()).isZero();
        assertThat(last.rows()).containsExactly(student(2200));
        assertThat(last.total()).isOne();
        assertThat(loads.get()).isOne();
    }

    @ParameterizedTest
    @ValueSource(ints = { 1, 17, 50, 75, 100 })
    void cachedPagesMatchTheFullTableAcrossBlockBoundaries(int size) {
        var rows = IntStream.rangeClosed(1, 137).mapToObj(this::student).toList();
        var byId = Comparator.comparingLong((CourseScoreRowDTO row) -> row.student().id());
        var first = service.page(viewerId, "course:2", new ScorePageRequestDTO(0, size, "overallPoints", true, null, null, null, null, null), CourseScoreRowDTO.class,
                () -> CourseScoreTable.table(rows), row -> true, CourseScoreTable.order("overallPoints"), byId);
        for (boolean ascending : List.of(true, false)) {
            var order = CourseScoreTable.order("overallPoints");
            var expected = rows.stream().sorted((ascending ? order : order.reversed()).thenComparing(byId)).toList();
            for (int page = 0; page <= 1 + (rows.size() - 1) / size; page++) {
                var request = new ScorePageRequestDTO(page, size, "overallPoints", ascending, null, null, null, null, first.snapshot());
                var next = service.page(viewerId, "course:2", request, CourseScoreRowDTO.class, () -> {
                    throw new AssertionError("Recalculated a cached score table");
                }, row -> CourseScoreTable.matches(request, row), order, byId);
                int from = Math.min(page, (rows.size() - 1) / size) * size;
                assertThat(next.rows()).isEqualTo(expected.subList(from, Math.min(from + size, rows.size())));
                assertThat(next.total()).isEqualTo(rows.size());
                assertThat(next.summary()).isNull();
            }
        }
    }

    @Test
    void sortsActivityAndUncappedPointsIndependentlyOfOverallPoints() {
        var first = student(1);
        var other = new StudentDTO(2L, "student2", "Ben", "Taylor", null, null);
        var second = new CourseScoreRowDTO(other, new StudentCoursePointsDTO(70, 90, 5, Map.of()), 70, 90, 3, 0, false);

        assertThat(CourseScoreTable.order("student.name").compare(first, second)).isNegative();
        assertThat(CourseScoreTable.order("numberOfParticipatedExercises").compare(first, second)).isNegative();
        assertThat(CourseScoreTable.order("numberOfSuccessfulExercises").compare(first, second)).isPositive();
        assertThat(CourseScoreTable.order("presentationPoints").compare(first, second)).isNegative();
        assertThat(CourseScoreTable.order("overallPoints").compare(first, second)).isPositive();
        assertThat(CourseScoreTable.order("overallPointsUncapped").compare(first, second)).isNegative();
        assertThat(CourseScoreTable.order("excessVariantPoints").compare(first, second)).isNegative();
    }

    @Test
    void aSnapshotCanOnlyBeReusedByItsOwnerInTheSameCourseAndUntilTheNextVisit() {
        var first = query("course:1", 0, null, null, 2);
        var otherCourse = query("course:2", 0, null, first.snapshot(), 3);
        assertThat(otherCourse.total()).isEqualTo(3);
        viewerId = 2L;
        var otherUser = query("course:1", 0, null, first.snapshot(), 4);
        assertThat(otherUser.total()).isEqualTo(4);
        assertThat(otherUser.snapshot()).isNotEqualTo(first.snapshot());

        viewerId = 1L;
        assertThat(query("course:1", 0, null, first.snapshot(), 0).total()).isEqualTo(2);
        assertThat(query("course:1", 0, null, null, 0).rows()).isEmpty();
        var reloaded = query("course:1", 0, null, first.snapshot(), 1);
        assertThat(reloaded.total()).isOne();
        assertThat(reloaded.summary()).isNotNull();
        assertThat(reloaded.snapshot()).isNotEqualTo(first.snapshot());
    }
}
