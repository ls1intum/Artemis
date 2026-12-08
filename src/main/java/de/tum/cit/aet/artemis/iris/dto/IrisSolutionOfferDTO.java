package de.tum.cit.aet.artemis.iris.dto;

import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.iris.domain.message.IrisJsonMessageContent;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionResponseVia;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;

/**
 * Structured assistant content offering a choice of the solution workflow, bound to the context in which it was made. Like a quiz, it stores its own answer.
 *
 * @param choices  the buttons in order; a choice of this offer must be one of them
 * @param response how the offer was answered or ended; null while it is open
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSolutionOfferDTO(String type, IrisChatMode chatMode, long entityId, List<IrisSolutionChoice> choices, @Nullable IrisSolutionOfferResponseDTO response,
        @Nullable Long reflectedSolutionMessageId) {

    public IrisSolutionOfferDTO {
        choices = choices == null ? List.of() : List.copyOf(choices);
    }

    /** Updates the persisted JSON content on the offer message. */
    public void replaceIn(IrisMessage message) {
        message.getContent().stream().filter(content -> TYPE.equals(IrisMessageContentTypeDTO.typeOf(content))).findFirst()
                .ifPresent(content -> ((IrisJsonMessageContent) content).replaceContent(this));
    }

    public IrisSolutionOfferDTO(String type, IrisChatMode chatMode, long entityId, List<IrisSolutionChoice> choices, @Nullable IrisSolutionOfferResponseDTO response) {
        this(type, chatMode, entityId, choices, response, null);
    }

    public static final String TYPE = "solution-offer";

    /**
     * Reads the offer a message makes.
     *
     * @param message any message
     * @return the offer, or empty if the message makes none
     */
    public static Optional<IrisSolutionOfferDTO> in(IrisMessage message) {
        return IrisMessageContentTypeDTO.readFirst(message, TYPE, IrisSolutionOfferDTO.class);
    }

    /**
     * The messages Iris wrote since the student's last own message or the last context switch, newest first. Only these can hold an offer the student can
     * still answer, so a proactive message after an offer does not end it.
     *
     * @param messages the history up to the point in question
     * @return the messages of that turn, newest first
     */
    public static List<IrisMessage> irisTurn(List<IrisMessage> messages) {
        return messages.reversed().stream().takeWhile(message -> message.getSender() != IrisMessageSender.USER && message.getSender() != IrisMessageSender.CTXSWAP).toList();
    }

    /**
     * The message with the newest offer of the current turn of Iris, see {@link #irisTurn}; a newer offer replaces an older one.
     *
     * @param messages the history up to the point in question
     * @return the message with that offer, if any, whether answered or not
     */
    public static Optional<IrisMessage> latestIn(List<IrisMessage> messages) {
        return irisTurn(messages).stream().filter(message -> in(message).isPresent()).findFirst();
    }

    /**
     * Whether a choice answers this offer.
     *
     * @param choice the choice of the student
     * @return true if the offer has a button for it
     */
    public boolean offers(IrisSolutionChoice choice) {
        return choices.contains(choice);
    }

    /**
     * Whether the offer was made for the given context.
     *
     * @param mode     the chat mode of the context
     * @param entityId the entity of the context
     * @return true if it belongs to that context
     */
    public boolean isFor(IrisChatMode mode, long entityId) {
        return chatMode == mode && this.entityId == entityId;
    }

    /** A failed text response may be retried by resending the same message. */
    public boolean acceptsResponse(@Nullable Long replyMessageId) {
        return response == null || replyMessageId != null && replyMessageId.equals(response.replyMessageId()) && response.via() == IrisSolutionResponseVia.TEXT
                && response.outcome() == IrisSolutionOutcome.UNCLASSIFIED && response.answerMessageId() == null;
    }

    /**
     * The offer with its answer.
     *
     * @param answer how it was answered or ended
     * @return the answered offer
     */
    public IrisSolutionOfferDTO withResponse(@Nullable IrisSolutionOfferResponseDTO answer) {
        return new IrisSolutionOfferDTO(type, chatMode, entityId, choices, answer, reflectedSolutionMessageId);
    }
}
