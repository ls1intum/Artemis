package de.tum.cit.aet.artemis.hyperion.repository;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolFigureDescriptions;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolLectureUnit;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitSummaryDTO;

/**
 * Spring Data repository for what the quiz question pool records per lecture unit.
 */
@Lazy
@Repository
@Conditional(HyperionEnabled.class)
public interface QuizQuestionPoolLectureUnitRepository extends ArtemisJpaRepository<QuizQuestionPoolLectureUnit, Long> {

    @Query("""
            SELECT unit
            FROM QuizQuestionPoolLectureUnit unit
            WHERE unit.course.id = :courseId
            ORDER BY unit.lectureUnitId
            """)
    List<QuizQuestionPoolLectureUnit> findAllByCourseId(@Param("courseId") long courseId);

    /**
     * Returns what the lecture units panel and the plan read of the course's unit records, without their screening and figure descriptions.
     *
     * @param courseId the course
     * @return the summary of every unit record of the course
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitSummaryDTO(unit.lectureUnitId, unit.excluded, unit.slideCount, unit.testablePages)
            FROM QuizQuestionPoolLectureUnit unit
            WHERE unit.course.id = :courseId
            """)
    List<QuizQuestionPoolLectureUnitSummaryDTO> findSummariesByCourseId(@Param("courseId") long courseId);

    /**
     * Stores what a build saw of a lecture unit, leaving whether the unit is excluded untouched.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @param fingerprint   the fingerprint of the unit's material, or {@code null} when the unit has no readable material
     * @param slideCount    the number of slides of the unit's material, or {@code null} when the unit has no readable material
     * @param builtAt       when the build reconciled the unit
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolLectureUnit unit
            SET unit.fingerprint = :fingerprint, unit.slideCount = :slideCount, unit.lastBuiltAt = :builtAt, unit.updatedAt = :builtAt
            WHERE unit.course.id = :courseId AND unit.lectureUnitId = :lectureUnitId
            """)
    int updateBuildState(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId, @Param("fingerprint") @Nullable String fingerprint,
            @Param("slideCount") @Nullable Integer slideCount, @Param("builtAt") ZonedDateTime builtAt);

    /**
     * Stores the number of slides of a lecture unit's material, leaving everything else untouched; like {@link #updateScreening}, only while the
     * unit's record names the material they were counted from.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @param fingerprint   the fingerprint of the material the slides were counted from
     * @param slideCount    the number of slides
     * @param updatedAt     when the slides were counted
     * @return the number of updated rows, 0 when the record names other material
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolLectureUnit unit
            SET unit.slideCount = :slideCount, unit.updatedAt = :updatedAt
            WHERE unit.course.id = :courseId AND unit.lectureUnitId = :lectureUnitId AND unit.fingerprint = :fingerprint
            """)
    int updateSlideCount(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId, @Param("fingerprint") String fingerprint,
            @Param("slideCount") int slideCount, @Param("updatedAt") ZonedDateTime updatedAt);

    @Query("""
            SELECT unit
            FROM QuizQuestionPoolLectureUnit unit
            WHERE unit.course.id = :courseId AND unit.lectureUnitId = :lectureUnitId
            """)
    Optional<QuizQuestionPoolLectureUnit> findByCourseIdAndLectureUnitId(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId);

    /**
     * Stores the screening of a lecture unit's material, leaving everything else untouched. The screening is stored only while the unit's record
     * names the material it was made from, so that a build that read earlier material, such as one that lost its lease, cannot store its
     * screening for material that changed since.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @param fingerprint   the fingerprint of the material that was screened
     * @param screening     the screening
     * @param updatedAt     when the screening was stored
     * @return the number of updated rows, 0 when the record names other material
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolLectureUnit unit
            SET unit.screening = :screening, unit.updatedAt = :updatedAt
            WHERE unit.course.id = :courseId AND unit.lectureUnitId = :lectureUnitId AND unit.fingerprint = :fingerprint
            """)
    int updateScreening(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId, @Param("fingerprint") String fingerprint,
            @Param("screening") QuizQuestionPoolScreening screening, @Param("updatedAt") ZonedDateTime updatedAt);

    /**
     * Stores the descriptions of the figures on the slides of a lecture unit's material, leaving everything else untouched; like
     * {@link #updateScreening}, only while the unit's record names the material they were made from.
     *
     * @param courseId           the course
     * @param lectureUnitId      the lecture unit
     * @param fingerprint        the fingerprint of the material whose figures were described
     * @param figureDescriptions the descriptions
     * @param updatedAt          when the descriptions were stored
     * @return the number of updated rows, 0 when the record names other material
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolLectureUnit unit
            SET unit.figureDescriptions = :figureDescriptions, unit.updatedAt = :updatedAt
            WHERE unit.course.id = :courseId AND unit.lectureUnitId = :lectureUnitId AND unit.fingerprint = :fingerprint
            """)
    int updateFigureDescriptions(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId, @Param("fingerprint") String fingerprint,
            @Param("figureDescriptions") QuizQuestionPoolFigureDescriptions figureDescriptions, @Param("updatedAt") ZonedDateTime updatedAt);

    /**
     * Stores which slide pages of a lecture unit's material hold something to test, leaving everything else untouched; like
     * {@link #updateScreening}, only while the unit's record names the material they were counted from.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @param fingerprint   the fingerprint of the material the pages were counted from
     * @param testablePages the slide pages with a line to test, in ascending order; {@code null} for a text
     * @param updatedAt     when the pages were stored
     * @return the number of updated rows, 0 when the record names other material
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolLectureUnit unit
            SET unit.testablePages = :testablePages, unit.updatedAt = :updatedAt
            WHERE unit.course.id = :courseId AND unit.lectureUnitId = :lectureUnitId AND unit.fingerprint = :fingerprint
            """)
    int updateTestablePages(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId, @Param("fingerprint") String fingerprint,
            @Param("testablePages") @Nullable List<Integer> testablePages, @Param("updatedAt") ZonedDateTime updatedAt);

    /**
     * Stores what a build saw of a lecture unit whose material changed, or that lost it, and clears in the same statement what builds read from
     * the earlier material: its screening, the descriptions of its figures and its testable slide pages, so that the next build screens,
     * describes and counts the current material. A build still at work on the earlier material stores its analysis only on that material's
     * fingerprint (see {@link #updateScreening}), so none of it reaches the record once this statement ran. Whether the unit is excluded stays
     * untouched.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @param fingerprint   the fingerprint of the unit's current material, or {@code null} when the unit has no readable material
     * @param slideCount    the number of slides of the unit's current material, or {@code null} when it is not known
     * @param builtAt       when the build reconciled the unit
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolLectureUnit unit
            SET unit.fingerprint = :fingerprint, unit.slideCount = :slideCount, unit.screening = NULL, unit.figureDescriptions = NULL, unit.testablePages = NULL, unit.lastBuiltAt = :builtAt,
                unit.updatedAt = :builtAt
            WHERE unit.course.id = :courseId AND unit.lectureUnitId = :lectureUnitId
            """)
    int replaceMaterial(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId, @Param("fingerprint") @Nullable String fingerprint,
            @Param("slideCount") @Nullable Integer slideCount, @Param("builtAt") ZonedDateTime builtAt);

    /**
     * Stores whether a lecture unit is excluded from generation, leaving what builds recorded about it untouched.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @param excluded      whether the unit is excluded
     * @param updatedAt     when the instructor changed it
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolLectureUnit unit
            SET unit.excluded = :excluded, unit.updatedAt = :updatedAt
            WHERE unit.course.id = :courseId AND unit.lectureUnitId = :lectureUnitId
            """)
    int updateExcluded(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId, @Param("excluded") boolean excluded,
            @Param("updatedAt") ZonedDateTime updatedAt);
}
