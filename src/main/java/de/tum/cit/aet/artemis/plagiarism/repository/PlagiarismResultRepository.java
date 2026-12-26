package de.tum.cit.aet.artemis.plagiarism.repository;

import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;

/**
 * Spring Data JPA repository for the PlagiarismResult entity.
 */
@Conditional(PlagiarismEnabled.class)
@Lazy
@Repository
public interface PlagiarismResultRepository extends ArtemisJpaRepository<PlagiarismResult, Long> {

    Optional<PlagiarismResult> findFirstByExerciseIdOrderByLastModifiedDateDesc(long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = { "comparisons", "comparisons.submissions" })
    PlagiarismResult findPlagiarismResultById(long plagiarismResultId);

    /**
     * Finds the first plagiarism result by exercise ID, including its comparisons, ordered by last modified date in descending order.
     * If no plagiarism result is found, this method returns null. This method avoids in-memory paging by retrieving the result directly from the database.
     *
     * @param exerciseId the ID of the exercise to find the plagiarism result for
     * @return the first {@code PlagiarismResult} with comparisons, ordered by last modified date in descending order,
     *         or null if no result is found
     */
    @Nullable
    default PlagiarismResult findFirstWithComparisonsByExerciseIdOrderByLastModifiedDateDescOrNull(long exerciseId) {
        var plagiarismResultIdOrEmpty = findFirstByExerciseIdOrderByLastModifiedDateDesc(exerciseId);
        if (plagiarismResultIdOrEmpty.isEmpty()) {
            return null;
        }
        var id = plagiarismResultIdOrEmpty.get().getId();
        return findPlagiarismResultById(id);
    }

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
     * Deletes all plagiarism results associated to the given exercise id
     *
     * @param exerciseId ID of exercise with plagiarism results that will be deleted.
     */
    @Modifying
    @Transactional // ok because of delete
    void deletePlagiarismResultsByExerciseId(Long exerciseId);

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
}
