package de.tum.cit.aet.artemis.communication.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.dto.UserPostingExportDTO;

/** Reads the three sections of the personal message export without initializing the post's answers and reactions. */
@Profile(PROFILE_CORE)
@Lazy
@org.springframework.stereotype.Repository
public interface UserPostingExportRepository extends Repository<Post, Long> {

    /** Resolve the course of the root post p as in {@link Post#getCoursePostingBelongsTo()}. */
    String POST_COURSE = """
                LEFT JOIN p.conversation conversation
                LEFT JOIN p.plagiarismCase pc
                LEFT JOIN pc.exercise exercise
                LEFT JOIN exercise.exerciseGroup eg
                LEFT JOIN eg.exam exam
                JOIN Course course ON course.id = CASE
                    WHEN pc.id IS NULL THEN conversation.course.id
                    WHEN eg.id IS NOT NULL THEN exam.course.id
                    ELSE exercise.course.id
                END
            """;

    /**
     * Includes plagiarism discussions for course and exam exercises.
     *
     * @param authorId author requesting the export
     * @return the author's posts with a course directory
     */
    @Query("""
            SELECT course.shortName, p.content, p.creationDate, NULL
            FROM Post p
            """ + POST_COURSE + """
            WHERE p.author.id = :authorId
            """)
    List<UserPostingExportDTO> findPostsForExportByAuthorId(@Param("authorId") long authorId);

    /**
     * Exports replies with their parent text. Plagiarism replies belong to the separate plagiarism case export.
     *
     * @param authorId author requesting the export
     * @return replies to conversation posts
     */
    @Query("""
            SELECT course.shortName, a.content, a.creationDate, p.content
            FROM AnswerPost a
                JOIN a.post p
                JOIN p.conversation.course course
            WHERE a.author.id = :authorId
                AND p.plagiarismCase IS NULL
            """)
    List<UserPostingExportDTO> findRepliesForExportByAuthorId(@Param("authorId") long authorId);

    /**
     * A reaction belongs to exactly one post or reply. Resolve its course via the root post, but keep the reacted-to text.
     *
     * @param userId user requesting the export
     * @return reactions to posts followed by reactions to replies
     */
    @Query("""
            SELECT course.shortName, r.emojiId, r.creationDate, CASE WHEN reply.id IS NULL THEN p.content ELSE reply.content END
            FROM Reaction r
                LEFT JOIN r.answerPost reply
                JOIN Post p ON p.id = COALESCE(r.post.id, reply.post.id)
            """ + POST_COURSE + """
            WHERE r.user.id = :userId
            ORDER BY reply.id NULLS FIRST, r.id
            """)
    List<UserPostingExportDTO> findReactionsForExportByUserId(@Param("userId") long userId);
}
