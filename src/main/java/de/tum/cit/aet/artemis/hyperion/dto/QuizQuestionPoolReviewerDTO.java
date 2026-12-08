package de.tum.cit.aet.artemis.hyperion.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;

/**
 * The instructor who marked one pool item as reviewed, with only the fields of the account that make up a display name.
 *
 * @param itemId    the item
 * @param firstName the reviewer's first name
 * @param lastName  the reviewer's last name
 * @param login     the reviewer's login, the name shown when both names are blank
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolReviewerDTO(long itemId, @Nullable String firstName, @Nullable String lastName, @Nullable String login) {

    /**
     * Returns the reviewer's name as Artemis shows the name of a user.
     *
     * @return the non-blank name parts joined by a space, or the login when there are none
     */
    public @Nullable String name() {
        return User.displayName(firstName, lastName, login);
    }
}
