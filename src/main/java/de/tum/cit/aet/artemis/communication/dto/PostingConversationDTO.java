package de.tum.cit.aet.artemis.communication.dto;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.communication.domain.ConversationType;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.communication.domain.conversation.GroupChat;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The conversation of a saved message or answer. A group chat without a name has no title, which is sent as {@code null}.
 */
public record PostingConversationDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable String title, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ConversationType type) {

    public PostingConversationDTO(Conversation conversation) {
        this(conversation.getId(), determineTitle(conversation), determineType(conversation));
    }

    private static String determineTitle(Conversation conversation) {
        if (conversation instanceof Channel) {
            return ((Channel) conversation).getName();
        }
        else if (conversation instanceof GroupChat) {
            return ((GroupChat) conversation).getName();
        }
        else {
            return "Chat";
        }
    }

    private static ConversationType determineType(Conversation conversation) {
        if (conversation instanceof Channel) {
            return ConversationType.CHANNEL;
        }
        else {
            return ConversationType.DIRECT;
        }
    }
}
