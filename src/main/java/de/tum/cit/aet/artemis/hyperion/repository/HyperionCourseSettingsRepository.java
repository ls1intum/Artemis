package de.tum.cit.aet.artemis.hyperion.repository;

import java.util.Optional;
import java.util.function.UnaryOperator;

import jakarta.persistence.LockModeType;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettingsEntity;
import de.tum.cit.aet.artemis.hyperion.dto.HyperionCourseSettingsDTO;

/**
 * Spring Data repository for the Hyperion course settings.
 */
@Lazy
@Repository
@Conditional(HyperionEnabled.class)
public interface HyperionCourseSettingsRepository extends ArtemisJpaRepository<HyperionCourseSettingsEntity, Long> {

    Optional<HyperionCourseSettingsEntity> findByCourseId(Long courseId);

    boolean existsByCourseIdAndStudentPracticeEnabledTrue(long courseId);

    /**
     * Changes student access independently of the generation settings.
     *
     * @param courseId the course whose access is changing
     * @param enabled  whether students may practise
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE HyperionCourseSettingsEntity entity
            SET entity.studentPracticeEnabled = :enabled
            WHERE entity.courseId = :courseId
            """)
    int updateStudentPracticeEnabled(@Param("courseId") long courseId, @Param("enabled") boolean enabled);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT entity
            FROM HyperionCourseSettingsEntity entity
            WHERE entity.courseId = :courseId
            """)
    Optional<HyperionCourseSettingsEntity> findForSettingsUpdate(@Param("courseId") long courseId);

    /**
     * The overnight switch and the generation form edit different fields of the same JSON value.
     * Apply each edit to the latest committed value while holding the course settings row lock.
     *
     * @param courseId the course
     * @param change   the requested change to the generation settings
     * @return the resulting settings, or empty when the course has no row
     */
    @Transactional // ok because both selecting the locked row and updating its JSON must share a transaction
    default Optional<HyperionCourseSettingsDTO> editSettings(long courseId, UnaryOperator<HyperionCourseSettings> change) {
        return findForSettingsUpdate(courseId).map(entity -> {
            HyperionCourseSettings updated = change.apply(entity.getSettings());
            updateSettings(courseId, updated);
            return HyperionCourseSettingsDTO.of(updated, entity.isStudentPracticeEnabled());
        });
    }

    /**
     * Replaces the generation settings inside the transaction that locked the row in {@link #editSettings}.
     *
     * @param courseId the course
     * @param settings the validated settings
     * @return the number of updated rows, zero when the course has no row
     */
    @Modifying
    @Query("""
            UPDATE HyperionCourseSettingsEntity entity
            SET entity.settings = :settings
            WHERE entity.courseId = :courseId
            """)
    int updateSettings(@Param("courseId") long courseId, @Param("settings") HyperionCourseSettings settings);
}
