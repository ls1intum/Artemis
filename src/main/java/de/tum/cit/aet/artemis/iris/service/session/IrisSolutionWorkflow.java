package de.tum.cit.aet.artemis.iris.service.session;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionResponseVia;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionGroup;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferResponseDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisSessionRepository;

/**
 * The state of the solution workflow, read from the offers stored in a chat: like a quiz, every offer stores its own answer, so the chat needs no other state.
 */
public final class IrisSolutionWorkflow {

    /** The event of the run that checks whether the latest push applied the delivered solution, and then acknowledges it and offers the summary. */
    public static final String SOLUTION_APPLIED_EVENT = "solution_applied";

    private IrisSolutionWorkflow() {
    }

    record SolutionTurn(@Nullable IrisSolutionGroup group, @Nullable IrisSolutionOfferDTO answeredOffer, @Nullable IrisSolutionChoice choice, boolean explainsSolution,
            @Nullable Long deliveredSolutionMessageId, @Nullable Long reservedOfferId) {
    }

    /** Resolve the run against its own history. Only a typed reply needs a reservation, since clicks are claimed when they arrive. */
    static SolutionTurn prepareTurn(IrisChatSession chat, List<IrisMessage> history, @Nullable IrisSolutionGroup group, boolean reflection, int runMessage,
            @Nullable IrisSolutionChoice choice, IrisSessionRepository sessions) {
        boolean canReply = group == IrisSolutionGroup.OFFER && runMessage >= 0
                && chat.getMessages().subList(runMessage + 1, chat.getMessages().size()).stream().noneMatch(message -> message.getSender() == IrisMessageSender.CTXSWAP);
        if (choice != null) {
            var clicked = canReply ? IrisSolutionOfferDTO.in(history.getLast()) : Optional.<IrisSolutionOfferDTO>empty();
            var offer = clicked.filter(candidate -> candidate.isFor(chat.getMode(), chat.getEntityId()) && candidate.offers(choice))
                    .orElseThrow(() -> new ConflictException("The solution offer is no longer available in this context", "Iris", "irisSolutionContextChanged"));
            return new SolutionTurn(group, offer, choice, false, null, null);
        }
        if (!canReply && !(reflection && group == IrisSolutionGroup.OFFER)) {
            return new SolutionTurn(group, null, null, false, null, null);
        }
        if (canReply) {
            var reply = history.getLast();
            var open = offerForReply(history.subList(0, history.size() - 1), chat.getMode(), chat.getEntityId(), reply.getId());
            if (open.isPresent()) {
                var response = new IrisSolutionOfferResponseDTO(IrisSolutionResponseVia.TEXT, null, reply.getSentAt(), reply.getId(), null);
                var claimed = sessions.claimSolutionOffer(chat.getId(), open.get().getId(), response);
                if (claimed != null) {
                    return new SolutionTurn(group, IrisSolutionOfferDTO.in(claimed).orElseThrow(), null, false, null, claimed.getId());
                }
            }
        }
        var delivered = pendingSolution(chat).filter(history::contains).map(IrisMessage::getId).orElse(null);
        return new SolutionTurn(group, null, null, canReply && explainsSolution(history, chat.getMode(), chat.getEntityId()), delivered, null);
    }

    /**
     * Finds the offer a reply answers: the newest offer since the student's previous message, even if Iris wrote more after it, including a failed
     * reservation for that same reply.
     *
     * @param messages       the history before the reply
     * @param mode           the current chat mode
     * @param entityId       the current chat entity ID
     * @param replyMessageId the reply message ID, if available
     * @return the message with the matching offer, if any
     */
    public static Optional<IrisMessage> offerForReply(List<IrisMessage> messages, IrisChatMode mode, long entityId, @Nullable Long replyMessageId) {
        return IrisSolutionOfferDTO.latestIn(messages)
                .filter(message -> IrisSolutionOfferDTO.in(message).filter(offer -> offer.acceptsResponse(replyMessageId) && offer.isFor(mode, entityId)).isPresent());
    }

    /**
     * The offer answered by a click or a typed message whose answer Iris has not given yet.
     *
     * @param messages the messages of the chat
     * @param anchorId the offer message ID for a click or the reply message ID for a typed response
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
     * Whether the latest message of a history is the student's first message after the answer that asked them to summarize the solution; Iris may have written
     * more after that answer.
     *
     * @param history  the history up to the student's latest message
     * @param mode     the current chat mode
     * @param entityId the current chat entity ID
     * @return true if that message is the student's summary
     */
    public static boolean explainsSolution(List<IrisMessage> history, IrisChatMode mode, long entityId) {
        if (history.isEmpty()) {
            return false;
        }
        // A typed choice comes before that answer as a student message of its own, so the offer may lie outside the turn, though not before a context switch.
        var turnIds = IrisSolutionOfferDTO.irisTurn(history.subList(0, history.size() - 1)).stream().map(IrisMessage::getId).collect(Collectors.toSet());
        return history.reversed().stream().takeWhile(message -> message.getSender() != IrisMessageSender.CTXSWAP).map(IrisSolutionOfferDTO::in).flatMap(Optional::stream)
                .filter(offer -> offer.isFor(mode, entityId)).map(IrisSolutionOfferDTO::response).filter(Objects::nonNull)
                .anyMatch(response -> response.outcome() == IrisSolutionOutcome.SUMMARIZE && turnIds.contains(response.answerMessageId()));
    }
}
