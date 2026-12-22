package de.tum.cit.aet.artemis.iris.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;

/** Structured assistant content bound to the exercise in which the choice was offered. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSolutionOfferDTO(String type, IrisChatMode chatMode, long entityId, List<IrisSolutionChoice> choices, @Nullable IrisSolutionOfferResponseDTO response,
        @Nullable Long reflectedSolutionMessageId) {

    public static final String TYPE = "solution-offer";

    public IrisSolutionOfferDTO {
        choices = choices == null ? List.of() : List.copyOf(choices);
    }

    public boolean offers(IrisSolutionChoice choice) {
        return choices.contains(choice);
    }

    public boolean isFor(IrisChatMode mode, long entityId) {
        return chatMode == mode && this.entityId == entityId;
    }

    public IrisSolutionOfferDTO withResponse(@Nullable IrisSolutionOfferResponseDTO answer) {
        return new IrisSolutionOfferDTO(type, chatMode, entityId, choices, answer, reflectedSolutionMessageId);
    }
}
