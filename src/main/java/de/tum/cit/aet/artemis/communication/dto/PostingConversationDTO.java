package de.tum.cit.aet.artemis.communication.dto;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.communication.domain.ConversationType;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The conversation of a saved message or answer. A group chat without a name has no title, which is sent as {@code null}.
 */
public record PostingConversationDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable String title, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ConversationType type) {

    static PostingConversationDTO of(PostingConversationRowDTO conversation) {
        return switch (conversation.type()) {
            case "channel" -> new PostingConversationDTO(conversation.id(), conversation.name(), ConversationType.CHANNEL);
            case "groupChat" -> new PostingConversationDTO(conversation.id(), conversation.name(), ConversationType.DIRECT);
            default -> new PostingConversationDTO(conversation.id(), "Chat", ConversationType.DIRECT);
        };
    }
}
