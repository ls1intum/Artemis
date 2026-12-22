package de.tum.cit.aet.artemis.iris.domain.message;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.iris.dto.IrisMessageContentTypeDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferResponseDTO;

/** An offer and its source message, so callers can inspect and update the same decoded offer. */
public record IrisSolutionOffer(IrisMessage message, IrisJsonMessageContent content, IrisSolutionOfferDTO offer) {

    /** Proactive hints do not end Iris's turn. A student message or context switch does. */
    public static Stream<IrisMessage> currentTurn(List<IrisMessage> messages) {
        return messages.reversed().stream().takeWhile(message -> message.getSender() != IrisMessageSender.USER && message.getSender() != IrisMessageSender.CTXSWAP);
    }

    public static Optional<IrisSolutionOffer> latestIn(List<IrisMessage> messages) {
        return currentTurn(messages).map(IrisSolutionOffer::locate).flatMap(Optional::stream).findFirst();
    }

    /**
     * Finds the offer that a run reserved for its answer.
     *
     * @param messages the messages of the session
     * @param anchorId the message the run answers
     * @return the offer whose response awaits the run's answer, if any
     */
    public static Optional<IrisSolutionOffer> awaitingAnswer(List<IrisMessage> messages, long anchorId) {
        return messages.reversed().stream().map(IrisSolutionOffer::locate).flatMap(Optional::stream).filter(entry -> {
            var response = entry.offer.response();
            return response != null && response.answerMessageId() == null
                    && (response.via() == IrisSolutionResponseVia.CLICK ? Objects.equals(entry.message.getId(), anchorId) : Objects.equals(response.replyMessageId(), anchorId));
        }).findFirst();
    }

    public static Optional<IrisSolutionOfferDTO> read(IrisMessage message) {
        return locate(message).map(IrisSolutionOffer::offer);
    }

    public static Optional<IrisSolutionOffer> locate(IrisMessage message) {
        return IrisMessageContentTypeDTO.find(message, IrisSolutionOfferDTO.TYPE)
                .map(content -> new IrisSolutionOffer(message, content, content.readAs(IrisSolutionOfferDTO.class)));
    }

    /** Only the original text message can retry its failed reservation. */
    public boolean acceptsResponse(@Nullable Long replyId) {
        var response = offer.response();
        return response == null || replyId != null && replyId.equals(response.replyMessageId()) && response.via() == IrisSolutionResponseVia.TEXT
                && response.outcome() == IrisSolutionOutcome.UNCLASSIFIED && response.answerMessageId() == null;
    }

    public IrisMessage respond(@Nullable IrisSolutionOfferResponseDTO response) {
        content.replaceContent(offer.withResponse(response));
        return message;
    }
}
