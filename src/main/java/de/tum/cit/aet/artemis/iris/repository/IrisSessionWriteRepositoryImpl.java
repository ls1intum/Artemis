package de.tum.cit.aet.artemis.iris.repository;

import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;

import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.iris.dao.IrisSessionContextDAO;
import de.tum.cit.aet.artemis.iris.domain.message.IrisContextSwitchMarker;
import de.tum.cit.aet.artemis.iris.domain.message.IrisJsonMessageContent;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageOrigin;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOffer;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionResponseVia;
import de.tum.cit.aet.artemis.iris.domain.message.IrisTextMessageContent;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.domain.session.IrisSession;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferResponseDTO;

/**
 * Insert messages through the owning side. Merging a stale session could orphan messages added by another writer.
 * The provider resolves the containing repository through its Spring proxy without a constructor cycle.
 */
public class IrisSessionWriteRepositoryImpl implements IrisSessionWriteRepository {

    private static final Logger log = LoggerFactory.getLogger(IrisSessionWriteRepositoryImpl.class);

    private final ObjectProvider<IrisSessionRepository> irisSessionRepository;

    private final IrisMessageRepository irisMessageRepository;

    public IrisSessionWriteRepositoryImpl(ObjectProvider<IrisSessionRepository> irisSessionRepository, IrisMessageRepository irisMessageRepository) {
        this.irisSessionRepository = irisSessionRepository;
        this.irisMessageRepository = irisMessageRepository;
    }

    @Override
    public IrisMessage appendMessage(IrisSession session, IrisMessage message, IrisMessageSender sender) {
        var saved = insertMessage(session.getId(), message, sender);
        if (sender == IrisMessageSender.USER && session instanceof IrisChatSession chat) {
            // Validate after the identity insert so a switch committed before the append rolls back
            // this prompt. A later switch cannot change the context passed to the pipeline.
            var expected = new IrisSessionContextDAO(chat.getMode(), chat.getEntityId(), chat.getCourseId());
            if (irisSessionRepository.getObject().findContextById(chat.getId()).filter(expected::equals).isEmpty()) {
                throw new ConflictException("The chat context changed concurrently", "Iris", "irisContextChanged");
            }
        }
        return saved;
    }

    private IrisMessage insertMessage(long sessionId, IrisMessage message, IrisMessageSender sender) {
        message.setSession(irisSessionRepository.getObject().getReferenceById(sessionId));
        message.setSender(sender);
        message.setSentAt(ZonedDateTime.now());
        return irisMessageRepository.save(message);
    }

    @Override
    public @Nullable IrisMessage appendSolutionReflection(long sessionId, IrisMessage message, IrisSolutionOfferDTO reflection) {
        var sessions = irisSessionRepository.getObject();
        sessions.findByIdWithWriteLockElseThrow(sessionId);
        sessions.flush();
        var context = sessions.findContextById(sessionId).orElseThrow();
        if (!reflection.isFor(context.chatMode(), context.entityId())) {
            return null;
        }
        var session = sessions.findByIdWithMessagesAndContents(sessionId);
        boolean alreadyOffered = session.getMessages().stream().map(IrisSolutionOffer::read).flatMap(Optional::stream)
                .anyMatch(offer -> Objects.equals(offer.reflectedSolutionMessageId(), reflection.reflectedSolutionMessageId()));
        return alreadyOffered ? null : insertMessage(sessionId, message, IrisMessageSender.LLM);
    }

    @Override
    public @Nullable IrisMessage claimSolutionOffer(long sessionId, long offerMessageId, IrisSolutionOfferResponseDTO response) {
        var sessions = irisSessionRepository.getObject();
        sessions.findByIdWithWriteLockElseThrow(sessionId);
        sessions.flush();
        var context = sessions.findContextById(sessionId).orElseThrow();
        var messages = sessions.findByIdWithMessagesAndContents(sessionId).getMessages();
        // A click answers the offer as the chat stands; a typed reply answers it as the chat stood when the reply was sent.
        var replyIndex = response.replyMessageId() == null ? messages.size() : messages.stream().map(IrisMessage::getId).toList().indexOf(response.replyMessageId());
        if (replyIndex < 0) {
            return null;
        }
        return IrisSolutionOffer.latestIn(messages.subList(0, replyIndex))
                .filter(entry -> Objects.equals(entry.message().getId(), offerMessageId) && entry.offer().isFor(context.chatMode(), context.entityId()))
                .filter(entry -> entry.acceptsResponse(response.replyMessageId()))
                .filter(entry -> response.via() != IrisSolutionResponseVia.CLICK
                        || entry.offer().choices().stream().map(IrisSolutionOutcome::of).anyMatch(outcome -> outcome == response.outcome()))
                .map(entry -> entry.respond(response)).orElse(null);
    }

    @Override
    public @Nullable IrisMessage updateSolutionOfferResponse(long sessionId, long messageId, IrisSolutionOfferResponseDTO expected,
            @Nullable IrisSolutionOfferResponseDTO response) {
        irisSessionRepository.getObject().findByIdWithWriteLockElseThrow(sessionId);
        return irisMessageRepository.findById(messageId).filter(message -> message.getSession().getId().equals(sessionId)).flatMap(IrisSolutionOffer::locate)
                .filter(entry -> Objects.equals(entry.offer().response(), expected)).map(entry -> entry.respond(response)).orElse(null);
    }

    @Override
    public void appendQuestionAndAnswer(long sessionId, IrisMessage question, IrisMessage answer) {
        insertMessage(sessionId, question, IrisMessageSender.USER);
        insertMessage(sessionId, answer, IrisMessageSender.LLM);
    }

    @Override
    public @Nullable IrisMessage switchContextAndAppendMarker(long sessionId, IrisChatMode newMode, long newEntityId, long expectedCourseId, String entityName) {
        var sessions = irisSessionRepository.getObject();
        var context = sessions.findContextById(sessionId)
                .orElseThrow(() -> new IllegalStateException("Context can only be switched on a chat session, but session " + sessionId + " is not one"));
        if (expectedCourseId != context.courseId()) {
            throw new ConflictException("New context must belong to the same course as the session", "Iris", "irisCourseMismatch");
        }
        var target = new IrisSessionContextDAO(newMode, newEntityId, expectedCourseId);
        if (target.equals(context)) {
            return null;
        }
        if (sessions.updateContext(sessionId, expectedCourseId, context.chatMode(), context.entityId(), newMode, newEntityId) == 0) {
            if (sessions.findContextById(sessionId).filter(target::equals).isPresent()) {
                return null;
            }
            throw new ConflictException("The chat context changed concurrently", "Iris", "irisContextChanged");
        }

        var marker = IrisContextSwitchMarker.forSwitch(context.chatMode(), context.entityId(), newMode, newEntityId, entityName);
        IrisMessage markerMessage = new IrisMessage();
        markerMessage.addContent(IrisJsonMessageContent.of(marker));
        return insertMessage(sessionId, markerMessage, IrisMessageSender.CTXSWAP);
    }

    @Override
    public @Nullable IrisMessage appendProactiveMessage(long sessionId, long exerciseId, String text, @Nullable String episodeId) {
        if (irisSessionRepository.getObject().findMatchingExerciseSession(sessionId, exerciseId).isEmpty()) {
            log.info("Dropping proactive message because session {} is no longer bound to exercise {}", sessionId, exerciseId);
            return null;
        }

        var message = new IrisMessage();
        message.addContent(new IrisTextMessageContent(text));
        message.setOrigin(IrisMessageOrigin.PROACTIVE_STRUGGLE);
        // Stamp the exercise the message was decided for: the session's entityId moves with every context switch,
        // so it cannot tell an episode's rows apart. Episode lookups filter on this column.
        message.setProactiveExerciseId(exerciseId);
        if (episodeId != null) {
            message.setProactiveEpisodeId(episodeId);
        }
        return insertMessage(sessionId, message, IrisMessageSender.LLM);
    }
}
