package de.tum.cit.aet.artemis.communication.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Payload of the websocket message that tells the other sessions of a user which conversations the user has just read.
 *
 * @param conversationIds the ids of the conversations that were marked as read
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ConversationReadDTO(List<Long> conversationIds) {

    public ConversationReadDTO {
        conversationIds = conversationIds == null ? List.of() : List.copyOf(conversationIds);
    }
}
