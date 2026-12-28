package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.dto.UserNameRefDTO;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PostReactionDTO(long postId, long id, Long userId, String firstName, String lastName, String login, String emojiId, ZonedDateTime creationDate) {

    /** @return only the identity and display name visible on a reaction */
    public ReactionResponseDTO toResponse() {
        var user = userId == null ? null : new UserNameRefDTO(userId, User.displayName(firstName, lastName, login));
        return new ReactionResponseDTO(id, user, emojiId, creationDate);
    }

}
