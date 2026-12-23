package de.tum.cit.aet.artemis.exam.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.assessment.dto.score.ScorePageRequestDTO;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.exam.dto.ExamScoreSummaryDTO.ExamExerciseTotalsDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO.ExerciseResultDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO.StudentResultDTO;

class ExamScoreTableTest {

    private StudentResultDTO attempt(long id, boolean submitted, Double points, Double score) {
        var result = new ExerciseResultDTO(21L, "Design patterns", 10.0, score, points, true);
        return new StudentResultDTO(id, "Ada Lee", null, "ada", "00031", submitted, points, score, null, null, false, null, null, Map.of(12L, result), null, 10.0);
    }

    @Test
    void countsPendingPracticeAttemptsWithoutAddingThemToScoresOrExerciseAverages() {
        var rows = List.of(attempt(1, true, null, null), attempt(1, true, 8.0, 80.0), attempt(2, false, 0.0, 0.0));
        var summary = ExamScoreTable.table(new ExamScoresDTO(77L, "Practice", 20, 4.0, false, List.of(), rows)).summary();
        assertThat(summary.perAttemptMaxima()).isTrue();
        assertThat(summary.buckets()).filteredOn(bucket -> bucket.submitted() && bucket.nonEmpty()).singleElement().satisfies(bucket -> {
            assertThat(bucket.count()).isEqualTo(2);
            assertThat(bucket.points()).containsExactly(8.0);
            assertThat(bucket.scores()).containsExactly(80.0);
            assertThat(bucket.firstGrades()).isEmpty();
        });
        assertThat(summary.exerciseTotals()).containsExactlyInAnyOrder(new ExamExerciseTotalsDTO(12L, 21L, true, true, 2, 1, 8.0),
                new ExamExerciseTotalsDTO(12L, 21L, false, true, 1, 1, 0.0));
    }

    @Test
    void combinesSubmissionStatusRegistrationNumberAndInclusivePercentageBounds() {
        var query = new ScorePageRequestDTO(0, 25, "name", true, "0031", 105.0, 105.0, true, null);
        assertThat(ExamScoreTable.matches(query, attempt(1, true, 10.5, 105.0))).isTrue();
        assertThat(ExamScoreTable.matches(query, attempt(2, false, 10.5, 105.0))).isFalse();
        assertThat(ExamScoreTable.matches(query, attempt(3, true, 10.0, 100.0))).isFalse();
        assertThat(ExamScoreTable.matches(query, attempt(4, true, null, null))).isFalse();
    }

    @Test
    void ordersAssignedExercisePointsAndHandlesPendingAttempts() {
        var pending = attempt(1, true, null, null);
        var scored = attempt(2, true, 8.0, 80.0);
        assertThat(ExamScoreTable.order("exerciseGroupIdToExerciseResult.12.achievedPoints").compare(scored, pending)).isNegative();
        assertThat(ExamScoreTable.order("gradeWithBonus.finalGrade").compare(scored, pending)).isZero();
        assertThatThrownBy(() -> ExamScoreTable.order("exerciseGroupIdToExerciseResult.invalid.achievedPoints")).isInstanceOf(BadRequestAlertException.class);
    }
}
