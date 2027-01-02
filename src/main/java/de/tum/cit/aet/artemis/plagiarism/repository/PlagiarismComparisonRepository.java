package de.tum.cit.aet.artemis.plagiarism.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparison;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.dto.ComparedSubmissionDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismComparisonRowDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismMatchRowDTO;

/**
 * Spring Data JPA repository for the PlagiarismComparison entity.
 */
@Conditional(PlagiarismEnabled.class)
@Lazy
@Repository
public interface PlagiarismComparisonRepository extends ArtemisJpaRepository<PlagiarismComparison, Long> {

    /**
     * Counts the compared pairs of submissions of the plagiarism checks of the given exercises.
     *
     * @param exerciseIds the ids of the exercises
     * @return the number of plagiarism comparisons
     */
    @Query("""
            SELECT COUNT(comparison)
            FROM PlagiarismComparison comparison
            WHERE comparison.plagiarismResult.exercise.id IN :exerciseIds
            """)
    long countByExerciseIds(@Param("exerciseIds") Collection<Long> exerciseIds);

    @Query("""
            SELECT DISTINCT comparison
            FROM PlagiarismComparison comparison
                LEFT JOIN FETCH comparison.submissions
                LEFT JOIN FETCH comparison.plagiarismResult result
                LEFT JOIN FETCH result.exercise exercise
            WHERE comparison.id = :comparisonId
            """)
    Optional<PlagiarismComparison> findByIdWithSubmissions(@Param("comparisonId") long comparisonId);

    default PlagiarismComparison findByIdWithSubmissionsStudentsElseThrow(long comparisonId) {
        return getValueElseThrow(findByIdWithSubmissions(comparisonId), comparisonId);
    }

    @Query("""
            SELECT COALESCE(course.id, examCourse.id)
            FROM PlagiarismComparison comparison
                JOIN comparison.plagiarismResult result
                JOIN result.exercise exercise
                LEFT JOIN exercise.course course
                LEFT JOIN exercise.exerciseGroup exerciseGroup
                LEFT JOIN exerciseGroup.exam exam
                LEFT JOIN exam.course examCourse
            WHERE comparison.id = :comparisonId
            """)
    Optional<Long> findCourseIdById(@Param("comparisonId") long comparisonId);

    default Long findCourseIdByIdElseThrow(long comparisonId) {
        return getArbitraryValueElseThrow(findCourseIdById(comparisonId), String.valueOf(comparisonId));
    }

    /**
     * Deletes the comparisons of a plagiarism result that have the given status. The database removes their submissions, elements and matches.
     *
     * @param plagiarismResultId the id of the plagiarism result
     * @param plagiarismStatus   the status of the comparisons to delete
     */
    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM PlagiarismComparison comparison
            WHERE comparison.plagiarismResult.id = :plagiarismResultId
                AND comparison.status = :plagiarismStatus
            """)
    void deletePlagiarismComparisonsByPlagiarismResultIdAndStatus(@Param("plagiarismResultId") long plagiarismResultId,
            @Param("plagiarismStatus") PlagiarismStatus plagiarismStatus);

    // we can't simply call save() on plagiarismComparisons because the plagiarismComparisonMatches have no id
    // and would be recreated. Therefore, we need some update methods:

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE PlagiarismComparison plagiarismComparison
            SET plagiarismComparison.status = :status
            WHERE plagiarismComparison.id = :plagiarismComparisonId
            """)
    void updatePlagiarismComparisonStatus(@Param("plagiarismComparisonId") Long plagiarismComparisonId, @Param("status") PlagiarismStatus status);

    @Query("""
            SELECT comparison
            FROM PlagiarismComparison comparison
            WHERE comparison.plagiarismResult.id = :plagiarismResultId
                AND NOT EXISTS (
                    SELECT submission.id
                    FROM PlagiarismSubmission submission
                    WHERE submission.plagiarismComparison = comparison
                        AND submission.plagiarismCase.verdict IS NOT NULL
                )
            """)
    List<PlagiarismComparison> findComparisonsWithoutVerdict(@Param("plagiarismResultId") long plagiarismResultId);

    boolean existsByPlagiarismResultId(long plagiarismResultId);

    /**
     * Removes the submissions of the comparisons of a plagiarism result from the plagiarism cases without a verdict. A comparison that is kept as the evidence
     * for the verdict of one student must not keep the case of the other student alive, whose case is then decided by the current result alone.
     *
     * @param plagiarismResultId the id of the plagiarism result
     */
    @Modifying
    @Query("""
            UPDATE PlagiarismSubmission submission
            SET submission.plagiarismCase = NULL
            WHERE submission.plagiarismComparison.id IN (
                    SELECT comparison.id
                    FROM PlagiarismComparison comparison
                    WHERE comparison.plagiarismResult.id = :plagiarismResultId
                )
                AND submission.plagiarismCase.id IN (
                    SELECT plagiarismCase.id
                    FROM PlagiarismCase plagiarismCase
                    WHERE plagiarismCase.verdict IS NULL
                )
            """)
    void removeSubmissionsOfPlagiarismResultFromCasesWithoutVerdict(@Param("plagiarismResultId") long plagiarismResultId);

    /**
     * Removes comparisons without a recorded verdict. Keep the evidence for either student and detach
     * the other student's submissions if their case has no verdict.
     *
     * @param plagiarismResultId the id of the previous result
     * @return whether the result still has comparisons
     */
    @Transactional // ok because deleting comparisons and detaching submissions must commit together
    default boolean deleteComparisonsExceptEvidenceOfVerdicts(long plagiarismResultId) {
        // Remove entities so their submissions and matches are deleted as well.
        deleteAll(findComparisonsWithoutVerdict(plagiarismResultId));
        removeSubmissionsOfPlagiarismResultFromCasesWithoutVerdict(plagiarismResultId);
        return existsByPlagiarismResultId(plagiarismResultId);
    }

    /**
     * The submissions of all comparisons of the exercise that involve the given submission, including that submission itself.
     *
     * @param exerciseId   the exercise of the comparisons
     * @param submissionId the submission that has to be on one side of the comparison
     * @return the submissions on both sides
     */
    @Query("""
            SELECT submission.submissionId, submission.studentLogin, comparison.status, post.id IS NOT NULL, plagiarismCase.verdict
            FROM PlagiarismComparison comparison
                JOIN comparison.submissions submission
                LEFT JOIN submission.plagiarismCase plagiarismCase
                LEFT JOIN plagiarismCase.post post
            WHERE comparison.plagiarismResult.exercise.id = :exerciseId
                AND EXISTS (
                    SELECT compared.id
                    FROM PlagiarismSubmission compared
                    WHERE compared.plagiarismComparison.id = comparison.id AND compared.submissionId = :submissionId
                )
            ORDER BY submission.id
            """)
    List<ComparedSubmissionDTO> findComparedSubmissions(@Param("exerciseId") long exerciseId, @Param("submissionId") long submissionId);

    @Query("""
            SELECT comparison.id, comparison.similarity, comparison.status
            FROM PlagiarismComparison comparison
            WHERE comparison.plagiarismResult.id = :plagiarismResultId
            ORDER BY comparison.id
            """)
    List<PlagiarismComparisonRowDTO> findRowsByResultId(@Param("plagiarismResultId") long plagiarismResultId);

    @Query("""
            SELECT comparison.id, match.startA, match.startB, match.length
            FROM PlagiarismComparison comparison
                JOIN comparison.matches match
            WHERE comparison.plagiarismResult.id = :plagiarismResultId
            """)
    List<PlagiarismMatchRowDTO> findMatchesByResultId(@Param("plagiarismResultId") long plagiarismResultId);
}
