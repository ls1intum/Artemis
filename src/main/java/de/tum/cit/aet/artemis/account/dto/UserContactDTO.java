package de.tum.cit.aet.artemis.account.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.util.ServedFileUrl;

/**
 * The columns of a user that the lists of members and the searches for users show. Selected by the queries of the user repository, the endpoints map it to their own response.
 *
 * @param id                 the user id
 * @param login              the login
 * @param firstName          the first name
 * @param lastName           the last name
 * @param email              the email address
 * @param registrationNumber the registration number as stored
 * @param imageUrl           the stored reference of the profile picture, see {@link #profilePictureUrl()}
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record UserContactDTO(Long id, String login, @Nullable String firstName, @Nullable String lastName, @Nullable String email, @Nullable String registrationNumber,
        @Nullable String imageUrl) {

    /**
     * @return the display name, see {@link User#displayName}
     */
    public String name() {
        return User.displayName(firstName, lastName, login);
    }

    /**
     * @return the path the profile picture is served under
     */
    public @Nullable String profilePictureUrl() {
        return ServedFileUrl.profilePicture(id, imageUrl);
    }
}
