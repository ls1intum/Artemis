package de.tum.cit.aet.artemis.communication.dto;

import java.util.Set;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Data Transfer Object for grouping Forwarded Messages by ID.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ForwardedMessagesGroupDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "ID of the message or answer that forwards the sources") Long id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Set<ForwardedMessageDTO> messages) {

}
