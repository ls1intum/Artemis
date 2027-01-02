package de.tum.cit.aet.artemis.admin.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseManagementStatisticsDTO(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "The average score in percent, 0 without any rated score.") Double averageScoreOfCourse,
        @ArraySchema(arraySchema = @Schema(description = "The exercises that have a score, in the order of their release dates. Absent if there are none.")) @Nullable List<CourseStatisticsAverageScore> averageScoresOfExercises) {
}
