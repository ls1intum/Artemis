package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.programming.domain.StudentGitToken;
import de.tum.cit.aet.artemis.programming.dto.GitTokenOverviewDTO;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface StudentGitTokenRepository extends ArtemisJpaRepository<StudentGitToken, Long> {

    /**
     * Deletes all Student Git Tokens that belong to the given participation.
     *
     * @param participationId the id of the participation where the tokens should be deleted
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM StudentGitToken token
            WHERE token.participation.id = :participationId
            """)
    void deleteByParticipationId(@Param("participationId") long participationId);

    /**
     * Delete all tokens of a user
     *
     * @param userId The id of the user
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM StudentGitToken token
            WHERE token.user.id = :userId
            """)
    void deleteAllByUserId(@Param("userId") long userId);

    /**
     * Reads only the secret of a Student Git Token.
     * <p>
     * The entity would drag its participation and user alongside, each with its own eager associations. Git authentication
     * only compares the string, on every request.
     *
     * @param userId          the id of the user the token belongs to
     * @param participationId the id of the participation the token is scoped to
     * @return the token, if one exists
     */
    @Query("""
            SELECT token.token
            FROM StudentGitToken token
            WHERE token.user.id = :userId
                AND token.participation.id = :participationId
            """)
    Optional<String> findTokenByUserIdAndParticipationId(@Param("userId") long userId, @Param("participationId") long participationId);

    /**
     * Checks whether the given user already owns a token for the given participation. Used to reject a second creation request without loading the token itself.
     *
     * @param userId          the id of the owning user
     * @param participationId the id of the participation the token belongs to
     * @return true if such a token exists
     */
    boolean existsByUserIdAndParticipationId(long userId, long participationId);

    /**
     * Deletes the Student Git Token with the given id, but only if it belongs to the given user. Used by the user-settings revoke endpoint so a user can never revoke
     * another user's token.
     *
     * @param id     the id of the token to delete
     * @param userId the id of the user the token must belong to
     * @return the number of deleted rows (0 if no such token exists for that user)
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM StudentGitToken token
            WHERE token.id = :id
                AND token.user.id = :userId
            """)
    int deleteByIdAndUserId(@Param("id") long id, @Param("userId") long userId);

    /**
     * Returns the Student Git Tokens a user owns as overview projections for the user-settings token overview (metadata only, never the token secret).
     *
     * @param userId the id of the owning user
     * @return the user's Student Git Tokens as overview DTOs
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.GitTokenOverviewDTO(
                t.id,
                COALESCE(course.id, examCourse.id),
                COALESCE(course.title, examCourse.title),
                exam.id,
                exerciseGroup.id,
                exercise.id,
                exercise.title,
                sp.repositoryUri)
            FROM StudentGitToken t
                JOIN t.participation p
                JOIN p.exercise exercise
                LEFT JOIN TREAT(p AS ProgrammingExerciseStudentParticipation) sp
                LEFT JOIN exercise.course course
                LEFT JOIN exercise.exerciseGroup exerciseGroup
                LEFT JOIN exerciseGroup.exam exam
                LEFT JOIN exam.course examCourse
            WHERE t.user.id = :userId
            """)
    List<GitTokenOverviewDTO> findOverviewsByUserId(@Param("userId") long userId);
}
