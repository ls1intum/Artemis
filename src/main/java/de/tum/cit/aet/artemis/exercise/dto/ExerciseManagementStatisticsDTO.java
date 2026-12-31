package de.tum.cit.aet.artemis.exercise.dto;

import java.util.Arrays;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseManagementStatisticsDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) double averageScoreOfExercise,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) double maxPointsOfExercise,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "How many participants have a score in each step of ten percent, the lowest step first.") int[] scoreDistribution,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int numberOfExerciseScores, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long numberOfParticipations,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long numberOfStudentsOrTeamsInCourse, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long numberOfPosts,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long numberOfResolvedPosts) {

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ExerciseManagementStatisticsDTO that)) {
            return false;
        }
        return Double.compare(averageScoreOfExercise, that.averageScoreOfExercise) == 0 && Double.compare(maxPointsOfExercise, that.maxPointsOfExercise) == 0
                && Arrays.equals(scoreDistribution, that.scoreDistribution) && numberOfExerciseScores == that.numberOfExerciseScores
                && numberOfParticipations == that.numberOfParticipations && numberOfStudentsOrTeamsInCourse == that.numberOfStudentsOrTeamsInCourse
                && numberOfPosts == that.numberOfPosts && numberOfResolvedPosts == that.numberOfResolvedPosts;
    }

    @Override
    public int hashCode() {
        return Objects.hash(averageScoreOfExercise, maxPointsOfExercise, Arrays.hashCode(scoreDistribution), numberOfExerciseScores, numberOfParticipations,
                numberOfStudentsOrTeamsInCourse, numberOfPosts, numberOfResolvedPosts);
    }

    @Override
    public String toString() {
        return "ExerciseManagementStatisticsDTO[averageScoreOfExercise=" + averageScoreOfExercise + ", maxPointsOfExercise=" + maxPointsOfExercise + ", scoreDistribution="
                + Arrays.toString(scoreDistribution) + ", numberOfExerciseScores=" + numberOfExerciseScores + ", numberOfParticipations=" + numberOfParticipations
                + ", numberOfStudentsOrTeamsInCourse=" + numberOfStudentsOrTeamsInCourse + ", numberOfPosts=" + numberOfPosts + ", numberOfResolvedPosts=" + numberOfResolvedPosts
                + "]";
    }
}
