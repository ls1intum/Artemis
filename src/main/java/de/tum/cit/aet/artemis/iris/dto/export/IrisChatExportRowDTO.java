package de.tum.cit.aet.artemis.iris.dto.export;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;

/** One content part in archive order. Null message and part IDs distinguish empty sessions and empty messages. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisChatExportRowDTO(long sessionId, long userId, @Nullable ZonedDateTime creationDate, @Nullable Long messageId, @Nullable ZonedDateTime sentAt,
        @Nullable IrisMessageSender sender, @Nullable Boolean helpful, @Nullable Long partId, @Nullable String content) {
}
