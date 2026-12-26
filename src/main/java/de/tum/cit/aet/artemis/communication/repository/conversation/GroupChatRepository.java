package de.tum.cit.aet.artemis.communication.repository.conversation;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.communication.domain.conversation.ChatListEntry;
import de.tum.cit.aet.artemis.communication.domain.conversation.GroupChat;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface GroupChatRepository extends ArtemisJpaRepository<GroupChat, Long> {

    /**
     * Reads every member and their roles in this course, including chats that have no messages yet.
     *
     * @param courseId the ID of the course
     * @param userId   the ID of the requesting participant
     * @return rows for the user's group chats in descending last-message date order
     */
    @Query("""
            SELECT chat.id, chat.creationDate, chat.lastMessageDate,
                creator.id, creator.login, creator.firstName, creator.lastName, creator.imageUrl,
                chatMember.id, chatMember.login, chatMember.firstName, chatMember.lastName, chatMember.imageUrl, memberRole.role,
                TRUE, chat.name
            FROM GroupChat chat
                JOIN chat.conversationParticipants requestingParticipant ON requestingParticipant.user.id = :userId
                JOIN chat.conversationParticipants participant
                JOIN participant.user chatMember
                LEFT JOIN chatMember.courseRoles memberRole ON memberRole.course.id = :courseId
                LEFT JOIN chat.creator creator
            WHERE chat.course.id = :courseId
            ORDER BY chat.lastMessageDate DESC
            """)
    List<ChatListEntry> findVisibleChatListEntries(@Param("courseId") Long courseId, @Param("userId") Long userId);

    /**
     * Find an existing group chat in a given course with the exact set of participants.
     * <p>
     * This query checks if a group chat exists with the specified participants in a course.
     * It ensures that:
     * - The group chat contains all the provided participants.
     * - The group chat does not include any additional participants.
     * <p>
     * The query uses two subqueries:
     * 1. The first subquery counts how many of the given participants are in the group chat.
     * It ensures that all provided participants are part of the group.
     * 2. The second subquery counts all participants in the group chat.
     * It ensures that there are no extra participants outside the provided set.
     *
     * @param courseId         the ID of the course in which to search for the group chat
     * @param participantIds   the IDs of the users to search for in the group chat
     * @param participantCount the total number of participants expected in the group chat
     * @return an optional group chat with the exact set of participants, if one exists
     */
    @Query("""
            SELECT gc
            FROM GroupChat gc
            WHERE gc.course.id = :courseId
                AND (SELECT COUNT(cp)
                    FROM gc.conversationParticipants cp
                    WHERE cp.user.id IN :participantIds
                  ) = :participantCount
                AND (SELECT COUNT(cp2)
                    FROM gc.conversationParticipants cp2
                  ) = :participantCount
            """)
    Optional<GroupChat> findGroupChatWithExactParticipants(@Param("courseId") Long courseId, @Param("participantIds") List<Long> participantIds,
            @Param("participantCount") long participantCount);

    Integer countByCreatorIdAndCourseId(Long creatorId, Long courseId);
}
