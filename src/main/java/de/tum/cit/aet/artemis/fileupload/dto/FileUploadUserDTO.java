package de.tum.cit.aet.artemis.fileupload.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.util.ServedFileUrl;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO representing user details for file upload contexts (e.g. assessor, note creator).
 *
 * @param id        the ID of the user
 * @param login     the login/username of the user
 * @param name      the full name of the user
 * @param firstName the first name of the user
 * @param lastName  the last name of the user
 * @param imageUrl  the URL to the user's profile image
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FileUploadUserDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String login,
        @Nullable String name, @Nullable String firstName, @Nullable String lastName, @Nullable String imageUrl) {

    /**
     * Factory method to create a {@link FileUploadUserDTO} from a {@link User} entity.
     *
     * @param user the user entity to map, can be null
     * @return the mapped DTO, or null if the input was null
     */
    public static @Nullable FileUploadUserDTO of(@Nullable User user) {
        if (user == null) {
            return null;
        }
        return new FileUploadUserDTO(user.getId(), user.getLogin(), user.getName(), user.getFirstName(), user.getLastName(), user.getImageUrl());
    }

    /**
     * Maps the selected columns of a user.
     *
     * @param id        the id, null if there is no user
     * @param login     the login
     * @param firstName the first name
     * @param lastName  the last name
     * @param imageUrl  the stored profile picture
     * @return the user, or null if there is none
     */
    static @Nullable FileUploadUserDTO of(@Nullable Long id, @Nullable String login, @Nullable String firstName, @Nullable String lastName, @Nullable String imageUrl) {
        return id == null ? null : new FileUploadUserDTO(id, login, User.displayName(firstName, lastName, login), firstName, lastName, ServedFileUrl.profilePicture(id, imageUrl));
    }
}
