package de.tum.cit.aet.artemis.assessment.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.assessment.domain.Bonus;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data JPA repository for the Bonus entity
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface BonusRepository extends ArtemisJpaRepository<Bonus, Long> {

    @Query("""
            SELECT gs.bonusFrom
            FROM GradingScale gs
            WHERE gs.exam.id = :examId
            """)
    Set<Bonus> findAllByBonusToExamId(@Param("examId") long examId);

    boolean existsByBonusToGradingScaleId(long bonusToGradingScaleId);

    /**
     * Deletes a bonus if it applies to the given exam.
     *
     * @param bonusId the id of the bonus
     * @param examId  the id of the exam
     * @return 1 if the bonus was deleted, or 0 if it does not exist or applies to another exam
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM Bonus bonus
            WHERE bonus.id = :bonusId
                AND bonus.bonusToGradingScale.id IN (
                    SELECT gradingScale.id
                    FROM GradingScale gradingScale
                    WHERE gradingScale.exam.id = :examId
                )
            """)
    int deleteByIdAndExamId(@Param("bonusId") long bonusId, @Param("examId") long examId);

}
