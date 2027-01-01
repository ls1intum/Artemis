package de.tum.cit.aet.artemis.exercise.dto;

import java.io.Serializable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A member of a team as the team management pages render it: the team's students and its owning tutor.
 * <p>
 * The registration number is only present where course staff manages the teams, see {@link #ofWithRegistrationNumber(User)}.
 *
 * @param id                        the id of the user
 * @param login                     the login, which the client matches against the logged-in user and the import conflict sets
 * @param name                      the display name
 * @param firstName                 the first name, written to the team export file
 * @param lastName                  the last name, written to the team export file
 * @param email                     the email, shown in the students table and behind the tutor's mailto link
 * @param visibleRegistrationNumber the registration number, only for course staff
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TeamMemberDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String login,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name, String firstName, String lastName, String email, String visibleRegistrationNumber)
        implements Serializable {

    /**
     * Converts a {@link User} into a {@link TeamMemberDTO} without the registration number.
     *
     * @param user the user to convert (may be {@code null})
     * @return the converted DTO, or {@code null} if the input was {@code null}
     */
    public static TeamMemberDTO of(User user) {
        if (user == null) {
            return null;
        }
        return new TeamMemberDTO(user.getId(), user.getLogin(), user.getName(), user.getFirstName(), user.getLastName(), user.getEmail(), null);
    }

    /**
     * Converts a {@link User} into a {@link TeamMemberDTO} with the registration number, which only course staff may see.
     *
     * @param user the user to convert
     * @return the converted DTO
     */
    public static TeamMemberDTO ofWithRegistrationNumber(User user) {
        return new TeamMemberDTO(user.getId(), user.getLogin(), user.getName(), user.getFirstName(), user.getLastName(), user.getEmail(), user.getRegistrationNumber());
    }
}
