package de.tum.cit.aet.artemis.exercise.dto;

import java.util.Collection;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseGradeInformationDTO(Collection<CourseGradeScoreDTO> gradeScores, Collection<StudentDTO> students, Map<Long, StudentCoursePointsDTO> studentPoints) {

    /** The credited points shown in the instructor's course scores table. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record StudentCoursePointsDTO(double overallPoints, double uncappedPoints, double presentationPoints, Map<ExerciseType, Double> pointsByType) {
    }
}
