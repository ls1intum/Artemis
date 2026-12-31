package de.tum.cit.aet.artemis.exercise.dto;

import java.util.Collection;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseGradeInformationDTO(Collection<CourseGradeScoreDTO> gradeScores, Collection<StudentDTO> students, Map<Long, StudentCoursePointsDTO> studentPoints,
        Map<Long, Double> featureBonusPoints) {

    /** The credited points shown in the instructor's course scores table. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record StudentCoursePointsDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) double overallPoints,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) double uncappedPoints, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) double presentationPoints,
            Map<ExerciseType, Double> pointsByType) {
    }
}
