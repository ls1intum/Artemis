package de.tum.cit.aet.artemis.communication.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;

/**
 * A DTO representing a course's responsible user, i.e., a person to report misconduct to.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ResponsibleUserDTO(String name, String email) {

    /**
     * Creates the DTO from the columns selected by a query, since the display name is not a column.
     *
     * @param login     the login of the user
     * @param firstName the first name of the user
     * @param lastName  the last name of the user
     * @param email     the email address of the user
     */
    public ResponsibleUserDTO(String login, String firstName, String lastName, String email) {
        this(User.displayName(firstName, lastName, login), email);
    }
}
