package de.tum.cit.aet.artemis.exercise.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import io.swagger.v3.oas.annotations.media.Schema;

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
public record CourseWithTeamExercisesDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, Set<TeamExerciseDTO> exercises) implements Serializable {

    /**
     * Projects a course with the exercises a team takes part in.
     *
     * @param courseId       the id of the course
     * @param exercises      the already filtered exercises
     * @param teams          the team by exercise
     * @param participations the team's participation by exercise
     * @return the projected course
     */
    public static CourseWithTeamExercisesDTO of(long courseId, List<TeamExerciseRowDTO> exercises, Map<Long, Team> teams, Map<Long, TeamParticipationDTO> participations) {
        return new CourseWithTeamExercisesDTO(courseId,
                exercises.stream().map(exercise -> TeamExerciseDTO.of(exercise, teams.get(exercise.id()), participations.get(exercise.id()))).collect(Collectors.toSet()));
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
    public record TeamExerciseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, String title,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, implementation = ExerciseType.class) String type, ZonedDateTime releaseDate, ZonedDateTime dueDate,
            List<TeamDTO> teams, List<TeamParticipationDTO> studentParticipations) implements Serializable {

        private static TeamExerciseDTO of(TeamExerciseRowDTO exercise, Team team, @Nullable TeamParticipationDTO participation) {
            return new TeamExerciseDTO(exercise.id(), exercise.title(), exercise.type().getValue(), exercise.releaseDate(), exercise.dueDate(), List.of(TeamDTO.of(team)),
                    participation == null ? List.of() : List.of(participation));
        }
    }
}
