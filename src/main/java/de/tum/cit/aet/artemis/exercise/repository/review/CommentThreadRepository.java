package de.tum.cit.aet.artemis.exercise.repository.review;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.review.CommentThread;
import de.tum.cit.aet.artemis.exercise.dto.review.CommentThreadDTO;
import de.tum.cit.aet.artemis.exercise.dto.review.ExerciseReviewSummaryDTO;

/**
 * Spring Data repository for the CommentThread entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface CommentThreadRepository extends ArtemisJpaRepository<CommentThread, Long> {

    /**
     * Includes a zero count when all threads were resolved, so callers can distinguish those exercises from ones with no review history.
     *
     * @param courseId the course to summarize
     * @return one row per reviewed programming exercise, excluding exams
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.review.ExerciseReviewSummaryDTO(e.id, SUM(CASE WHEN t.resolved = FALSE THEN 1 ELSE 0 END))
            FROM CommentThread t
                JOIN t.exercise e
            WHERE e.course.id = :courseId AND TYPE(e) = ProgrammingExercise AND e.exerciseGroup IS NULL
            GROUP BY e.id
            """)
    List<ExerciseReviewSummaryDTO> findProgrammingReviewSummaries(long courseId);

    /**
     * Find all active comment threads for a given exercise that have a concrete line reference.
     * These are the only threads relevant for version-based line remapping.
     *
     * @param exerciseId the exercise id
     * @return list of active line-bound comment threads
     */
    List<CommentThread> findByExerciseIdAndOutdatedFalseAndLineNumberIsNotNull(long exerciseId);

    /**
     * Find all comment threads for a given exercise, without their comments, see {@link CommentRepository#findDTOsByExerciseId}.
     *
     * @param exerciseId the exercise id
     * @return the comment threads, ordered by id
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.review.CommentThreadDTO(ct.id, ct.group.id, ct.exercise.id, ct.targetType, ct.auxiliaryRepositoryId,
                ct.initialVersion.id, ct.initialCommitSha, ct.filePath, ct.initialFilePath, ct.lineNumber, ct.initialLineNumber, ct.outdated, ct.resolved)
            FROM CommentThread ct
            WHERE ct.exercise.id = :exerciseId
            ORDER BY ct.id
            """)
    List<CommentThreadDTO> findDTOsByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Find all comment threads for a given exercise with their comments and optional thread groups loaded.
     * This is used for Hyperion prompt context rendering and intentionally does not fetch comment authors.
     *
     * @param exerciseId the exercise id
     * @return list of comment threads with comments and groups
     */
    @Query("""
            SELECT ct
            FROM CommentThread ct
                LEFT JOIN FETCH ct.group
                LEFT JOIN FETCH ct.comments c
            WHERE ct.exercise.id = :exerciseId
            """)
    Set<CommentThread> findWithCommentsAndGroupByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Find a comment thread by id with its comments loaded.
     *
     * @param threadId the thread id
     * @return the comment thread with comments
     */
    @EntityGraph(attributePaths = { "comments", "comments.author" })
    java.util.Optional<CommentThread> findWithCommentsById(long threadId);

    /**
     * Find selected comment threads for a given exercise with their comments loaded.
     * <p>
     * No {@code DISTINCT}: Hibernate de-duplicates the fetched parents itself, and PostgreSQL cannot compare the fetched {@code json} comment content, which a
     * {@code DISTINCT} over the joined row would require.
     *
     * @param exerciseId the exercise id
     * @param threadIds  the selected thread ids
     * @return selected comment threads with comments
     */
    @Query("""
            SELECT ct
            FROM CommentThread ct
                LEFT JOIN FETCH ct.comments c
            WHERE ct.exercise.id = :exerciseId
                AND ct.id IN :threadIds
            """)
    List<CommentThread> findWithCommentsByExerciseIdAndIdIn(@Param("exerciseId") long exerciseId, @Param("threadIds") Collection<Long> threadIds);

    /**
     * Find the ids of all comment threads of a given group.
     *
     * @param groupId the group id
     * @return the thread ids
     */
    @Query("""
            SELECT ct.id
            FROM CommentThread ct
            WHERE ct.group.id = :groupId
            """)
    List<Long> findIdsByGroupId(@Param("groupId") long groupId);

    /**
     * Find all comment threads for a given group with their comments loaded.
     *
     * @param groupId the group id
     * @return list of comment threads with comments
     */
    @Query("""
            SELECT ct
            FROM CommentThread ct
                LEFT JOIN FETCH ct.comments c
                LEFT JOIN FETCH c.author
            WHERE ct.group.id = :groupId
            """)
    List<CommentThread> findWithCommentsByGroupId(@Param("groupId") long groupId);

    /**
     * Delete a comment thread if it has no comments.
     *
     * @param threadId the thread id
     * @return 1 if the thread was deleted, otherwise 0
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM CommentThread ct
            WHERE ct.id = :threadId
                AND NOT EXISTS (SELECT c.id FROM Comment c WHERE c.thread.id = :threadId)
            """)
    int deleteIfEmpty(@Param("threadId") long threadId);
}
