package de.tum.cit.aet.artemis.account.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.ConductAgreement;
import de.tum.cit.aet.artemis.account.domain.ConductAgreementId;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data repository for the Code of Conduct Agreement entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ConductAgreementRepository extends ArtemisJpaRepository<ConductAgreement, ConductAgreementId> {

    /**
     * Check whether the user agreed to a course's code of conduct.
     *
     * @param courseId the ID of the code of conduct's course
     * @param userId   the user's ID
     * @return true if the user agreed to the course's code of conduct
     */
    boolean existsByCourseIdAndUserId(Long courseId, Long userId);

    /**
     * Delete all users' agreements to a course's code of conduct.
     *
     * @param courseId the ID of the code of conduct's course
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM ConductAgreement agreement
            WHERE agreement.course.id = :courseId
            """)
    void deleteByCourseId(@Param("courseId") Long courseId);
}
