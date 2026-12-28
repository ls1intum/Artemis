package de.tum.cit.aet.artemis.fileupload.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.dto.TeamAssignmentConfigDTO;

/**
 * DTO for the team-assignment settings of a file upload exercise.
 *
 * @param id          the persisted configuration identifier, if present in a response
 * @param minTeamSize the minimum number of students in a team
 * @param maxTeamSize the maximum number of students in a team
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FileUploadTeamAssignmentConfigDTO(@Nullable Long id, @Nullable Integer minTeamSize, @Nullable Integer maxTeamSize) {

    /**
     * Creates a response DTO from a team-assignment configuration.
     *
     * @param config the configuration to map
     * @return the mapped configuration
     */
    public static FileUploadTeamAssignmentConfigDTO of(TeamAssignmentConfigDTO config) {
        return new FileUploadTeamAssignmentConfigDTO(config.id(), config.minTeamSize(), config.maxTeamSize());
    }

    /**
     * Returns the settings of a create or import request.
     * The DTO identifier is intentionally ignored so that requests cannot name an existing configuration.
     *
     * @return the requested team-assignment settings
     */
    public TeamAssignmentConfigDTO toTeamAssignmentConfigDTO() {
        return new TeamAssignmentConfigDTO(null, minTeamSize, maxTeamSize);
    }
}
