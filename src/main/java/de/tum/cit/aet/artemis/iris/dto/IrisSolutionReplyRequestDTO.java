package de.tum.cit.aet.artemis.iris.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;

/**
 * The client sends it with a message while an offer is open, so the server knows without searching the history that the message answers it.
 *
 * @param offerMessageId the message with the offer
 * @param choice         the clicked button; null for a typed reply, whose choice Iris reads from the text
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSolutionReplyRequestDTO(@NotNull @Positive Long offerMessageId, @Nullable IrisSolutionChoice choice) {
}
