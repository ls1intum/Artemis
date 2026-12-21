package de.tum.cit.aet.artemis.hyperion.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;

/**
 * The account that reviewed or edited one pool item, with only the fields of the account that make up a display name.
 *
 * @param itemId    the item
 * @param firstName the account's first name
 * @param lastName  the account's last name
 * @param login     the account's login, the name shown when both names are blank
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolItemUserDTO(long itemId, @Nullable String firstName, @Nullable String lastName, @Nullable String login) {

    /**
     * Returns the account's name as Artemis shows the name of a user.
     *
     * @return the non-blank name parts joined by a space, or the login when there are none
     */
    public @Nullable String name() {
        return User.displayName(firstName, lastName, login);
    }
}
