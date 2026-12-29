package de.tum.cit.aet.artemis.course.dto;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.dto.TeamAssignmentConfigDTO;

/**
 * Course management data together with its exercises.
 *
 * @param course    the course settings
 * @param exercises the exercises visible to the requesting tutor
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseWithExercisesDTO(@JsonUnwrapped CourseManagementDTO course, @JsonIgnoreProperties("course") Set<CourseManagementExerciseDTO> exercises) {

    /**
     * Maps the already authorized and fetched course graph.
     *
     * @param course                the course with its exercises
     * @param teamAssignmentConfigs the team assignment configurations of its team exercises by the id of the exercise
     * @return the course with its exercises
     */
    public static CourseWithExercisesDTO of(Course course, Map<Long, TeamAssignmentConfigDTO> teamAssignmentConfigs) {
        return new CourseWithExercisesDTO(CourseManagementDTO.of(course),
                course.getExercises().stream().map(exercise -> CourseManagementExerciseDTO.of(exercise, teamAssignmentConfigs.get(exercise.getId()))).collect(Collectors.toSet()));
    }
}
