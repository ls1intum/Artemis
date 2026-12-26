package de.tum.cit.aet.artemis.communication.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import jakarta.persistence.LockModeType;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipant;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.dto.ConversationMentionCandidateDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationParticipationExportDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data repository for the ConversationParticipant entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ConversationParticipantRepository extends ArtemisJpaRepository<ConversationParticipant, Long> {

    /**
     * Searches eligible mention recipients, most recent message or reply first. Course-wide channels have implicit course members;
     * Other conversations only include their actual participants who retain course access, including administrators without
     * an explicit course role. Login breaks ties, including members who have never posted.
     * Activity is aggregated once per conversation rather than looked up separately for every matching member. Names containing
     * mention delimiters are excluded before the limit because the editor and posting parser cannot encode them.
     *
     * @param conversationId the current conversation
     * @param courseId       the owning course
     * @param courseWide     whether course membership implies conversation membership
     * @param searchTerm     the normalized login or full-name query, with LIKE metacharacters escaped using {@code !}
     * @param noActivity     a timestamp before any message
     * @param pageable       the result limit
     * @return eligible users in activity order
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.communication.dto.ConversationMentionCandidateDTO(user.firstName, user.lastName, user.login)
            FROM User user
                LEFT JOIN (
                    SELECT message.author.id AS authorId, MAX(message.creationDate) AS latestActivity
                    FROM Post message
                    WHERE message.conversation.id = :conversationId
                    GROUP BY message.author.id
            ) messageActivity ON messageActivity.authorId = user.id
                LEFT JOIN (
                    SELECT reply.author.id AS authorId, MAX(reply.creationDate) AS latestActivity
                    FROM AnswerPost reply
                    WHERE reply.post.conversation.id = :conversationId
                    GROUP BY reply.author.id
            ) replyActivity ON replyActivity.authorId = user.id
            WHERE user.deleted = FALSE
                AND ((:courseWide = TRUE AND EXISTS (
                    SELECT role.id FROM UserCourseRole role WHERE role.user = user AND role.course.id = :courseId
                )) OR (:courseWide = FALSE AND EXISTS (
                    SELECT participant.id FROM ConversationParticipant participant
                    WHERE participant.user = user AND participant.conversation.id = :conversationId
                ) AND (EXISTS (
                    SELECT role.id FROM UserCourseRole role WHERE role.user = user AND role.course.id = :courseId
                ) OR :#{T(de.tum.cit.aet.artemis.account.domain.Authority).ADMIN_AUTHORITY} MEMBER OF user.authorities
                    OR :#{T(de.tum.cit.aet.artemis.account.domain.Authority).SUPER_ADMIN_AUTHORITY} MEMBER OF user.authorities
                )))
                AND LOCATE('[', CONCAT(COALESCE(user.firstName, ''), COALESCE(user.lastName, ''))) = 0
                AND LOCATE(']', CONCAT(COALESCE(user.firstName, ''), COALESCE(user.lastName, ''))) = 0
                AND LOCATE('(', CONCAT(COALESCE(user.firstName, ''), COALESCE(user.lastName, ''))) = 0
                AND LOCATE(')', CONCAT(COALESCE(user.firstName, ''), COALESCE(user.lastName, ''))) = 0
                AND (:searchTerm = ''
                    OR LOWER(user.login) LIKE CONCAT(:searchTerm, '%') ESCAPE '!'
                    OR LOWER(CONCAT(COALESCE(user.firstName, ''), ' ', COALESCE(user.lastName, ''))) LIKE CONCAT('%', :searchTerm, '%') ESCAPE '!')
            ORDER BY GREATEST(
                COALESCE(messageActivity.latestActivity, :noActivity),
                COALESCE(replyActivity.latestActivity, :noActivity)
            ) DESC, user.login ASC
            """)
    List<ConversationMentionCandidateDTO> findMentionCandidates(@Param("conversationId") long conversationId, @Param("courseId") long courseId,
            @Param("courseWide") boolean courseWide, @Param("searchTerm") String searchTerm, @Param("noActivity") ZonedDateTime noActivity, Pageable pageable);

    @Query("""
            SELECT DISTINCT conversationParticipant
            FROM ConversationParticipant conversationParticipant
            WHERE conversationParticipant.conversation.id = :conversationId
                AND conversationParticipant.user.id IN :userIds
            """)
    Set<ConversationParticipant> findConversationParticipantsByConversationIdAndUserIds(@Param("conversationId") Long conversationId, @Param("userIds") Set<Long> userIds);

    @Query("""
            SELECT DISTINCT conversationParticipant
            FROM ConversationParticipant conversationParticipant
            WHERE conversationParticipant.conversation.id = :conversationId
            """)
    Set<ConversationParticipant> findConversationParticipantsByConversationId(@Param("conversationId") Long conversationId);

    @Query("""
            SELECT participant.user
            FROM ConversationParticipant participant
            WHERE participant.conversation.id = :conversationId
            """)
    Set<User> findMemberUsers(long conversationId);

    @Query("""
            SELECT u
            FROM ConversationParticipant participant
                JOIN participant.user u
                LEFT JOIN FETCH u.courseRoles
                LEFT JOIN FETCH u.authorities
            WHERE participant.conversation.id = :conversationId
            """)
    Set<User> findMemberUsersWithRoles(long conversationId);

    @EntityGraph(attributePaths = { "user.courseRoles", "user.authorities" })
    Set<ConversationParticipant> findWithRolesByConversationIdAndUserIdIn(long conversationId, Set<Long> userIds);

    // The caller already has the conversation. Fetching it here also loads every channel subtype.
    @EntityGraph(attributePaths = { "user.courseRoles", "user.authorities" })
    Set<ConversationParticipant> findConversationParticipantsWithUserCourseRolesByConversationId(Long conversationId);

    // Complete this transaction before returning read success: clients immediately reload authoritative counts.
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE ConversationParticipant p
            SET p.lastRead = :now, p.unreadMessagesCount = 0
            WHERE p.user.id = :userId
                AND p.conversation.id = :conversationId
            """)
    void updateLastRead(@Param("userId") Long userId, @Param("conversationId") Long conversationId, @Param("now") ZonedDateTime now);

    /**
     * Mark a message and all subsequent messages as unread.
     *
     * @param conversationId the id of the conversation
     * @param userId         the id of the user
     * @param messageDate    the creation date of the target message
     * @param lastRead       the lastRead timestamp to set (just before messageDate)
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE ConversationParticipant cp
            SET cp.unreadMessagesCount = (
                    SELECT COUNT(p) FROM Post p
                    WHERE p.conversation.id = :conversationId
                    AND p.creationDate >= :messageDate
                    AND p.author.id <> :userId
                ), cp.lastRead = :lastRead
            WHERE cp.conversation.id = :conversationId
                AND cp.user.id = :userId
            """)
    void markFromMessageAsUnread(@Param("conversationId") Long conversationId, @Param("userId") Long userId, @Param("messageDate") ZonedDateTime messageDate,
            @Param("lastRead") ZonedDateTime lastRead);

    // Complete this transaction before returning read success: clients immediately reload authoritative counts.
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE ConversationParticipant p
            SET p.lastRead = :now, p.unreadMessagesCount = 0
            WHERE p.user.id = :userId
                AND p.conversation.id IN :conversationIds
            """)
    void updateMultipleLastRead(@Param("userId") Long userId, @Param("conversationIds") List<Long> conversationIds, @Param("now") ZonedDateTime now);

    boolean existsByConversationIdAndUserId(Long conversationId, Long userId);

    /**
     * Creates the participant of a user in a conversation unless the user already is one, in one statement.
     * <p>
     * Several requests create the same participant at once, for example the three message requests the client sends when a student opens a course-wide channel for the first
     * time. Checking inside the insert leaves no gap between the check and the insert, but two such statements that run at the same instant still both find the participant
     * missing, and the later one fails on the unique index {@code conversation_participant_uq}, which Hibernate logs at WARN. That is what the three requests of the client do,
     * because they run the same steps in lockstep. Call {@link #createIfAbsent} instead, which makes them wait for each other.
     * <p>
     * The participant is not a favorite, not hidden and not muted, like {@link ConversationParticipant#createWithDefaultValues}.
     *
     * @param conversationId      the id of the conversation
     * @param userId              the id of the user
     * @param isModerator         whether the user moderates the conversation
     * @param lastRead            the time the user read the conversation last
     * @param unreadMessagesCount the number of messages the user has not read
     * @return 1 if the participant was created, 0 if it existed or the conversation or the user does not exist
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            INSERT INTO ConversationParticipant (conversation, user, isModerator, isFavorite, isHidden, isMuted, lastRead, unreadMessagesCount)
            SELECT conversation, user, :isModerator, FALSE, FALSE, FALSE, :lastRead, :unreadMessagesCount
            FROM Conversation conversation, User user
            WHERE conversation.id = :conversationId
                AND user.id = :userId
                AND NOT EXISTS (
                    SELECT 1
                    FROM ConversationParticipant existing
                    WHERE existing.conversation = conversation
                        AND existing.user = user
                )
            """)
    int insertIfAbsent(@Param("conversationId") Long conversationId, @Param("userId") Long userId, @Param("isModerator") boolean isModerator,
            @Param("lastRead") ZonedDateTime lastRead, @Param("unreadMessagesCount") Long unreadMessagesCount);

    /**
     * Locks the row of a conversation until the end of the surrounding transaction. Every transaction that wants the lock waits until the one that holds it has committed.
     * The lock is released at the end of the transaction, so this only has an effect inside a transaction that also does the work, see {@link #lockAndInsertIfAbsent}.
     *
     * @param conversationId the id of the conversation
     * @return the id of the conversation, empty if it does not exist
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT conversation.id
            FROM Conversation conversation
            WHERE conversation.id = :conversationId
            """)
    Optional<Long> lockConversation(@Param("conversationId") Long conversationId);

    /**
     * Creates the participant like {@link #insertIfAbsent}, after taking the lock on the conversation in the same transaction.
     * <p>
     * Requests that create a participant of the same conversation at the same time queue up on the lock. The one that gets it inserts and commits, and the others then
     * run their statement in a new snapshot that contains the participant, so they insert nothing and no request fails on the unique index. The lock is per conversation and is
     * held only for the one insert, which happens once per user and conversation.
     *
     * @param conversationId      the id of the conversation
     * @param userId              the id of the user
     * @param isModerator         whether the user moderates the conversation
     * @param lastRead            the time the user read the conversation last
     * @param unreadMessagesCount the number of messages the user has not read
     * @return 1 if the participant was created, 0 if it existed or the conversation or the user does not exist
     */
    @Transactional // ok because the lock only holds for the insert if both are one transaction
    default int lockAndInsertIfAbsent(Long conversationId, Long userId, boolean isModerator, ZonedDateTime lastRead, Long unreadMessagesCount) {
        lockConversation(conversationId);
        return insertIfAbsent(conversationId, userId, isModerator, lastRead, unreadMessagesCount);
    }

    /**
     * Creates the participant of a user in a conversation unless the user already is one, also when another request creates it at the very same time.
     * <p>
     * Concurrent requests wait for each other on the lock of {@link #lockAndInsertIfAbsent}, so normally exactly one of them inserts and the others find the participant. If
     * the unique index refuses an insert anyway, or on MySQL (REPEATABLE READ) the database rolls back a deadlock victim, the other request created the participant. This
     * method counts both as "exists". The deadlock victim retries a few times, because the other request may not have committed yet when the victim looks. An integrity
     * violation while the participant does not exist, for example a missing user, is a real error.
     *
     * @param conversationId      the id of the conversation
     * @param userId              the id of the user
     * @param isModerator         whether the user moderates the conversation
     * @param lastRead            the time the user read the conversation last
     * @param unreadMessagesCount the number of messages the user has not read
     * @return true if this call created the participant, false if it existed already or another request created it
     */
    default boolean createIfAbsent(Long conversationId, Long userId, boolean isModerator, ZonedDateTime lastRead, Long unreadMessagesCount) {
        int maxAttempts = 3;
        for (int attempt = 1;; attempt++) {
            try {
                return lockAndInsertIfAbsent(conversationId, userId, isModerator, lastRead, unreadMessagesCount) == 1;
            }
            catch (DataIntegrityViolationException e) {
                if (existsByConversationIdAndUserId(conversationId, userId)) {
                    return false;
                }
                throw e;
            }
            catch (PessimisticLockingFailureException e) {
                if (existsByConversationIdAndUserId(conversationId, userId)) {
                    return false;
                }
                if (attempt >= maxAttempts) {
                    throw e;
                }
            }
        }
    }

    @Query("""
            SELECT DISTINCT conversationParticipant.conversation.id
            FROM ConversationParticipant conversationParticipant
            WHERE conversationParticipant.user.id = :userId
                AND conversationParticipant.conversation.course.id = :courseId
            """)
    List<Long> findConversationIdsByUserIdAndCourseId(@Param("userId") Long userId, @Param("courseId") Long courseId);

    @Query("""
            SELECT cp.user.id
            FROM ConversationParticipant cp
            WHERE cp.conversation.id = :conversationId
            """)
    Set<Long> findUserIdsByConversationId(@Param("conversationId") long conversationId);

    /**
     * Counts how many of the given conversations the user may read.
     * <p>
     * Written as an {@code EXISTS} rather than a join to the participants. Joining produces a row per participant, so
     * a course-wide channel with several thousand members multiplies the conversation out that many times and the
     * {@code DISTINCT} then sorts it all back down again - the cost grew with the size of the cohort rather than with
     * the number of conversations asked about, and this runs on every message fetch. {@code EXISTS} stops at the first
     * membership row and reads it through the unique index on (conversation_id, user_id).
     *
     * @param conversationIds the conversations to check
     * @param userId          the user whose access is being checked
     * @param courseId        the course the conversations must belong to
     * @param isTutor         whether the user may access channels before their release
     * @param now             the time used to check exercise and exam visibility
     * @return how many of the given conversations the user may read
     */
    @Query("""
            SELECT COUNT(conversation.id)
            FROM Conversation conversation
                LEFT JOIN Channel channel ON channel.id = conversation.id
                LEFT JOIN channel.exercise exercise
                LEFT JOIN channel.exam exam
            WHERE conversation.id IN :conversationIds
                AND conversation.course.id = :courseId
                AND (
                    (TYPE(conversation) = Channel AND TREAT(conversation AS Channel).isCourseWide = TRUE)
                    OR EXISTS (
                        SELECT 1
                        FROM ConversationParticipant participant
                        WHERE participant.conversation.id = conversation.id
                            AND participant.user.id = :userId
                    )
                )
                AND (:isTutor = TRUE OR (
                    (exercise.id IS NULL OR (exercise.exerciseGroup IS NULL AND (exercise.releaseDate IS NULL OR exercise.releaseDate < :now)))
                    AND (exercise.id IS NOT NULL OR exam.id IS NULL OR exam.visibleDate < :now)
                ))
            """)
    long countAccessibleConversations(@Param("conversationIds") Collection<Long> conversationIds, @Param("userId") Long userId, @Param("courseId") Long courseId,
            @Param("isTutor") boolean isTutor, @Param("now") ZonedDateTime now);

    /**
     * Verifies that the user has access to all specified conversations.
     * Throws AccessForbiddenException if one or more conversations are not accessible.
     *
     * @param conversationIds collection of conversation IDs
     * @param userId          ID of the user
     * @param courseId        ID of the course
     * @param isTutor         whether the user may access channels before their release
     * @throws AccessForbiddenException if access is denied to one or more conversations
     */
    default void userHasAccessToAllConversationsElseThrow(Collection<Long> conversationIds, Long userId, Long courseId, boolean isTutor) {
        long accessibleCount = countAccessibleConversations(conversationIds, userId, courseId, isTutor, ZonedDateTime.now());
        if (accessibleCount != conversationIds.size()) {
            if (conversationIds.size() == 1) {
                throw new AccessForbiddenException("Conversation", conversationIds.iterator().next());
            }
            throw new AccessForbiddenException("Conversation", conversationIds);
        }
    }

    Optional<ConversationParticipant> findConversationParticipantByConversationIdAndUserId(Long conversationId, Long userId);

    /**
     * Finds all conversation participations for a user for GDPR data export. Legacy conversations without a course retain a blank course title.
     *
     * @param userId the ID of the user
     * @return list of all conversation participations for the user
     */
    @Query("""
            SELECT COALESCE(course.title, ''),
                CASE TYPE(c)
                    WHEN Channel THEN 'Channel'
                    WHEN GroupChat THEN 'Group Chat'
                    WHEN OneToOneChat THEN 'Direct Message'
                    ELSE 'Unknown'
                END,
                CASE TYPE(c)
                    WHEN Channel THEN COALESCE(TREAT(c AS Channel).name, '')
                    WHEN GroupChat THEN COALESCE(TREAT(c AS GroupChat).name, CONCAT('Group Chat #', c.id))
                    WHEN OneToOneChat THEN CONCAT('Direct Message #', c.id)
                    ELSE ''
                END,
                cp.isModerator, cp.isMuted, cp.isHidden, cp.isFavorite, cp.lastRead
            FROM ConversationParticipant cp
                JOIN cp.conversation c
                LEFT JOIN c.course course
            WHERE cp.user.id = :userId
            ORDER BY course.title, c.creationDate DESC
            """)
    List<ConversationParticipationExportDTO> findParticipationsForExportByUserId(@Param("userId") long userId);

    boolean existsByConversationIdAndUserIdAndIsModeratorTrue(long conversationId, long userId);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE ConversationParticipant cp
            SET cp.isModerator = :moderator
            WHERE cp.conversation.id = :channelId
                AND cp.user.id IN :userIds
            """)
    void setModeratorStatus(long channelId, Collection<Long> userIds, boolean moderator);

    @Query("""
            SELECT cp.user.id
            FROM ConversationParticipant cp
            WHERE cp.conversation.id = :channelId
                AND cp.user.id IN :userIds
            """)
    Set<Long> findExistingMemberIds(long channelId, Collection<Long> userIds);

    /**
     * Grant moderation without overwriting read state or preferences. Course-wide members may have no participant row yet.
     *
     * @param channel the channel being moderated
     * @param users   authorized course members
     */
    @Transactional // ok because grants and creation of missing course-wide memberships must succeed together
    default void grantModeration(Channel channel, Set<User> users) {
        if (users.isEmpty()) {
            return;
        }
        var ids = users.stream().map(User::getId).toList();
        if (!channel.getIsCourseWide()) {
            setModeratorStatus(channel.getId(), ids, true);
            return;
        }

        var existing = findExistingMemberIds(channel.getId(), ids);
        if (!existing.isEmpty()) {
            setModeratorStatus(channel.getId(), existing, true);
        }
        var missing = users.stream().filter(user -> !existing.contains(user.getId())).map(user -> {
            var participant = ConversationParticipant.createWithDefaultValues(user, channel);
            participant.setIsModerator(true);
            return participant;
        }).toList();
        saveAll(missing);
    }

    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM ConversationParticipant cp
            WHERE cp.conversation.id = :conversationId
                AND cp.user.id IN :userIds
            """)
    int removeMembers(long conversationId, Collection<Long> userIds);

    Integer countByConversationId(Long conversationId);

    @Transactional // ok because of delete
    @Modifying
    void deleteAllByConversationId(Long conversationId);

    /**
     * Deletes all conversation participants (channel/conversation memberships and their read state) of every
     * conversation belonging to the given course. Used by the course reset to remove the per-user membership data while
     * the conversation/channel structure itself is preserved.
     *
     * @param courseId the id of the course whose conversation participants should be deleted
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM ConversationParticipant conversationParticipant
            WHERE conversationParticipant.conversation.course.id = :courseId
            """)
    void deleteAllByConversationCourseId(@Param("courseId") long courseId);

    /**
     * Checks if the user has a conversation in the course whose unread count is positive and that is not muted. This covers what
     * the check of the posts of a course cannot see: a reply in a thread raises the count, but is no new top-level post.
     *
     * @param courseId the id of the course
     * @param userId   the id of the user
     * @param isTutor  whether the user may see channels before their release
     * @param now      the time used to check exercise and exam visibility
     * @return true if the user has a conversation with unread messages in the course, false otherwise
     */
    @Query("""
            SELECT COUNT(conversationParticipant.id) > 0
            FROM ConversationParticipant conversationParticipant
                LEFT JOIN Channel channel ON channel.id = conversationParticipant.conversation.id
                LEFT JOIN channel.exercise exercise
                LEFT JOIN channel.exam exam
            WHERE conversationParticipant.conversation.course.id = :courseId
                AND conversationParticipant.user.id = :userId
                AND conversationParticipant.unreadMessagesCount > 0
                AND conversationParticipant.isMuted = FALSE
                AND (:isTutor = TRUE OR (
                    (exercise.id IS NULL OR (exercise.exerciseGroup IS NULL AND (exercise.releaseDate IS NULL OR exercise.releaseDate < :now)))
                    AND (exercise.id IS NOT NULL OR exam.id IS NULL OR exam.visibleDate < :now)
                ))
            """)
    boolean userHasConversationWithUnreadCountInCourse(@Param("courseId") Long courseId, @Param("userId") Long userId, @Param("isTutor") boolean isTutor,
            @Param("now") ZonedDateTime now);

    /**
     * Remove a deleted top-level post from recipients' unread counts only when it was newer than their read position.
     * The post author never counted their own post, even when a moderator performs the deletion. Unread replies remain counted.
     *
     * @param conversationId conversationId id of the conversation with participants
     * @param authorId       id of the post author, rather than the user deleting the post
     * @param creationDate   creation date of the deleted post
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE ConversationParticipant conversationParticipant
            SET conversationParticipant.unreadMessagesCount = conversationParticipant.unreadMessagesCount - 1
            WHERE conversationParticipant.conversation.id = :conversationId
                AND conversationParticipant.user.id <> :authorId
                AND (conversationParticipant.lastRead IS NULL OR conversationParticipant.lastRead < :creationDate)
                AND conversationParticipant.unreadMessagesCount > 0
                AND conversationParticipant.unreadMessagesCount IS NOT NULL
            """)
    void decrementUnreadMessagesCountOfParticipants(@Param("conversationId") Long conversationId, @Param("authorId") Long authorId,
            @Param("creationDate") ZonedDateTime creationDate);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE ConversationParticipant cp
            SET cp.isFavorite = :enabled
            WHERE cp.conversation.id = :conversationId
                AND cp.user.id = :userId
            """)
    int updateFavorite(long conversationId, long userId, boolean enabled);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE ConversationParticipant cp
            SET cp.isHidden = :enabled
            WHERE cp.conversation.id = :conversationId
                AND cp.user.id = :userId
            """)
    int updateHidden(long conversationId, long userId, boolean enabled);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE ConversationParticipant cp
            SET cp.isMuted = :enabled
            WHERE cp.conversation.id = :conversationId
                AND cp.user.id = :userId
            """)
    int updateMuted(long conversationId, long userId, boolean enabled);
}
