package de.tum.cit.aet.artemis.iris.repository;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisSession;

/**
 * Transactional writes to a session without merging its message history.
 */
@Lazy
@Repository
@Conditional(IrisEnabled.class)
public interface IrisSessionWriteRepository {

    /**
     * Insert a message. The history is ordered by timestamp and message ID.
     *
     * @param session the authorized session, including the expected context for a user message
     * @param message the message to append; its sender, timestamp and session are set here
     * @param sender  the sender to stamp on the message
     * @return the saved message, deliberately not the session: the caller's own instance is left untouched
     */
    @Transactional(isolation = Isolation.READ_COMMITTED) // ok: roll back a user message if another tab switched context before the insert
    IrisMessage appendMessage(IrisSession session, IrisMessage message, IrisMessageSender sender);

    /**
     * Append a question and the answer to it in one transaction, so a session never holds the question without its answer.
     *
     * @param sessionId the session to append to
     * @param question  the question, appended as a {@link IrisMessageSender#USER} message
     * @param answer    the answer, appended right after it as an {@link IrisMessageSender#LLM} message
     */
    @Transactional // ok: the question and its answer are only meaningful as one unit
    void appendQuestionAndAnswer(long sessionId, IrisMessage question, IrisMessage answer);

    /**
     * Move the session and record the transition only if its context still matches the one we read.
     *
     * @param sessionId        the session to switch
     * @param newMode          the mode to move to
     * @param newEntityId      the entity the new mode points at
     * @param expectedCourseId the course the caller resolved and authorized the new context against
     * @param entityName       the display name of the new entity, for the marker
     * @return the persisted marker, or {@code null} if the session already carries the target context
     */
    @Transactional(isolation = Isolation.READ_COMMITTED) // ok: commit the marker with the update and see a concurrent winner on re-read
    @Nullable
    IrisMessage switchContextAndAppendMarker(long sessionId, IrisChatMode newMode, long newEntityId, long expectedCourseId, String entityName);

    /**
     * Check the exercise binding before inserting a proactive message. The chat may have moved since resolution.
     *
     * @param sessionId  the resolved exercise-chat session
     * @param exerciseId the exercise the message was decided for
     * @param text       the proactive message text
     * @param episodeId  the client-allocated episode UUID to stamp on the row, or {@code null}
     * @return the saved message, or {@code null} when the session is not (or no longer) bound to {@code exerciseId}
     */
    @Transactional // ok: keep the exercise binding stable through the insert
    @Nullable
    IrisMessage appendProactiveMessage(long sessionId, long exerciseId, String text, @Nullable String episodeId);
}
