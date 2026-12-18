package de.tum.cit.aet.artemis.plagiarism.repository;

import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;

import jakarta.persistence.LockModeType;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparison;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;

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

    @EntityGraph(type = LOAD, attributePaths = { "submissions", "submissions.plagiarismCase" })
    Optional<Set<PlagiarismComparison>> findByPlagiarismResultExerciseIdAndSubmissions_SubmissionId(long exerciseId, long submissions_submissionId);

    @Modifying
    @Transactional // ok because of delete
    void deletePlagiarismComparisonsByPlagiarismResultIdAndStatus(Long plagiarismResultId, PlagiarismStatus plagiarismStatus);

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

    @EntityGraph(type = LOAD, attributePaths = "submissions")
    Set<PlagiarismComparison> findAllByPlagiarismResultId(long plagiarismResultId);

    /**
     * Finds the comparisons of a plagiarism result that are not the evidence for a plagiarism case with a verdict, i.e. none of their submissions belongs to such a case.
     *
     * @param plagiarismResultId the id of the plagiarism result
     * @return the ids of these comparisons
     */
    @Query("""
            SELECT comparison.id
            FROM PlagiarismComparison comparison
            WHERE comparison.plagiarismResult.id = :plagiarismResultId
                AND NOT EXISTS (
                    SELECT submission.id
                    FROM PlagiarismSubmission submission
                    WHERE submission.plagiarismComparison = comparison
                        AND submission.plagiarismCase.verdict IS NOT NULL
                )
            """)
    Set<Long> findIdsWithoutEvidenceOfVerdictByPlagiarismResultId(@Param("plagiarismResultId") long plagiarismResultId);

    boolean existsByPlagiarismResultId(long plagiarismResultId);

    /**
     * Deletes the comparisons one by one, so that their submissions and matches are deleted with them.
     *
     * @param ids the ids of the comparisons
     */
    @Modifying
    void deleteAllByIdIn(Collection<Long> ids);

    @Query("""
            SELECT submission.plagiarismCase.id
            FROM PlagiarismSubmission submission
            WHERE submission.plagiarismComparison.plagiarismResult.id = :plagiarismResultId
                AND submission.plagiarismCase IS NOT NULL
            """)
    Set<Long> findPlagiarismCaseIdsByPlagiarismResultId(@Param("plagiarismResultId") long plagiarismResultId);

    /**
     * Locks a plagiarism case like {@link de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismCaseRepository#findByIdForUpdate}, under which its verdict is set.
     *
     * @param plagiarismCaseId the id of the plagiarism case
     * @return the locked plagiarism case, if it still exists
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT plagiarismCase
            FROM PlagiarismCase plagiarismCase
            WHERE plagiarismCase.id = :plagiarismCaseId
            """)
    Optional<PlagiarismCase> findPlagiarismCaseByIdForUpdate(@Param("plagiarismCaseId") long plagiarismCaseId);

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
     * Deletes the comparisons of a plagiarism result that are not the evidence for a plagiarism case with a verdict, and removes the kept comparisons from the
     * cases without a verdict. The verdict cannot be reverted and counts towards the score of the student, so the student and the instructors must still see
     * what it is based on.
     * <p>
     * The cases of the result are locked in id order first, under the same lock under which a verdict is set, so a verdict on one of these cases is either
     * seen here or set after the comparison was kept or deleted. Confirming a comparison does not take this lock, so a submission that is added to a case
     * after the cases were read is not protected; this is the same limitation as between confirming and denying a comparison. The isolation is read
     * committed for the same reason as in
     * {@link de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismCaseRepository#denyPlagiarismComparisonIfCasesHaveNoVerdict}: the reads after the locks
     * must see the verdicts committed while waiting for them. Call it outside of a transaction: a surrounding transaction keeps its own isolation.
     *
     * @param plagiarismResultId the id of the plagiarism result
     * @return whether the result still has comparisons, i.e. the evidence for a verdict
     */
    @Transactional(isolation = Isolation.READ_COMMITTED) // ok because the locks must be held from the check until the comparisons are deleted
    default boolean deleteComparisonsExceptEvidenceOfVerdicts(long plagiarismResultId) {
        findPlagiarismCaseIdsByPlagiarismResultId(plagiarismResultId).stream().sorted().forEach(this::findPlagiarismCaseByIdForUpdate);
        Set<Long> comparisonIdsWithoutVerdict = findIdsWithoutEvidenceOfVerdictByPlagiarismResultId(plagiarismResultId);
        if (!comparisonIdsWithoutVerdict.isEmpty()) {
            deleteAllByIdIn(comparisonIdsWithoutVerdict);
        }
        removeSubmissionsOfPlagiarismResultFromCasesWithoutVerdict(plagiarismResultId);
        return existsByPlagiarismResultId(plagiarismResultId);
    }

}
