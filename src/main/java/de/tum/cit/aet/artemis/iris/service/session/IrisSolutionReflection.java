package de.tum.cit.aet.artemis.iris.service.session;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageContentTypeDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionChoiceDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO;

/**
 * The reflection after a delivered solution of a programming exercise: Iris offers the summary only once the student applied the solution, which a later result shows.
 * Until then the reflection is pending; it is derived from the stored markers, so it needs no state of its own.
 */
public final class IrisSolutionReflection {

    /** The event of the run that checks whether the latest push applied the delivered solution, and then acknowledges it and offers the summary. */
    public static final String SOLUTION_APPLIED_EVENT = "solution_applied";

    private IrisSolutionReflection() {
    }

    /**
     * The answer that delivered the complete solution of the session's current exercise and has no summary offer after it yet.
     *
     * @param session the session with its messages
     * @return the answer whose reflection is pending, if any
     */
    public static Optional<IrisMessage> pendingSolution(IrisChatSession session) {
        List<IrisMessage> messages = session.getMessages();
        for (int index = messages.size() - 1; index >= 0; index--) {
            var message = messages.get(index);
            if (IrisSolutionOfferDTO.in(message).filter(offer -> offer.offers(IrisSolutionChoice.SUMMARIZE)).isPresent()) {
                return Optional.empty();
            }
            var choice = IrisMessageContentTypeDTO.readFirst(message, IrisSolutionChoiceDTO.TYPE, IrisSolutionChoiceDTO.class);
            if (choice.filter(delivered -> delivered.choice() == IrisSolutionChoice.SHOW_SOLUTION).isPresent()) {
                // The solution belongs to the exercise its offer was made for, which must be the one the session is about now.
                long offerMessageId = choice.get().offerMessageId();
                boolean ofThisExercise = messages.stream().filter(candidate -> Objects.equals(candidate.getId(), offerMessageId)).findFirst().flatMap(IrisSolutionOfferDTO::in)
                        .filter(offer -> offer.chatMode() == session.getMode() && offer.entityId() == session.getEntityId()).isPresent();
                return ofThisExercise ? Optional.of(message) : Optional.empty();
            }
        }
        return Optional.empty();
    }
}
