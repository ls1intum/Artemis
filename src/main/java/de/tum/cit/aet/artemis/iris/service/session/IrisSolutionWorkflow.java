package de.tum.cit.aet.artemis.iris.service.session;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.iris.domain.message.IrisJsonMessageContent;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionResponseVia;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageContentTypeDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO;

/**
 * The state of the solution workflow, read from the offers stored in a chat: like a quiz, every offer stores its own answer, so the chat needs no other state.
 */
public final class IrisSolutionWorkflow {

    /** The event of the run that checks whether the latest push applied the delivered solution, and then acknowledges it and offers the summary. */
    public static final String SOLUTION_APPLIED_EVENT = "solution_applied";

    private IrisSolutionWorkflow() {
    }

    /**
     * The open offer the next message answers: the latest message a student sees, if it offers a choice in the given context and nothing answered or closed it yet.
     *
     * @param messages the messages of the chat, up to the next message
     * @param mode     the chat mode of the current context
     * @param entityId the entity of the current context
     * @return the message with the open offer, if any
     */
    public static Optional<IrisMessage> openOffer(List<IrisMessage> messages, IrisChatMode mode, long entityId) {
        return offerForReply(messages, mode, entityId, null);
    }

    /** Finds the offer immediately before a reply, including a failed reservation for that same reply. */
    public static Optional<IrisMessage> offerForReply(List<IrisMessage> messages, IrisChatMode mode, long entityId, @Nullable Long replyMessageId) {
        var visible = visible(messages);
        if (visible.isEmpty()) {
            return Optional.empty();
        }
        var latest = visible.getLast();
        return IrisSolutionOfferDTO.in(latest).filter(offer -> offer.acceptsResponse(replyMessageId) && offer.isFor(mode, entityId)).map(offer -> latest);
    }

    /**
     * The offer answered by a click or a typed message whose answer Iris has not given yet.
     *
     * @param messages the messages of the chat
     * @return the message with that offer, if any
     */
    public static Optional<IrisMessage> offerAwaitingAnswer(List<IrisMessage> messages, long anchorId) {
        return messages.reversed().stream()
                .filter(message -> IrisSolutionOfferDTO.in(message)
                        .filter(offer -> offer.response() != null && offer.response().answerMessageId() == null
                                && (offer.response().via() == IrisSolutionResponseVia.CLICK && Objects.equals(message.getId(), anchorId)
                                        || Objects.equals(offer.response().replyMessageId(), anchorId)))
                        .isPresent())
                .findFirst();
    }

    /**
     * The answer that delivered the complete solution of the session's current exercise and whose summary was not offered yet.
     *
     * @param session the session with its messages
     * @return the answer whose reflection is pending, if any
     */
    public static Optional<IrisMessage> pendingSolution(IrisChatSession session) {
        List<IrisMessage> messages = session.getMessages();
        for (var message : messages.reversed()) {
            var offer = IrisSolutionOfferDTO.in(message).filter(candidate -> candidate.isFor(session.getMode(), session.getEntityId()));
            if (offer.isEmpty()) {
                continue;
            }
            if (offer.get().offers(IrisSolutionChoice.SUMMARIZE)) {
                return Optional.empty();
            }
            var response = offer.get().response();
            if (response != null && response.outcome() == IrisSolutionOutcome.SHOW_SOLUTION && response.answerMessageId() != null) {
                return messages.stream().filter(candidate -> Objects.equals(candidate.getId(), response.answerMessageId())).findFirst();
            }
        }
        return Optional.empty();
    }

    /**
     * Whether the latest message of a history follows right after the answer that asked the student to summarize the solution.
     *
     * @param history the history up to the student's latest message
     * @return true if that message is the student's summary
     */
    public static boolean explainsSolution(List<IrisMessage> history, IrisChatMode mode, long entityId) {
        var visible = visible(history).reversed().stream().takeWhile(message -> message.getSender() != IrisMessageSender.CTXSWAP).toList();
        if (visible.size() < 2) {
            return false;
        }
        var previousId = visible.get(1).getId();
        return visible.stream().map(IrisSolutionOfferDTO::in).flatMap(Optional::stream).filter(offer -> offer.isFor(mode, entityId)).map(IrisSolutionOfferDTO::response)
                .filter(Objects::nonNull).anyMatch(response -> response.outcome() == IrisSolutionOutcome.SUMMARIZE && Objects.equals(response.answerMessageId(), previousId));
    }

    /**
     * Replaces the offer a message makes, such as with its answer.
     *
     * @param message the message with the offer
     * @param offer   the new state of the offer
     */
    public static void replaceOffer(IrisMessage message, IrisSolutionOfferDTO offer) {
        message.getContent().stream().filter(content -> IrisSolutionOfferDTO.TYPE.equals(IrisMessageContentTypeDTO.typeOf(content))).findFirst()
                .ifPresent(content -> ((IrisJsonMessageContent) content).replaceContent(offer));
    }

    private static List<IrisMessage> visible(List<IrisMessage> messages) {
        return messages.stream().filter(message -> message.getSender() != IrisMessageSender.SUMMARY).toList();
    }
}
