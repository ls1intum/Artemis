package de.tum.cit.aet.artemis.assessment.dto.score;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.dto.CourseGradeInformationDTO.StudentCoursePointsDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentDTO;

/** No per-exercise grades are needed to display the instructor table. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseScoreRowDTO(StudentDTO student, StudentCoursePointsDTO points, double score, double totalPoints, int participated, int successful, boolean plagiarism) {
}
