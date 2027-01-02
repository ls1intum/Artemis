package de.tum.cit.aet.artemis.exercise.repository.review;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.review.Comment;
import de.tum.cit.aet.artemis.exercise.domain.review.CommentType;
import de.tum.cit.aet.artemis.exercise.dto.review.CommentDTO;

/**
 * Spring Data repository for the Comment entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface CommentRepository extends ArtemisJpaRepository<Comment, Long> {

    /**
     * Find a comment by id with its thread and exercise loaded.
     *
     * @param commentId the comment id
     * @return the comment with thread and exercise
     */
    @EntityGraph(attributePaths = { "thread", "thread.exercise", "thread.group", "author" })
    Optional<Comment> findWithThreadById(long commentId);

    /**
     * Find comments by thread ids and type with thread loaded.
     *
     * @param threadIds the thread ids
     * @param type      the comment type
     * @return matching comments
     */
    @Query("""
            SELECT c
            FROM Comment c
                JOIN FETCH c.thread t
            WHERE t.id IN :threadIds
                AND c.type = :type
            """)
    List<Comment> findByThreadIdsAndType(@Param("threadIds") Collection<Long> threadIds, @Param("type") CommentType type);

    /**
     * Find the comments of all threads of an exercise.
     *
     * @param exerciseId the exercise id
     * @return the comments, ordered by creation date and id
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.review.CommentDTO(c.id, c.thread.id, author.firstName, author.lastName, author.login, c.type, c.content,
                c.initialVersion.id, c.initialCommitSha, c.createdDate, c.lastModifiedDate)
            FROM Comment c
                LEFT JOIN c.author author
            WHERE c.thread.exercise.id = :exerciseId
            ORDER BY c.createdDate, c.id
            """)
    List<CommentDTO> findDTOsByExerciseId(@Param("exerciseId") long exerciseId);

    /** The thread of a comment, with the exercise and the group of the thread. */
    record CommentLocation(long exerciseId, long threadId, @Nullable Long groupId) {
    }

    /**
     * Read where a comment belongs.
     *
     * @param commentId the comment id
     * @return the thread, its exercise and its group, or empty if the comment does not exist
     */
    @Query("""
            SELECT thread.exercise.id, thread.id, thread.group.id
            FROM Comment c
                JOIN c.thread thread
            WHERE c.id = :commentId
            """)
    Optional<CommentLocation> findLocationById(@Param("commentId") long commentId);

    /**
     * Delete a comment.
     *
     * @param commentId the comment id
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM Comment c
            WHERE c.id = :commentId
            """)
    void deleteComment(@Param("commentId") long commentId);
}
