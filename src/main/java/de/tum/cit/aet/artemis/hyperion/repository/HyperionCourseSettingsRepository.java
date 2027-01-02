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
import de.tum.cit.aet.artemis.hyperion.dto.HyperionCourseSettingsRowDTO;

/**
 * Spring Data repository for the Hyperion course settings.
 */
@Lazy
@Repository
@Conditional(HyperionEnabled.class)
public interface HyperionCourseSettingsRepository extends ArtemisJpaRepository<HyperionCourseSettingsEntity, Long> {

    @Query("""
            SELECT s.settings, s.onlyReviewedQuestions, s.studentPracticeEnabled, s.openStudentPracticeWhenComplete
            FROM HyperionCourseSettingsEntity s
            WHERE s.courseId = :courseId
            """)
    Optional<HyperionCourseSettingsRowDTO> findManagementSettings(long courseId);

    boolean existsByCourseIdAndStudentPracticeEnabledTrue(long courseId);

    boolean existsByCourseIdAndOpenStudentPracticeWhenCompleteTrue(long courseId);

    boolean existsByCourseIdAndOnlyReviewedQuestionsTrue(long courseId);

    /**
     * Sets whether the course uses only the pool questions an instructor marked as reviewed, independently of the generation settings.
     *
     * @param courseId the course
     * @param enabled  whether only reviewed questions are used
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE HyperionCourseSettingsEntity entity
            SET entity.onlyReviewedQuestions = :enabled
            WHERE entity.courseId = :courseId
            """)
    int updateOnlyReviewedQuestions(@Param("courseId") long courseId, @Param("enabled") boolean enabled);

    /**
     * Changes student access independently of the generation settings. An instructor's choice wins over opening practice once the first pool
     * is complete, so the change clears that request.
     *
     * @param courseId the course whose access is changing
     * @param enabled  whether students may practise
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE HyperionCourseSettingsEntity entity
            SET entity.studentPracticeEnabled = :enabled, entity.openStudentPracticeWhenComplete = FALSE
            WHERE entity.courseId = :courseId
            """)
    int updateStudentPracticeEnabled(@Param("courseId") long courseId, @Param("enabled") boolean enabled);

    /**
     * Sets or clears whether student practice opens on its own once the course's first pool is complete.
     *
     * @param courseId the course
     * @param enabled  whether practice opens then
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE HyperionCourseSettingsEntity entity
            SET entity.openStudentPracticeWhenComplete = :enabled
            WHERE entity.courseId = :courseId
            """)
    int updateOpenStudentPracticeWhenComplete(@Param("courseId") long courseId, @Param("enabled") boolean enabled);

    /**
     * Opens student practice and clears the request to do so in one statement, so that an instructor who turned practice on or off by hand
     * in the meantime, which cleared the request, keeps their choice.
     *
     * @param courseId the course
     * @return 1 when practice opened, 0 when the course had no such request
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE HyperionCourseSettingsEntity entity
            SET entity.studentPracticeEnabled = TRUE, entity.openStudentPracticeWhenComplete = FALSE
            WHERE entity.courseId = :courseId AND entity.openStudentPracticeWhenComplete = TRUE
            """)
    int openStudentPracticeRequestedWhenComplete(@Param("courseId") long courseId);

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
            return HyperionCourseSettingsDTO.of(updated, entity.isOnlyReviewedQuestions(), entity.isStudentPracticeEnabled(), entity.isOpenStudentPracticeWhenComplete());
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
