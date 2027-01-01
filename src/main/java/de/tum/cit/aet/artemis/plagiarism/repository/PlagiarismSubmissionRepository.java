package de.tum.cit.aet.artemis.plagiarism.repository;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismSubmissionElementRowDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismSubmissionRowDTO;

/**
 * Spring Data JPA repository for the PlagiarismCase entity.
 */
@Conditional(PlagiarismEnabled.class)
@Lazy
@Repository
public interface PlagiarismSubmissionRepository extends ArtemisJpaRepository<PlagiarismSubmission, Long> {

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE PlagiarismSubmission submission
            SET submission.plagiarismCase = :plagiarismCase
            WHERE submission.id = :submissionId
            """)
    void updatePlagiarismCase(@Param("submissionId") Long submissionId, @Param("plagiarismCase") PlagiarismCase plagiarismCase);

    /**
     * The commit hashes that were compared for a participation of the exercise, newest comparison first.
     * Only programming comparisons carry a hash, and their compared ids are participation ids.
     * Only confirmed comparisons whose submission of the given student belongs to a plagiarism case are considered: the student may only see the
     * state that was compared in their own case, not a state of another comparison, e.g. of a later check that kept the earlier one as evidence.
     *
     * @param exerciseId             the exercise the comparison belongs to
     * @param participationId        the id of the participation, which is the compared id of a programming comparison
     * @param studentLogin           the login of the student who asks for the compared state
     * @param plagiarismSubmissionId the id of the compared submission the student looks at, so that its own state is shown rather than the one of another comparison
     *                                   in the same case; null considers all comparisons of the case
     * @param limit                  the maximum number of rows, one row is enough for the newest hash
     * @return the stored commit hashes, newest first
     */
    @Query("""
            SELECT submission.commitHash
            FROM PlagiarismSubmission submission
                JOIN submission.plagiarismComparison comparison
                JOIN comparison.plagiarismResult result
            WHERE result.exercise.id = :exerciseId
                AND submission.submissionId = :participationId
                AND submission.commitHash IS NOT NULL
                AND (:plagiarismSubmissionId IS NULL OR submission.id = :plagiarismSubmissionId)
                AND EXISTS (
                    SELECT ownSubmission.id
                    FROM PlagiarismSubmission ownSubmission
                    WHERE ownSubmission.plagiarismComparison = comparison
                        AND ownSubmission.studentLogin = :studentLogin
                        AND ownSubmission.plagiarismCase IS NOT NULL
                )
                AND comparison.status = de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus.CONFIRMED
            ORDER BY submission.id DESC
            """)
    List<String> findComparedCommitHashes(@Param("exerciseId") long exerciseId, @Param("participationId") long participationId, @Param("studentLogin") String studentLogin,
            @Param("plagiarismSubmissionId") @Nullable Long plagiarismSubmissionId, Pageable limit);

    /**
     * The creation dates of the plagiarism results that compared a participation of the exercise, newest first.
     *
     * @param exerciseId             the exercise the comparison belongs to
     * @param participationId        the id of the participation, which is the compared id of a programming comparison
     * @param studentLogin           the login of the student who asks for the compared state, only comparisons of their plagiarism case are considered,
     *                                   see {@link #findComparedCommitHashes}
     * @param plagiarismSubmissionId the id of the compared submission the student looks at, null considers all comparisons of the case
     * @param limit                  the maximum number of rows
     * @return the creation dates of the results, newest first
     */
    @Query("""
            SELECT result.createdDate
            FROM PlagiarismSubmission submission
                JOIN submission.plagiarismComparison comparison
                JOIN comparison.plagiarismResult result
            WHERE result.exercise.id = :exerciseId
                AND submission.submissionId = :participationId
                AND (:plagiarismSubmissionId IS NULL OR submission.id = :plagiarismSubmissionId)
                AND EXISTS (
                    SELECT ownSubmission.id
                    FROM PlagiarismSubmission ownSubmission
                    WHERE ownSubmission.plagiarismComparison = comparison
                        AND ownSubmission.studentLogin = :studentLogin
                        AND ownSubmission.plagiarismCase IS NOT NULL
                )
                AND comparison.status = de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus.CONFIRMED
            ORDER BY result.createdDate DESC, submission.id DESC
            """)
    List<Instant> findComparisonCreatedDates(@Param("exerciseId") long exerciseId, @Param("participationId") long participationId, @Param("studentLogin") String studentLogin,
            @Param("plagiarismSubmissionId") @Nullable Long plagiarismSubmissionId, Pageable limit);

    @Query("""
            SELECT submission.plagiarismComparison.id, submission.side, submission.id, submission.submissionId, submission.studentLogin, submission.size, submission.score
            FROM PlagiarismSubmission submission
            WHERE submission.plagiarismComparison.id = :comparisonId
            """)
    List<PlagiarismSubmissionRowDTO> findRowsByComparisonId(@Param("comparisonId") long comparisonId);

    @Query("""
            SELECT submission.plagiarismComparison.id, submission.side, submission.id, submission.submissionId, submission.studentLogin, submission.size, submission.score
            FROM PlagiarismSubmission submission
            WHERE submission.plagiarismComparison.plagiarismResult.id = :plagiarismResultId
            """)
    List<PlagiarismSubmissionRowDTO> findRowsByResultId(@Param("plagiarismResultId") long plagiarismResultId);

    @Query("""
            SELECT element.plagiarismSubmission.id, element.id, element.column, element.line, element.file, element.length, element.endLine, element.endColumn
            FROM PlagiarismSubmissionElement element
            WHERE element.plagiarismSubmission.plagiarismComparison.id = :comparisonId
            ORDER BY element.id
            """)
    List<PlagiarismSubmissionElementRowDTO> findElementsByComparisonId(@Param("comparisonId") long comparisonId);

    /**
     * Counts the submissions in the comparisons of a plagiarism result whose user still exists.
     * The submission id of a programming exercise is the id of the participation, see {@link PlagiarismSubmission}.
     * A deleted user keeps the account with a flag. A team has no user, unless a user has its short name as login.
     *
     * @param plagiarismResultId the plagiarism result
     * @return the number of submissions of existing users
     */
    @Query("""
            SELECT COUNT(DISTINCT plagiarismSubmission.id)
            FROM PlagiarismSubmission plagiarismSubmission
                JOIN plagiarismSubmission.plagiarismComparison comparison
                JOIN comparison.plagiarismResult result
                JOIN result.exercise exercise
                LEFT JOIN Submission submission ON submission.id = plagiarismSubmission.submissionId
                JOIN StudentParticipation participation
                    ON participation.id = CASE WHEN TYPE(exercise) = ProgrammingExercise THEN plagiarismSubmission.submissionId ELSE submission.participation.id END
                LEFT JOIN participation.student student
                LEFT JOIN participation.team team
                JOIN User user ON user.login = COALESCE(student.login, team.shortName)
            WHERE result.id = :plagiarismResultId
                AND user.deleted = FALSE
            """)
    long countOfExistingUsersByResultId(@Param("plagiarismResultId") long plagiarismResultId);
}
