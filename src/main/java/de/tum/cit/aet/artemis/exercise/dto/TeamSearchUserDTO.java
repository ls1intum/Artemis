package de.tum.cit.aet.artemis.exercise.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.config.Constants;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A DTO representing a user returned by searching for a student to add to a team.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TeamSearchUserDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id,
        @NotBlank @Pattern(regexp = Constants.LOGIN_REGEX) @Size(min = 1, max = 50) String login, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
        @Size(max = 50) String firstName, @Size(max = 50) String lastName, @Size(max = 100) String email,
        @Schema(description = "ID of the team that the student has in the exercise. Missing if there is none.") Long assignedTeamId) {

    /** Builds a search result with the student's team in the requested exercise, if assigned. */
    public TeamSearchUserDTO(Long id, String login, String firstName, String lastName, String email, Long assignedTeamId) {
        this(id, login, User.displayName(firstName, lastName, login), firstName, lastName, email, assignedTeamId);
    }
}
