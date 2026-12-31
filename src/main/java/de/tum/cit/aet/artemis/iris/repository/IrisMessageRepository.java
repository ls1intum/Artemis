package de.tum.cit.aet.artemis.iris.repository;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.persistence.LockModeType;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageOrigin;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisProactiveOutcome;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageContentResponseDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageResponseDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.status.PyrisActivityDTO;

/**
 * Spring Data repository for the IrisMessage entity.
 */
@Lazy
@Repository
@Conditional(IrisEnabled.class)
public interface IrisMessageRepository extends ArtemisJpaRepository<IrisMessage, Long> {

    /**
     * The values of a chat message that clients display, without its contents.
     */
    record DisplayedMessageRow(Long id, @Nullable ZonedDateTime sentAt, @Nullable Boolean helpful, IrisMessageSender sender, @Nullable IrisMessageOrigin origin,
            @Nullable IrisProactiveOutcome proactiveOutcome, @Nullable String proactiveEpisodeId, @Nullable List<PyrisActivityDTO> toolActivity, @Nullable Boolean intermediate) {
    }

    /**
     * One content of a chat message. Exactly the JSON contents have a {@code jsonContent}, all others are text contents.
     */
    record MessageContentRow(Long messageId, Long id, @Nullable String textContent, @Nullable String jsonContent) {
    }

    @Query("""
            SELECT m.id, m.sentAt, m.helpful, m.sender, m.origin, m.proactiveOutcome, m.proactiveEpisodeId, m.toolActivity, m.intermediate
            FROM IrisMessage m
            WHERE m.session.id = :sessionId
                AND (m.sender IS NULL OR m.sender <> de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender.SUMMARY)
            ORDER BY m.sentAt ASC, m.id ASC
            """)
    List<DisplayedMessageRow> findDisplayedMessageRowsBySessionId(@Param("sessionId") long sessionId);

    @Query("""
            SELECT content.message.id, content.id, text.textContent, json.jsonContent
            FROM IrisMessageContent content
                LEFT JOIN IrisTextMessageContent text ON text.id = content.id
                LEFT JOIN IrisJsonMessageContent json ON json.id = content.id
            WHERE content.message.session.id = :sessionId
            ORDER BY content.sortOrder ASC, content.id ASC
            """)
    List<MessageContentRow> findContentRowsBySessionId(@Param("sessionId") long sessionId);

    /**
     * Finds the messages of a session that clients display, with their contents. {@link IrisMessageSender#SUMMARY SUMMARY} messages are left out: a summary only replaces
     * older messages in the history Iris reads; clients show every original message instead.
     *
     * @param sessionId the id of the session
     * @return the displayed messages, oldest first
     */
    default List<IrisMessageResponseDTO> findDisplayedBySessionId(long sessionId) {
        List<DisplayedMessageRow> messages = findDisplayedMessageRowsBySessionId(sessionId);
        if (messages.isEmpty()) {
            return List.of();
        }
        Map<Long, List<IrisMessageContentResponseDTO>> contents = findContentRowsBySessionId(sessionId).stream().collect(Collectors.groupingBy(MessageContentRow::messageId,
                Collectors.mapping(row -> IrisMessageContentResponseDTO.of(row.id(), row.textContent(), row.jsonContent()), Collectors.toCollection(ArrayList::new))));
        return messages.stream().map(message -> IrisMessageResponseDTO.of(message.id(), message.sentAt(), message.helpful(), message.sender(), message.origin(),
                message.proactiveOutcome(), message.proactiveEpisodeId(), contents.getOrDefault(message.id(), List.of()), message.toolActivity(), message.intermediate(), null))
                .toList();
    }

    /**
     * Counts the messages that users and Iris exchanged in the chat sessions of the given courses: the questions of the users and the final answers of Iris.
     * Intermediate status messages, summaries and tool artifacts are no messages in this sense. Only the number is returned, never who wrote what.
     *
     * @param courseIds the courses of the chat sessions
     * @return the number of user messages and final Iris answers
     */
    @Query("""
            SELECT COUNT(m.id)
            FROM IrisMessage m
                JOIN TREAT (m.session AS IrisChatSession) s
            WHERE s.courseId IN :courseIds
                AND m.sender IN (
                    de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender.USER,
                    de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender.LLM)
                AND (m.intermediate IS NULL OR m.intermediate = FALSE)
            """)
    long countUserMessagesAndAnswersInCourses(@Param("courseIds") Set<Long> courseIds);

    /**
     * Counts the number of final LLM responses the user got within the given timeframe. Proactive responses count
     * like any other, which is what the legacy proactive triggers already do; an origin-based exemption would give
     * one proactive feature a rule none of the others has.
     *
     * @param userId the id of the user
     * @param start  the start of the timeframe
     * @param end    the end of the timeframe
     * @return the number of final LLM responses within the given timeframe
     */
    @Query("""
            SELECT COUNT(DISTINCT m)
            FROM IrisMessage m
                JOIN TREAT (m.session AS IrisChatSession) s
            WHERE s.userId = :userId
                AND m.sender = de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender.LLM
                AND (m.intermediate IS NULL OR m.intermediate = FALSE)
                AND m.sentAt BETWEEN :start AND :end
            """)
    int countFinalLlmResponsesOfUserWithinTimeframe(@Param("userId") long userId, @Param("start") ZonedDateTime start, @Param("end") ZonedDateTime end);

    /**
     * Stable write-target finder for the pre-registry outcome write: the smallest id is monotonic, so two concurrent
     * outcome writes pick the same target row and the row-scoped {@link #setProactiveOutcomeIfNull} guard makes
     * first-terminal-wins atomic. Ordering by {@code sentAt} would not be stable.
     * <p>
     * The user scope is a security guard, since {@code episodeId} is client-generated; the exercise scope closes the
     * same reuse inside one user and reads {@code proactiveExerciseId} rather than the session, whose entityId moves
     * on every context switch.
     *
     * @param episodeId  the client-allocated episode UUID
     * @param userId     the requesting user; only rows in this user's sessions are returned
     * @param exerciseId the exercise the episode belongs to; only rows stamped with it are returned
     * @return the episode's rows owned by this user in this exercise, ordered by id ascending, or empty if none persisted yet
     */
    @Query("""
            SELECT m
            FROM IrisMessage m
            WHERE m.proactiveEpisodeId = :episodeId
                AND m.proactiveExerciseId = :exerciseId
                AND m.session.userId = :userId
            ORDER BY m.id ASC
            """)
    List<IrisMessage> findEpisodeRowsForUserOrderByIdAsc(@Param("episodeId") String episodeId, @Param("userId") long userId, @Param("exerciseId") long exerciseId);

    /**
     * The ids of the same rows {@link #findEpisodeRowsForUserOrderByIdAsc} returns, for the callers that only need the
     * episode's stable smallest-id target. Loading the entities instead would pull each row's EAGER content collection
     * and its session, i.e. the hint text this projection never looks at.
     *
     * @param episodeId  the client-allocated episode UUID
     * @param userId     the requesting user; only rows in this user's sessions are returned
     * @param exerciseId the exercise the episode belongs to; only rows stamped with it are returned
     * @return the ids of the episode's rows owned by this user in this exercise, ascending, or empty if none persisted yet
     */
    @Query("""
            SELECT m.id
            FROM IrisMessage m
            WHERE m.proactiveEpisodeId = :episodeId
                AND m.proactiveExerciseId = :exerciseId
                AND m.session.userId = :userId
            ORDER BY m.id ASC
            """)
    List<Long> findEpisodeRowIdsForUserOrderByIdAsc(@Param("episodeId") String episodeId, @Param("userId") long userId, @Param("exerciseId") long exerciseId);

    /**
     * Episode-wide outcome read, across every row tagged with the episode id rather than the earliest one, so the
     * result is stable under out-of-order persistence. By first-terminal-wins at most one value exists. Scoped for
     * the reasons given on {@link #findEpisodeRowsForUserOrderByIdAsc}.
     *
     * @param episodeId  the client-allocated episode UUID
     * @param userId     the requesting user; only outcomes on rows in this user's sessions are returned
     * @param exerciseId the exercise the episode belongs to; only rows stamped with it are considered
     * @return list of non-null outcomes for the episode owned by this user in this exercise (at most one element by design)
     */
    @Query("""
            SELECT m.proactiveOutcome
            FROM IrisMessage m
            WHERE m.proactiveEpisodeId = :episodeId
                AND m.proactiveExerciseId = :exerciseId
                AND m.proactiveOutcome IS NOT NULL
                AND m.session.userId = :userId
            """)
    List<IrisProactiveOutcome> findEpisodeOutcomes(@Param("episodeId") String episodeId, @Param("userId") long userId, @Param("exerciseId") long exerciseId);

    /**
     * The same episode-wide outcome read as {@link #findEpisodeOutcomes}, but as a LOCKING read, so it returns what is
     * committed RIGHT NOW rather than what this transaction's snapshot holds.
     *
     * <p>
     * Only for the caller classifying a guarded outcome write that affected zero rows, where a plain read can miss
     * the outcome it just lost to and the two answers lead to opposite client behaviour. Ordered by id so concurrent
     * callers take the locks in the same order, and user-scoped through a subquery rather than the navigation
     * {@link #findEpisodeOutcomes} uses, which would join {@code iris_session} into the lock.
     *
     * @param episodeId  the client-allocated episode UUID
     * @param userId     the requesting user; only outcomes on rows in this user's sessions are returned
     * @param exerciseId the exercise the episode belongs to; only rows stamped with it are considered
     * @return list of non-null outcomes for the episode owned by this user in this exercise (at most one by design)
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT m.proactiveOutcome
            FROM IrisMessage m
            WHERE m.proactiveEpisodeId = :episodeId
                AND m.proactiveExerciseId = :exerciseId
                AND m.proactiveOutcome IS NOT NULL
                AND m.session.id IN (SELECT s.id FROM IrisSession s WHERE s.userId = :userId)
            ORDER BY m.id ASC
            """)
    List<IrisProactiveOutcome> findEpisodeOutcomesForUpdate(@Param("episodeId") String episodeId, @Param("userId") long userId, @Param("exerciseId") long exerciseId);

    /**
     * Row-scoped first-write-wins update: sets {@code proactiveOutcome} on the target row only if that row currently
     * has a null outcome. The guard references only the target row, because a {@code WHERE NOT EXISTS (SELECT ...
     * FROM iris_message ...)} guard would trip MySQL error 1093. The episode-wide first-terminal-wins decision is the
     * caller's ({@link #findEpisodeOutcomes}); this statement only guarantees the chosen row is written at most once.
     *
     * @param messageId the id of the target row (the episode's first-persisted / smallest-id row, chosen by the caller)
     * @param outcome   the outcome to write
     * @return number of rows updated (1 = wrote; 0 = the target row already carried an outcome OR no longer exists)
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE IrisMessage m
            SET m.proactiveOutcome = :outcome
            WHERE m.id = :messageId AND m.proactiveOutcome IS NULL
            """)
    int setProactiveOutcomeIfNull(@Param("messageId") long messageId, @Param("outcome") IrisProactiveOutcome outcome);

    /**
     * Atomic guarded delete for stale-row suppression: proactive origin, null {@code proactiveOutcome} and the
     * user's own session, all in one statement, which is what removes the check-then-delete race. The ownership
     * guard is a subquery on the session table, so it is MySQL-1093 safe.
     *
     * @param messageId the id of the proactive message row to delete
     * @param userId    the requesting user; the row is only deleted if its session belongs to this user
     * @return number of rows deleted (1 = deleted; 0 = missing, wrong origin, terminal, or not this user's row)
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM IrisMessage m
            WHERE m.id = :messageId
                AND m.origin = de.tum.cit.aet.artemis.iris.domain.message.IrisMessageOrigin.PROACTIVE_STRUGGLE
                AND m.proactiveOutcome IS NULL
                AND m.session.id IN (SELECT s.id FROM IrisSession s WHERE s.userId = :userId)
            """)
    int deleteSupersededProactiveMessage(@Param("messageId") long messageId, @Param("userId") long userId);
}
