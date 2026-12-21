package de.tum.cit.aet.artemis.iris.repository;

import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.dao.IrisChatSessionDAO;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;

@Lazy
@Repository
@Conditional(IrisEnabled.class)
public interface IrisChatSessionRepository extends ArtemisJpaRepository<IrisChatSession, Long> {

    interface HomeSession {

        long getId();

        String getTitle();

        IrisChatMode getMode();

        long getEntityId();

        String getEntityName();

        java.time.ZonedDateTime getLastActivity();
    }

    /**
     * Bounded metadata only; the latest assistant response counts as activity, but an empty chat never does.
     *
     * @param courseId the authorized course identifier
     * @param userId   the student identifier
     * @param asOf     the single server timestamp for this snapshot
     * @param pageable the fixed-size result boundary
     * @return bounded own session metadata without message contents
     */
    @Query("""
            SELECT s.id AS id, SUBSTRING(s.title, 1, 160) AS title, s.chatMode AS mode, s.entityId AS entityId,
                CASE s.chatMode
                    WHEN de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode.LECTURE_CHAT THEN l.title
                    WHEN de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode.PROGRAMMING_EXERCISE_CHAT THEN e.title
                    WHEN de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode.TEXT_EXERCISE_CHAT THEN e.title
                    ELSE NULL END AS entityName,
                MAX(m.sentAt) AS lastActivity
            FROM IrisChatSession s
                JOIN s.messages m
                LEFT JOIN Exercise e ON e.id = s.entityId AND e.course.id = :courseId AND s.chatMode IN (
                    de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode.PROGRAMMING_EXERCISE_CHAT,
                    de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode.TEXT_EXERCISE_CHAT)
                LEFT JOIN Lecture l ON l.id = s.entityId AND l.course.id = :courseId
                AND s.chatMode = de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode.LECTURE_CHAT
            WHERE s.userId = :userId AND s.courseId = :courseId AND m.sentAt <= :asOf
                AND EXISTS (SELECT authored.id FROM IrisMessage authored WHERE authored.session = s
                    AND authored.sender = de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender.USER AND authored.sentAt <= :asOf)
            GROUP BY s.id, s.title, s.chatMode, s.entityId, e.title, l.title
            ORDER BY MAX(m.sentAt) DESC, s.id DESC
            """)
    List<HomeSession> findForCourseHome(@Param("courseId") long courseId, @Param("userId") long userId, @Param("asOf") java.time.ZonedDateTime asOf, Pageable pageable);

    // -------------------------------------------------------------------------
    // Sidebar overview query (course-scoped, all modes)
    // -------------------------------------------------------------------------

    /**
     * Finds a list of {@link IrisChatSession} based on the course and user ID. Filters sessions without messages and sorts them by last activity in descending order.
     *
     * @param courseId The ID of the course.
     * @param userId   The ID of the user.
     * @return A list of chat sessions sorted by last activity (most recent message) in descending order.
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.iris.dao.IrisChatSessionDAO(
                      s,
                      s.entityId,
                      CASE s.chatMode
                          WHEN de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode.LECTURE_CHAT THEN l.title
                          WHEN de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode.PROGRAMMING_EXERCISE_CHAT THEN e.shortName
                          WHEN de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode.TEXT_EXERCISE_CHAT THEN e.shortName
                          ELSE NULL END,
                      MAX(m.sentAt)
                  )
            FROM IrisChatSession s
                LEFT JOIN Exercise e ON e.id = s.entityId AND s.chatMode IN (
                        de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode.PROGRAMMING_EXERCISE_CHAT,
                        de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode.TEXT_EXERCISE_CHAT)
                LEFT JOIN Lecture l ON l.id = s.entityId AND s.chatMode = de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode.LECTURE_CHAT
                LEFT JOIN s.messages m
            WHERE s.userId = :userId
                AND s.courseId = :courseId
                AND (m.sender = de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender.USER
                         OR m.origin = de.tum.cit.aet.artemis.iris.domain.message.IrisMessageOrigin.PROACTIVE_STRUGGLE)
            GROUP BY s, s.entityId, s.chatMode, e.shortName, l.title
            HAVING COUNT(m) > 0
            ORDER BY MAX(m.sentAt) DESC
            """)
    List<IrisChatSessionDAO> findByCourseIdAndUserId(@Param("courseId") long courseId, @Param("userId") long userId);

    // Load the complete history of matching sessions. A switch outside the export window can identify the context inside it.
    @Query("""
            SELECT s
            FROM IrisChatSession s
                JOIN FETCH s.messages message
                LEFT JOIN FETCH message.content
            WHERE s.courseId = :courseId
                AND s.userId = :userId
                AND EXISTS (SELECT m.id FROM IrisMessage m WHERE m.session = s AND m.sentAt BETWEEN :start AND :endTime)
            ORDER BY s.id
            """)
    List<IrisChatSession> findForStudyExport(@Param("courseId") long courseId, @Param("userId") long userId, @Param("start") ZonedDateTime start,
            @Param("endTime") ZonedDateTime endTime);

    // -------------------------------------------------------------------------
    // Session lookup by entity (exercise, lecture, or course)
    // -------------------------------------------------------------------------

    List<IrisChatSession> findByEntityIdAndChatModeAndUserIdOrderByCreationDateDesc(Long entityId, IrisChatMode chatMode, Long userId, Pageable pageable);

    /**
     * Finds the latest chat sessions for the given entity and chat mode, with messages eagerly loaded.
     * Works uniformly for all chat modes: for COURSE_CHAT the entityId equals the courseId.
     *
     * @param entityId the entity ID (exerciseId, lectureId, or courseId depending on chatMode)
     * @param chatMode the chat mode to filter by
     * @param userId   the user ID
     * @param pageable pagination info
     * @return list of sessions with messages
     */
    default List<IrisChatSession> findLatestByEntityIdAndChatModeAndUserIdWithMessages(Long entityId, IrisChatMode chatMode, Long userId, Pageable pageable) {
        List<Long> ids = findByEntityIdAndChatModeAndUserIdOrderByCreationDateDesc(entityId, chatMode, userId, pageable).stream().map(DomainObject::getId).toList();
        if (ids.isEmpty()) {
            return List.of();
        }
        return findSessionsWithMessagesByIdIn(ids);
    }

    // -------------------------------------------------------------------------
    // Shared helper: eager message loading by IDs
    // -------------------------------------------------------------------------

    @EntityGraph(type = LOAD, attributePaths = "messages")
    List<IrisChatSession> findSessionsWithMessagesByIdIn(List<Long> ids);

    // -------------------------------------------------------------------------
    // Course-level admin queries (used by IrisSettingsApi)
    // -------------------------------------------------------------------------

    /**
     * Count the number of chat sessions for a given course.
     *
     * @param courseId the id of the course
     * @return the number of chat sessions in the course
     */
    long countByCourseId(long courseId);

    /**
     * Find all chat sessions with messages for a given course.
     * <p>
     * Note: This query does not use DISTINCT; the return type is {@code Set} to deduplicate results from the LEFT JOIN FETCH.
     * Use {@link #findAllWithMessagesByCourseIdSortedByCreationDate(long)} for sorted results.
     *
     * @param courseId the id of the course
     * @return set of chat sessions with their messages
     */
    @Query("""
            SELECT s
            FROM IrisChatSession s
                LEFT JOIN FETCH s.messages
            WHERE s.courseId = :courseId
            """)
    Set<IrisChatSession> findAllWithMessagesByCourseId(@Param("courseId") long courseId);

    /**
     * Find all chat sessions with messages for a given course, sorted by creation date ascending.
     * Sorting is done in Java because the query returns a {@code Set}.
     *
     * @param courseId the id of the course
     * @return list of chat sessions with their messages, sorted by creation date ascending
     */
    default List<IrisChatSession> findAllWithMessagesByCourseIdSortedByCreationDate(long courseId) {
        return findAllWithMessagesByCourseId(courseId).stream().sorted(Comparator.comparing(IrisChatSession::getCreationDate, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    /**
     * Deletes all chat sessions for a given course.
     *
     * @param courseId The ID of the course.
     */
    @Modifying
    @Transactional // ok because of delete
    void deleteAllByCourseId(long courseId);

    /**
     * Deletes all chat sessions for a given entity (exercise or lecture) in a specific chat mode.
     * <p>
     * Scoping by {@code chatMode} is mandatory because {@code entityId} is not unique across modes:
     * the same numeric id may point to an exercise for {@code *_EXERCISE_CHAT} and to an unrelated
     * lecture for {@code LECTURE_CHAT}. Messages and their content are removed via cascade
     * (CascadeType.ALL + orphanRemoval on {@code IrisSession.messages}).
     *
     * @param chatMode the chat mode (exercise or lecture)
     * @param entityId the id of the underlying entity (exerciseId or lectureId)
     */
    @Modifying
    @Transactional // ok because of delete
    void deleteAllByChatModeAndEntityId(IrisChatMode chatMode, long entityId);

}
