package de.tum.cit.aet.artemis.plagiarism.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismResultRowDTO;

/**
 * Spring Data JPA repository for the PlagiarismResult entity.
 */
@Conditional(PlagiarismEnabled.class)
@Lazy
@Repository
public interface PlagiarismResultRepository extends ArtemisJpaRepository<PlagiarismResult, Long> {

    Optional<PlagiarismResult> findFirstByExerciseIdOrderByLastModifiedDateDesc(long exerciseId);

    /**
     * prepare the result for sending it as JSON to the client by removing unnecessary values
     *
     * @param plagiarismResult the result for which a couple of related objects should be set to null
     */
    default void prepareResultForClient(PlagiarismResult plagiarismResult) {
        if (plagiarismResult != null) {
            for (var comparison : plagiarismResult.getComparisons()) {
                comparison.setPlagiarismResult(null);
            }
        }
    }

    /**
     * Deletes the comparisons first. When a result has multiple comparisons, cascading from the result on MySQL
     * can leave plagiarism submissions and their elements behind.
     *
     * @param exerciseId the exercise whose plagiarism results should be deleted
     */
    @Transactional // ok because both deletes must succeed together
    default void deletePlagiarismResultsByExerciseId(Long exerciseId) {
        deleteComparisonsByExerciseId(exerciseId);
        deleteResultsByExerciseId(exerciseId);
    }

    @Modifying
    @Query("""
            DELETE FROM PlagiarismComparison comparison
            WHERE comparison.plagiarismResult.id IN (
                SELECT result.id FROM PlagiarismResult result WHERE result.exercise.id = :exerciseId
            )
            """)
    void deleteComparisonsByExerciseId(@Param("exerciseId") Long exerciseId);

    @Modifying
    @Query("""
            DELETE FROM PlagiarismResult result
            WHERE result.exercise.id = :exerciseId
            """)
    void deleteResultsByExerciseId(@Param("exerciseId") Long exerciseId);

    /**
     * Finds the ids of the plagiarism results of the given exercise that were created before the one with the given id. A newer result is left out, so
     * that a clean-up requested for a result that is no longer the latest one does not delete the latest one.
     *
     * @param exerciseId         the id of the exercise
     * @param plagiarismResultId the id of the plagiarism result
     * @return the ids of the older plagiarism results of the exercise
     */
    @Query("""
            SELECT result.id
            FROM PlagiarismResult result
            WHERE result.exercise.id = :exerciseId
                AND result.id < :plagiarismResultId
            """)
    Set<Long> findIdsByExerciseIdAndIdLessThan(@Param("exerciseId") long exerciseId, @Param("plagiarismResultId") long plagiarismResultId);

    /**
     * Checks whether the plagiarism result with the given id belongs to the given exercise.
     *
     * @param plagiarismResultId ID of the plagiarism result
     * @param exerciseId         ID of the exercise the result should belong to
     * @return true if the plagiarism result exists and belongs to the exercise
     */
    boolean existsByIdAndExerciseId(long plagiarismResultId, long exerciseId);

    @Query("""
            SELECT DISTINCT result.exercise.id
            FROM PlagiarismResult result
            WHERE result.exercise.id IN :exerciseIds
            """)
    Set<Long> findExerciseIdsWithResults(@Param("exerciseIds") Collection<Long> exerciseIds);

    @Query("""
            SELECT result.id, result.duration, result.createdDate, result.createdBy
            FROM PlagiarismResult result
            WHERE result.exercise.id = :exerciseId
            ORDER BY result.lastModifiedDate DESC
            LIMIT 1
            """)
    Optional<PlagiarismResultRowDTO> findLatestRowByExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT VALUE(frequency)
            FROM PlagiarismResult result
                JOIN result.similarityDistribution frequency
            WHERE result.id = :plagiarismResultId
            ORDER BY KEY(frequency)
            """)
    List<Integer> findSimilarityDistribution(@Param("plagiarismResultId") long plagiarismResultId);
}
