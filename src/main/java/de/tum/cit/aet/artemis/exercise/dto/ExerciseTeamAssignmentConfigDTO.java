package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The team assignment configuration of one of several exercises, with the exercise it belongs to. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseTeamAssignmentConfigDTO(long exerciseId, Long id, Integer minTeamSize, Integer maxTeamSize) {

    public TeamAssignmentConfigDTO toConfiguration() {
        return new TeamAssignmentConfigDTO(id, minTeamSize, maxTeamSize);
    }
}
