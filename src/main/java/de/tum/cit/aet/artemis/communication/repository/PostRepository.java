package de.tum.cit.aet.artemis.communication.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import jakarta.persistence.LockModeType;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.dto.CoursePostExportDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;

/**
 * Spring Data repository for the Post entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface PostRepository extends ArtemisJpaRepository<Post, Long>, JpaSpecificationExecutor<Post> {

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
     * Deletes all posts associated with the given conversation ID.
     *
     * @param conversationId ID of the conversation
     */
    @Transactional // ok because of delete
    @Modifying
    void deleteAllByConversationId(Long conversationId);

    /**
     * Deletes all posts associated with the given course ID via conversations.
     * This keeps the conversation/channel structure but removes all posts.
     *
     * @param courseId ID of the course
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM Post p
            WHERE p.conversation.course.id = :courseId
            """)
    void deleteAllByCourseId(@Param("courseId") long courseId);

    /**
     * Finds all posts related to a given plagiarism case.
     *
     * @param plagiarismCaseId ID of the plagiarism case
     * @return list of posts associated with the case
     */
    @Query("""
            SELECT DISTINCT post
            FROM Post post
            WHERE post.plagiarismCase.id = :plagiarismCaseId
            """)
    List<Post> findPostsByPlagiarismCaseId(@Param("plagiarismCaseId") long plagiarismCaseId);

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
     * Finds all posts whose IDs are in the given list.
     *
     * @param idList list of post IDs
     * @return list of matching posts
     */
    List<Post> findByIdIn(Collection<Long> idList);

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

    /**
     * Takes a write lock on a plagiarism case, so that adding its notification post, deleting that post and setting its verdict
     * happen one after the other. Only the case row is locked, like {@code PlagiarismCaseRepository#findByIdForUpdate} does, which must stay the same query.
     *
     * @param plagiarismCaseId the id of the plagiarism case
     * @return the locked plagiarism case, if it exists
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT plagiarismCase
            FROM PlagiarismCase plagiarismCase
            WHERE plagiarismCase.id = :plagiarismCaseId
            """)
    Optional<PlagiarismCase> findPlagiarismCaseByIdForUpdate(@Param("plagiarismCaseId") long plagiarismCaseId);

    @Query("""
            SELECT COUNT(post)
            FROM Post post
            WHERE post.plagiarismCase.id = :plagiarismCaseId
            """)
    long countByPlagiarismCaseId(@Param("plagiarismCaseId") long plagiarismCaseId);

    /**
     * Saves the notification post of a plagiarism case, unless the case already has one.
     * <p>
     * The case is locked before the check, so two posts that are created at the same time, for example by two instructors or by an
     * instructor and the continuous plagiarism control, cannot both be saved. A case has at most one post, because a second one would
     * make the case impossible to load.
     *
     * @param post the post to save, with its plagiarism case set
     * @return the saved post, or empty if the case already has a post
     * @throws EntityNotFoundException if the plagiarism case does not exist
     */
    @Transactional // ok because the lock must be held from the check until the post is saved
    default Optional<Post> savePlagiarismCasePostIfAbsent(Post post) {
        long plagiarismCaseId = post.getPlagiarismCase().getId();
        if (findPlagiarismCaseByIdForUpdate(plagiarismCaseId).isEmpty()) {
            throw new EntityNotFoundException("PlagiarismCase", plagiarismCaseId);
        }
        if (countByPlagiarismCaseId(plagiarismCaseId) > 0) {
            return Optional.empty();
        }
        return Optional.of(save(post));
    }
}
