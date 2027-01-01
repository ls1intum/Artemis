package de.tum.cit.aet.artemis.communication.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AuthorDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, String name, String imageUrl,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean bot) {

    public AuthorDTO(User user) {
        this(user.getId(), user.getName(), user.getImageUrl(), user.isBot());
    }

    /**
     * Return an AuthorDTO for the User
     *
     * @param user the User entity
     * @return the created AuthorDTO
     * @throws BadRequestAlertException if the user does not exist
     */
    public static AuthorDTO fromUser(User user) {
        return user == null ? null : new AuthorDTO(user);
    }
}
