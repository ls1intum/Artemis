package de.tum.cit.aet.artemis.exam.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.BonusStrategy;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO.ExerciseGroupDTO;

/** Unfiltered exam statistics. No student identifiers or individual exercise assignments. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamScoreSummaryDTO(Long examId, String title, Integer maxPoints, Double averagePointsAchieved, Boolean hasSecondCorrectionAndStarted,
        List<ExerciseGroupDTO> exerciseGroups, boolean perAttemptMaxima, @Nullable BonusStrategy bonusStrategy, @Nullable Integer presentationScoreThreshold, boolean plagiarism,
        boolean bonusPlagiarism, List<ExamScoreBucketDTO> buckets, List<ExamExerciseTotalsDTO> exerciseTotals) {

    /** Independently sorted distributions. Pending practice attempts count towards attendance only. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExamScoreBucketDTO(boolean submitted, boolean passed, boolean nonEmpty, int count, List<Double> points, List<Double> scores, List<Double> firstPoints,
            List<String> grades, List<String> firstGrades, List<String> finalGrades) {
    }

    /** Counts distinguish assigned exercises from those with a completed score. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExamExerciseTotalsDTO(long groupId, long exerciseId, boolean submitted, boolean nonEmpty, int count, int scored, double points) {
    }
}
