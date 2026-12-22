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
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOffer;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionResponseVia;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionGroup;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferResponseDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisSessionRepository;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.chat.PyrisChatPipelineExecutionDTO.SolutionTurnDTO;

/** Derives the next chat turn from the offers stored in the session. */
public final class IrisSolutionWorkflow {

    public static final String SOLUTION_APPLIED_EVENT = "solution_applied";

    private IrisSolutionWorkflow() {
    }

    /** Resolve the run against the message it answers. Only a typed reply needs a reservation, since clicks are claimed when they arrive. */
    static SolutionTurnDTO prepareTurn(IrisChatSession chat, @Nullable IrisSolutionGroup group, boolean reflection, int runMessage, @Nullable IrisSolutionChoice choice,
            IrisSessionRepository sessions) {
        var messages = chat.getMessages();
        boolean canReply = group == IrisSolutionGroup.OFFER && runMessage >= 0
                && messages.subList(runMessage + 1, messages.size()).stream().noneMatch(message -> message.getSender() == IrisMessageSender.CTXSWAP);
        if (choice != null) {
            var clicked = canReply ? IrisSolutionOffer.read(messages.get(runMessage)) : Optional.<IrisSolutionOfferDTO>empty();
            var offer = clicked.filter(candidate -> candidate.isFor(chat.getMode(), chat.getEntityId()) && candidate.offers(choice))
                    .orElseThrow(() -> new ConflictException("The solution offer is no longer available in this context", "Iris", "irisSolutionContextChanged"));
            return new SolutionTurnDTO(group, offer, choice, false, null, null);
        }
        if (!canReply) {
            var delivered = reflection && group == IrisSolutionGroup.OFFER ? pendingSolutionId(chat).orElse(null) : null;
            return new SolutionTurnDTO(group, null, null, false, delivered, null);
        }
        var reply = messages.get(runMessage);
        var open = IrisSolutionOffer.latestIn(messages.subList(0, runMessage))
                .filter(entry -> entry.offer().isFor(chat.getMode(), chat.getEntityId()) && entry.acceptsResponse(reply.getId()));
        if (open.isPresent()) {
            var response = new IrisSolutionOfferResponseDTO(IrisSolutionResponseVia.TEXT, null, reply.getSentAt(), reply.getId(), null);
            var claimed = sessions.claimSolutionOffer(chat.getId(), open.get().message().getId(), response);
            if (claimed != null) {
                return new SolutionTurnDTO(group, IrisSolutionOffer.read(claimed).orElseThrow(), null, false, null, claimed.getId());
            }
        }
        return new SolutionTurnDTO(group, null, null, explainsSolution(messages.subList(0, runMessage + 1), chat.getMode(), chat.getEntityId()), null, null);
    }

    static boolean awaitingTypedAcceptance(IrisChatSession chat, long replyId) {
        return IrisSolutionOffer
                .awaitingAnswer(chat.getMessages(), replyId).map(IrisSolutionOffer::offer).filter(offer -> offer.isFor(chat.getMode(), chat.getEntityId())
                        && offer.offers(IrisSolutionChoice.SHOW_SOLUTION) && offer.response().via() == IrisSolutionResponseVia.TEXT && offer.response().outcome() == null)
                .isPresent();
    }

    /** Only a push may refer to a delivered solution awaiting reflection. */
    static Optional<Long> pendingSolutionId(IrisChatSession session) {
        for (var message : session.getMessages().reversed()) {
            var offer = IrisSolutionOffer.read(message).filter(candidate -> candidate.isFor(session.getMode(), session.getEntityId()));
            if (offer.isEmpty()) {
                continue;
            }
            if (offer.get().offers(IrisSolutionChoice.SUMMARIZE)) {
                return Optional.empty();
            }
            var response = offer.get().response();
            if (response != null && response.outcome() == IrisSolutionOutcome.SHOW_SOLUTION && response.answerMessageId() != null) {
                return Optional.of(response.answerMessageId());
            }
        }
        return Optional.empty();
    }

    private static boolean explainsSolution(List<IrisMessage> history, IrisChatMode mode, long entityId) {
        // A typed choice comes before that answer as a student message of its own, so the offer may lie outside the turn, though not before a context switch.
        var turnIds = IrisSolutionOffer.currentTurn(history.subList(0, history.size() - 1)).map(IrisMessage::getId).collect(Collectors.toSet());
        return !turnIds.isEmpty() && history.reversed().stream().takeWhile(message -> message.getSender() != IrisMessageSender.CTXSWAP).map(IrisSolutionOffer::read)
                .flatMap(Optional::stream).filter(offer -> offer.isFor(mode, entityId)).map(IrisSolutionOfferDTO::response).filter(Objects::nonNull)
                .anyMatch(response -> response.outcome() == IrisSolutionOutcome.SUMMARIZE && turnIds.contains(response.answerMessageId()));
    }
}
