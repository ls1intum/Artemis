package de.tum.cit.aet.artemis.communication.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.dto.CoursePostExportDTO;
import de.tum.cit.aet.artemis.communication.dto.PostRowDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data repository for the Post entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface PostRepository extends ArtemisJpaRepository<Post, Long>, JpaSpecificationExecutor<Post>, PostTutorSuggestionRepository {

    /**
     * Finds the messages of a conversation of the course whose text contains the given reference, for example the path of an uploaded file.
     *
     * @param conversationId the id of the conversation
     * @param courseId       the id of the course the conversation belongs to
     * @param needle         the text to look for
     * @return the ids of the messages
     */
    @Query("""
            SELECT post.id
            FROM Post post
            WHERE post.conversation.id = :conversationId
                AND post.conversation.course.id = :courseId
                AND LOCATE(:needle, post.content) > 0
            """)
    Set<Long> findIdsOfPostsReferencing(@Param("conversationId") long conversationId, @Param("courseId") long courseId, @Param("needle") String needle);

    /**
     * Deletes a post and its tutor suggestions. MySQL can leave messages or their content behind when a post has
     * multiple sessions or a session has multiple messages. Delete the messages directly so the database only
     * needs to cascade from each message to its content and from the post to the empty sessions.
     *
     * @param postId the id of the post
     */
    @Transactional // ok because the messages and their post must be deleted together
    default void deletePost(long postId) {
        deleteTutorSuggestionMessages(findTutorSessionIdsByPostId(postId));
        deletePostById(postId);
    }

    @Modifying
    @Query("""
            DELETE FROM Post p
            WHERE p.id = :postId
            """)
    void deletePostById(@Param("postId") long postId);

    /**
     * Finds the posts of a plagiarism case.
     *
     * @param plagiarismCaseId ID of the plagiarism case
     * @return the posts without answers and reactions
     */
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.communication.dto.PostRowDTO(
                p.id,
                NEW de.tum.cit.aet.artemis.communication.dto.PostingAuthorRowDTO(author.id, author.firstName, author.lastName, author.login, author.imageUrl),
                p.creationDate, p.updatedDate, p.content, p.title, p.visibleForStudents, p.displayPriority, p.resolved, p.hasForwardedMessages, p.conversation.id, p.plagiarismCase.id)
            FROM Post p
                LEFT JOIN p.author author
            WHERE p.plagiarismCase.id = :plagiarismCaseId
            ORDER BY p.id
            """)
    List<PostRowDTO> findRowsByPlagiarismCaseId(@Param("plagiarismCaseId") long plagiarismCaseId);

    /**
     * Retrieves a post by ID or throws an EntityNotFoundException if not found,
     * only if it is not associated with a conversation.
     *
     * @param postId ID of the post
     * @return the found post
     * @throws EntityNotFoundException if the post is not found or belongs to a conversation
     */
    default Post findPostByIdElseThrow(Long postId) throws EntityNotFoundException {
        return getValueElseThrow(findById(postId).filter(post -> post.getConversation() == null), postId);
    }

    /**
     * Retrieves a post by ID or throws an EntityNotFoundException if not found.
     * This method includes message posts (with or without a conversation).
     *
     * @param postId ID of the post
     * @return the found post
     * @throws EntityNotFoundException if the post is not found
     */
    default Post findPostOrMessagePostByIdElseThrow(Long postId) throws EntityNotFoundException {
        return getValueElseThrow(findById(postId), postId);
    }

    /**
     * Finds all posts within the given conversation.
     *
     * @param conversationId ID of the conversation
     * @return number of posts in the conversation
     */
    @Query("""
            SELECT COUNT(DISTINCT p.id)
            FROM Post p
            WHERE p.conversation.id = :conversationId
            """)
    long countByConversationId(@Param("conversationId") Long conversationId);

    /**
     * Finds all posts related to a specific course via conversations.
     *
     * @param courseId ID of the course
     * @return collection of posts associated with the course
     */
    @Query("""
            SELECT COUNT(DISTINCT p.id)
            FROM Post p
            WHERE p.conversation.course.id = :courseId
            """)
    long countPostsByCourseId(@Param("courseId") Long courseId);

    /**
     * Finds all posts related to a specific course via conversations.
     *
     * @param courseId ID of the course
     * @return list of posts associated with the course
     */
    @Query("""
            SELECT p
            FROM Post p
                LEFT JOIN FETCH p.author
                LEFT JOIN FETCH p.conversation
            WHERE p.conversation.course.id = :courseId
            """)
    List<Post> findAllByCourseId(@Param("courseId") long courseId);

    /**
     * @param courseId course being archived
     * @return posts with their author login and conversation ID, including posts without an author
     */
    @Query("""
            SELECT p.id, author.login, p.creationDate, p.content, p.conversation.id, NULL
            FROM Post p
                LEFT JOIN p.author author
            WHERE p.conversation.course.id = :courseId
            """)
    List<CoursePostExportDTO> findPostsForCourseExport(@Param("courseId") long courseId);

    /**
     * Finds the posts with the given IDs.
     *
     * @param ids the post IDs
     * @return the posts without answers and reactions
     */
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.communication.dto.PostRowDTO(
                p.id,
                NEW de.tum.cit.aet.artemis.communication.dto.PostingAuthorRowDTO(author.id, author.firstName, author.lastName, author.login, author.imageUrl),
                p.creationDate, p.updatedDate, p.content, p.title, p.visibleForStudents, p.displayPriority, p.resolved, p.hasForwardedMessages, p.conversation.id, p.plagiarismCase.id)
            FROM Post p
                LEFT JOIN p.author author
            WHERE p.id IN :ids
            ORDER BY p.id
            """)
    List<PostRowDTO> findRowsByIdIn(@Param("ids") Collection<Long> ids);

    /**
     * Counts how many of the given posts are accessible to a specific user.
     * A post is accessible if it's in a course-wide channel or the user is a participant.
     *
     * @param postIds collection of post IDs
     * @param userId  ID of the user
     * @return number of accessible posts
     */
    @Query("""
            SELECT COUNT(DISTINCT post.id)
            FROM Post post
                LEFT JOIN post.conversation conv
                LEFT JOIN conv.conversationParticipants cp
            WHERE post.id IN :postIds
                AND (
                    (TYPE(conv) = Channel AND TREAT(conv AS Channel).isCourseWide = TRUE)
                    OR (cp.user.id = :userId)
                )
            """)
    long countAccessiblePosts(@Param("postIds") Collection<Long> postIds, @Param("userId") Long userId);

    /**
     * Returns only IDs readable through the original conversation, without granting access through forwards.
     *
     * @param postIds message IDs to check
     * @param userId  requesting user ID
     * @return IDs accessible through conversation membership or a course-wide channel
     */
    @Query("""
            SELECT DISTINCT post.id
            FROM Post post
                LEFT JOIN post.conversation conv
                LEFT JOIN conv.conversationParticipants cp
            WHERE post.id IN :postIds
                AND (
                    (TYPE(conv) = Channel AND TREAT(conv AS Channel).isCourseWide = TRUE)
                    OR (cp.user.id = :userId)
                )
            """)
    Set<Long> findAccessiblePostIds(@Param("postIds") Collection<Long> postIds, @Param("userId") Long userId);

    /**
     * Verifies that the user has access to all specified posts.
     * Throws AccessForbiddenException if one or more posts are not accessible.
     *
     * @param postIds collection of post IDs
     * @param userId  ID of the user
     * @throws AccessForbiddenException if access is denied to one or more posts
     */
    default void userHasAccessToAllPostsElseThrow(Collection<Long> postIds, Long userId) {
        long accessibleCount = countAccessiblePosts(postIds, userId);
        if (accessibleCount != postIds.size()) {
            if (postIds.size() == 1) {
                throw new AccessForbiddenException("Post", postIds.iterator().next());
            }
            throw new AccessForbiddenException("Post", postIds);
        }
    }

    @Query("""
            SELECT COUNT(post)
            FROM PlagiarismCase plagiarismCase
                LEFT JOIN plagiarismCase.post post
            WHERE plagiarismCase.id = :plagiarismCaseId
            GROUP BY plagiarismCase.id
            """)
    Optional<Long> countNotificationsForExistingCase(@Param("plagiarismCaseId") long plagiarismCaseId);

    /**
     * Saves the notification unless the case already has a post.
     *
     * @param post the post to save, with its plagiarism case set
     * @return the saved post, or empty if the case already has a post
     * @throws EntityNotFoundException if the plagiarism case does not exist
     */
    @Transactional // ok because the existence check and the insert belong to the same operation
    default Optional<Post> savePlagiarismCasePostIfAbsent(Post post) {
        long caseId = post.getPlagiarismCase().getId();
        var notifications = countNotificationsForExistingCase(caseId);
        if (notifications.isEmpty()) {
            throw new EntityNotFoundException("PlagiarismCase", caseId);
        }
        return notifications.get() == 0 ? Optional.of(save(post)) : Optional.empty();
    }
}
