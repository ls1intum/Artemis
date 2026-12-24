package de.tum.cit.aet.artemis.assessment.dto.score;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.dto.CourseGradeInformationDTO.StudentCoursePointsDTO;

/** Independently sorted distributions for the chart, median and standard deviation. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseScoreSummaryDTO(List<Double> includedPoints, List<Double> totalPoints, StudentCoursePointsDTO average, double averageParticipated, double averageSuccessful) {
}
