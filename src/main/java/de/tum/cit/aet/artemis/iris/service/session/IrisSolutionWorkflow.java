package de.tum.cit.aet.artemis.iris.service.session;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionResponseVia;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisCourseSettings;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisSolutionGroup;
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
     * The study group of a chat's student, which decides whether the chat has the solution workflow and whether it offers solutions.
     *
     * @param settings the settings of the chat's course
     * @param session  the chat
     * @param login    the login of the chat's student, only read for a study exercise
     * @return the group when the chat is about a study exercise, otherwise null and Iris tutors as usual
     */
    public static @Nullable IrisSolutionGroup studyGroup(IrisCourseSettings settings, IrisChatSession session, Supplier<String> login) {
        boolean exerciseChat = session.getMode() == IrisChatMode.PROGRAMMING_EXERCISE_CHAT || session.getMode() == IrisChatMode.TEXT_EXERCISE_CHAT;
        return exerciseChat && settings.isSolutionStudyExercise(session.getEntityId()) ? settings.solutionStudyGroup(session.getEntityId(), login.get()) : null;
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
