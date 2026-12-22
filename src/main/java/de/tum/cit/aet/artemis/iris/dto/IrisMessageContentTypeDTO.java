package de.tum.cit.aet.artemis.iris.dto;

import java.util.Optional;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.core.JacksonException;

import de.tum.cit.aet.artemis.iris.domain.message.IrisJsonMessageContent;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageContent;

/** Read only the discriminator before deserializing a structured message's type-specific fields. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisMessageContentTypeDTO(@Nullable String type) {

    /**
     * Reads the discriminator of a structured message content.
     *
     * @param content the message content
     * @return the type of a JSON content, or {@code null} for any other content
     */
    public static @Nullable String typeOf(IrisMessageContent content) {
        if (!(content instanceof IrisJsonMessageContent json)) {
            return null;
        }
        try {
            var header = json.readAs(IrisMessageContentTypeDTO.class);
            return header == null ? null : header.type();
        }
        catch (JacksonException ignored) {
            return null;
        }
    }

    public static Optional<IrisJsonMessageContent> find(IrisMessage message, String type) {
        return message.getContent().stream().filter(content -> type.equals(typeOf(content))).map(IrisJsonMessageContent.class::cast).findFirst();
    }
}
