package de.tum.cit.aet.artemis.assessment.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.assessment.domain.ScaFeedback;
import de.tum.cit.aet.artemis.assessment.dto.ScaCategoryOfResultDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data JPA repository for the {@link ScaFeedback} entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ScaFeedbackRepository extends ArtemisJpaRepository<ScaFeedback, Long> {

    @Query("""
            SELECT feedback
            FROM ScaFeedback feedback
                LEFT JOIN FETCH feedback.message
            WHERE feedback.result.id = :resultId
            """)
    List<ScaFeedback> findWithMessageByResultId(@Param("resultId") long resultId);

    @Query("""
            SELECT feedback
            FROM ScaFeedback feedback
            WHERE feedback.result.id IN :resultIds
            """)
    List<ScaFeedback> findByResultIds(@Param("resultIds") Collection<Long> resultIds);

    @Query("""
            SELECT feedback
            FROM ScaFeedback feedback
                LEFT JOIN FETCH feedback.message
            WHERE feedback.result.id IN :resultIds
            """)
    List<ScaFeedback> findWithMessageByResultIds(@Param("resultIds") Collection<Long> resultIds);

    /**
     * Reads the category of every issue of the given results. Issues without a category are left out.
     *
     * @param resultIds the ids of the results
     * @return one entry per issue
     */
    @Query("""
            SELECT feedback.result.id, feedback.category
            FROM ScaFeedback feedback
            WHERE feedback.result.id IN :resultIds
                AND feedback.category IS NOT NULL
            """)
    List<ScaCategoryOfResultDTO> findCategoriesByResultIds(@Param("resultIds") Collection<Long> resultIds);

    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM ScaFeedback feedback
            WHERE feedback.result.id = :resultId
            """)
    void deleteByResultId(@Param("resultId") long resultId);

    /**
     * Removes the rows of several results at once, so a caller clearing a batch of results does not scale its query count with the batch size.
     *
     * @param resultIds ids of the results whose rows are removed; an empty collection removes nothing
     */
    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM ScaFeedback feedback
            WHERE feedback.result.id IN :resultIds
            """)
    void deleteByResultIds(@Param("resultIds") Collection<Long> resultIds);
}
