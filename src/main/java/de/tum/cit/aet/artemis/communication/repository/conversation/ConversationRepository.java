package de.tum.cit.aet.artemis.communication.repository.conversation;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.domain.conversation.ChatListEntry;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.communication.dto.GeneralConversationInfo;
import de.tum.cit.aet.artemis.communication.dto.PostingConversationRowDTO;
import de.tum.cit.aet.artemis.communication.dto.UserConversationInfo;
import de.tum.cit.aet.artemis.communication.repository.PostTutorSuggestionRepository;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ConversationRepository extends ArtemisJpaRepository<Conversation, Long>, PostTutorSuggestionRepository {

    /**
     * Deletes a course's posts before its conversations. MySQL can leave replies behind when the database cascades
     * from a conversation through multiple posts. For the same reason, remove the tutor suggestion messages
     * before deleting the posts. Participants are deleted with their conversations.
     *
     * @param courseId the id of the course
     */
    @Transactional // ok because the deletes must succeed together
    default void deleteAllByCourseId(long courseId) {
        deletePostsByCourseId(courseId);
        deleteConversationsByCourseId(courseId);
    }

    /**
     * Deletes the posts of a course without removing the conversations, also used when resetting the course.
     *
     * @param courseId the id of the course
     */
    @Transactional // ok because the messages and their post must be deleted together
    default void deletePostsByCourseId(long courseId) {
        deleteTutorSuggestionMessages(findTutorSessionIdsByCourseId(courseId));
        deleteCoursePosts(courseId);
    }

    @Query("""
            SELECT s.id
            FROM IrisTutorSuggestionSession s
                JOIN Post p ON p.id = s.postId
            WHERE p.conversation.course.id = :courseId
            ORDER BY s.id
            """)
    List<Long> findTutorSessionIdsByCourseId(@Param("courseId") long courseId);

    @Modifying
    @Query("""
            DELETE FROM Post p
            WHERE p.conversation.course.id = :courseId
            """)
    void deleteCoursePosts(@Param("courseId") long courseId);

    @Modifying
    @Query("""
            DELETE FROM Conversation conversation
            WHERE conversation.course.id = :courseId
            """)
    void deleteConversationsByCourseId(@Param("courseId") long courseId);

    /**
     * Deletes the posts first for the same reason as {@link #deleteAllByCourseId(long)}.
     *
     * @param conversationId the id of the conversation
     */
    @Transactional // ok because a failed conversation delete must leave its posts intact
    default void deleteConversation(long conversationId) {
        deleteTutorSuggestionMessages(findTutorSessionIdsByConversationId(conversationId));
        deletePostsByConversationId(conversationId);
        deleteConversationById(conversationId);
    }

    @Query("""
            SELECT s.id
            FROM IrisTutorSuggestionSession s
                JOIN Post p ON p.id = s.postId
            WHERE p.conversation.id = :conversationId
            ORDER BY s.id
            """)
    List<Long> findTutorSessionIdsByConversationId(@Param("conversationId") long conversationId);

    @Modifying
    @Query("""
            DELETE FROM Post p
            WHERE p.conversation.id = :conversationId
            """)
    void deletePostsByConversationId(@Param("conversationId") long conversationId);

    @Modifying
    @Query("""
            DELETE FROM Conversation conversation
            WHERE conversation.id = :conversationId
            """)
    void deleteConversationById(@Param("conversationId") long conversationId);

    @EntityGraph(attributePaths = { "conversationParticipants.user", "course", "creator" })
    Optional<Conversation> findWithParticipantsById(long conversationId);

    @Query("""
            SELECT conversation.id, conversation.course.id,
                CASE WHEN channel.id IS NOT NULL THEN 'channel' WHEN groupChat.id IS NOT NULL THEN 'groupChat' ELSE 'oneToOneChat' END,
                COALESCE(channel.name, groupChat.name), channel.isPublic, channel.isAnnouncementChannel, channel.isArchived, channel.isCourseWide,
                conversation.lastMessageDate, exercise.id, exercise.releaseDate, exercise.exerciseGroup.id IS NOT NULL, exam.id, exam.visibleDate
            FROM Conversation conversation
                LEFT JOIN Channel channel ON channel.id = conversation.id
                LEFT JOIN channel.exercise exercise
                LEFT JOIN channel.exam exam
                LEFT JOIN GroupChat groupChat ON groupChat.id = conversation.id
            WHERE conversation.id IN :conversationIds
            """)
    List<PostingConversationRowDTO> findPostingConversations(@Param("conversationIds") Collection<Long> conversationIds);

    /**
     * What decides whether a user may read a conversation. The caller adds the role of the user in the course.
     *
     * @param courseId          the id of the course of the conversation
     * @param courseWide        whether the conversation is a course-wide channel, which every member of the course may read
     * @param visibleToStudents false for a channel whose exercise or exam is not visible to students yet, see {@link Channel#isVisibleToStudents()}
     * @param member            whether the user is a participant of the conversation
     */
    record ConversationAccess(Long courseId, boolean courseWide, boolean visibleToStudents, boolean member) {
    }

    @Query("""
            SELECT conversation.course.id,
                COALESCE(channel.isCourseWide, FALSE),
                CASE WHEN exercise.id IS NOT NULL
                    THEN CASE WHEN exercise.exerciseGroup IS NULL AND (exercise.releaseDate IS NULL OR exercise.releaseDate < :now) THEN TRUE ELSE FALSE END
                    ELSE CASE WHEN exam.id IS NULL OR exam.visibleDate < :now THEN TRUE ELSE FALSE END
                END,
                CASE WHEN EXISTS (
                    SELECT 1
                    FROM ConversationParticipant participant
                    WHERE participant.conversation.id = conversation.id
                        AND participant.user.login = :login
                ) THEN TRUE ELSE FALSE END
            FROM Conversation conversation
                LEFT JOIN Channel channel ON channel.id = conversation.id
                LEFT JOIN channel.exercise exercise
                LEFT JOIN channel.exam exam
            WHERE conversation.id = :conversationId
            """)
    Optional<ConversationAccess> findAccess(@Param("conversationId") long conversationId, @Param("login") String login, @Param("now") ZonedDateTime now);

    /**
     * Checks whether the conversation belongs to the given course and the user takes part in it, or the conversation is a course-wide channel.
     *
     * @param conversationId the id of the conversation
     * @param courseId       the id of the course the conversation is expected to belong to
     * @param userId         the id of the user
     * @return true if the user may use the conversation
     */
    @Query("""
            SELECT COUNT(conv.id) > 0
            FROM Conversation conv
                LEFT JOIN ConversationParticipant cp
                    ON cp.conversation.id = conv.id
                AND cp.user.id = :userId
                LEFT JOIN Channel channel
                    ON channel.id = conv.id
            WHERE conv.id = :conversationId
                AND conv.course.id = :courseId
                AND (
                    cp.id IS NOT NULL
                    OR channel.isCourseWide = TRUE
                )
            """)
    boolean isConversationOfCourseAccessibleByUser(@Param("conversationId") long conversationId, @Param("courseId") long courseId, @Param("userId") long userId);

    /**
     * Retrieves a list of user-related information for the provided conversations for the given user
     *
     * @param conversationIds a list of conversation ids you want to retrieve information for
     * @param userId          the user id the information is related to
     * @return a list of user-related conversation info for the provided conversations
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.communication.dto.UserConversationInfo (
                conv.id,
                cp.id,
                cp.isModerator,
                cp.isFavorite,
                cp.isHidden,
                cp.isMuted,
                cp.lastRead,
                (CASE WHEN cp.unreadMessagesCount IS NULL THEN COUNT(p.id) ELSE cp.unreadMessagesCount END)
            )
            FROM Conversation conv
                LEFT JOIN Channel channel ON conv.id = channel.id
                LEFT JOIN FETCH ConversationParticipant cp ON conv.id = cp.conversation.id AND cp.user.id = :userId
                LEFT JOIN Post p ON conv.id = p.conversation.id AND p.author.id <> :userId AND (channel.isCourseWide = TRUE AND cp.lastRead IS NULL)
            WHERE conv.id IN :conversationIds
                AND (channel.isCourseWide = TRUE OR (conv.id = cp.conversation.id AND cp.user.id = :userId))
            GROUP BY conv.id, cp.id, cp.isModerator, cp.isFavorite, cp.isHidden, cp.lastRead, cp.unreadMessagesCount
            """)
    List<UserConversationInfo> getUserInformationForConversations(@Param("conversationIds") Iterable<Long> conversationIds, @Param("userId") Long userId);

    /**
     * Retrieves a list of general information for the provided conversations
     *
     * @param conversationIds a list of conversation ids you want to retrieve information for
     * @return a list of user-related conversation info for the provided conversations
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.communication.dto.GeneralConversationInfo (
                conv.id,
                COUNT(cp.user.id)
            )
            FROM Conversation conv
                LEFT JOIN conv.conversationParticipants cp
            WHERE conv.id IN :conversationIds
            GROUP BY conv.id
            """)
    List<GeneralConversationInfo> getGeneralInformationForConversations(@Param("conversationIds") Iterable<Long> conversationIds);

    // A reply can raise the unread counter without creating a new top-level post.
    @Query("""
            SELECT EXISTS (
                SELECT 1 FROM Conversation c
                    LEFT JOIN c.conversationParticipants cp ON cp.user.id = :userId
                    LEFT JOIN Channel ch ON c.id = ch.id
                    LEFT JOIN ch.exercise exercise
                    LEFT JOIN ch.exam exam
                WHERE c.course.id = :courseId
                    AND (cp.id IS NULL OR cp.isMuted = FALSE)
                    AND (:isTutor = TRUE OR (
                        (exercise.id IS NULL OR (exercise.exerciseGroup IS NULL AND (exercise.releaseDate IS NULL OR exercise.releaseDate < :now)))
                        AND (exercise.id IS NOT NULL OR exam.id IS NULL OR exam.visibleDate < :now)
                    ))
                    AND (cp.unreadMessagesCount > 0 OR EXISTS (
                        SELECT 1 FROM c.posts p
                        WHERE p.author.id <> :userId
                            AND (p.creationDate > cp.lastRead OR (ch.isCourseWide = TRUE AND cp.id IS NULL))
                    ))
            )
            """)
    boolean userHasUnreadMessageInCourse(long courseId, long userId, boolean isTutor, ZonedDateTime now);

    // Empty direct chats are only visible to the creator. Keep direct chats first as in the two separate lists.
    @Query("""
            SELECT chat.id, chat.creationDate, chat.lastMessageDate,
                creator.id, creator.login, creator.firstName, creator.lastName, creator.imageUrl,
                chatMember.id, chatMember.login, chatMember.firstName, chatMember.lastName, chatMember.imageUrl, memberRole.role,
                (TYPE(chat) = GroupChat), TREAT(chat AS GroupChat).name
            FROM Conversation chat
                JOIN chat.conversationParticipants requestingParticipant ON requestingParticipant.user.id = :userId
                JOIN chat.conversationParticipants participant
                JOIN participant.user chatMember
                LEFT JOIN chatMember.courseRoles memberRole ON memberRole.course.id = :courseId
                LEFT JOIN chat.creator creator
            WHERE chat.course.id = :courseId
                AND (TYPE(chat) = GroupChat OR (TYPE(chat) = OneToOneChat AND (chat.lastMessageDate IS NOT NULL OR chat.creator.id = :userId)))
            ORDER BY CASE WHEN TYPE(chat) = OneToOneChat THEN 0 ELSE 1 END, chat.lastMessageDate DESC
            """)
    List<ChatListEntry> findVisibleChatListEntries(long courseId, long userId);

    @Query("""
            SELECT DISTINCT c
            FROM Conversation c
            WHERE c.course.id = :courseId
                AND TYPE(c) = Channel
                AND c.isCourseWide = TRUE
                AND c.id NOT IN (
                    SELECT cp.conversation.id
                    FROM ConversationParticipant cp
                    WHERE cp.user.id = :userId
                )
            """)
    List<Channel> findAllCourseWideChannelsByUserIdAndCourseIdWithoutConversationParticipant(@Param("courseId") Long courseId, @Param("userId") Long userId);

    @Async
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE Conversation c
            SET c.lastMessageDate = :now
            WHERE c.id = :conversationId
            """)
    void updateLastMessageDateAsync(@Param("conversationId") Long conversationId, @Param("now") ZonedDateTime now);

    long countByCourseId(long courseId);
}
