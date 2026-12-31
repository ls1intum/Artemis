package de.tum.cit.aet.artemis.exercise.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;

/**
 * The exercises of a course a given team takes part in, together with that team's participation per exercise.
 * <p>
 * The exercises carry no course: the entity payload nested them under {@code course.exercises}, where
 * {@code @JsonIgnoreProperties("course")} stripped the back reference, so the client never received one here either.
 *
 * @param id        the id of the course
 * @param exercises the team exercises of the course the team exists for
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseWithTeamExercisesDTO(Long id, Set<TeamExerciseDTO> exercises) implements Serializable {

    /**
     * Projects a course with the exercises a team takes part in.
     *
     * @param course         the course
     * @param exercises      the already filtered exercises, each carrying the team
     * @param participations the team's participation by exercise
     * @return the projected course
     */
    public static CourseWithTeamExercisesDTO of(Course course, Set<Exercise> exercises, Map<Long, TeamParticipationDTO> participations) {
        return new CourseWithTeamExercisesDTO(course.getId(),
                exercises.stream().map(exercise -> TeamExerciseDTO.of(exercise, participations.get(exercise.getId()))).collect(Collectors.toSet()));
    }

    /**
     * An exercise of the team detail page's participation table.
     *
     * @param id                    the id of the exercise
     * @param title                 the exercise title
     * @param type                  the exercise kind, which the client routes on
     * @param releaseDate           when the exercise was released
     * @param dueDate               the exercise due date
     * @param teams                 the team of this exercise, as a single-element list mirroring the entity payload
     * @param studentParticipations the team's participation in this exercise, as a single-element list
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TeamExerciseDTO(Long id, String title, String type, ZonedDateTime releaseDate, ZonedDateTime dueDate, List<TeamDTO> teams,
            List<TeamParticipationDTO> studentParticipations) implements Serializable {

        /**
         * Projects an exercise with the team the resource set on it.
         *
         * @param exercise      the exercise to project
         * @param participation the team's participation in the exercise, or null if there is none
         * @return the projected exercise
         */
        public static TeamExerciseDTO of(Exercise exercise, @Nullable TeamParticipationDTO participation) {
            List<TeamDTO> teams = Hibernate.isInitialized(exercise.getTeams()) ? exercise.getTeams().stream().map(TeamDTO::of).toList() : List.of();
            List<TeamParticipationDTO> participations = participation == null ? List.of() : List.of(participation);
            return new TeamExerciseDTO(exercise.getId(), exercise.getTitle(), exercise.getType(), exercise.getReleaseDate(), exercise.getDueDate(), teams, participations);
        }
    }
}
