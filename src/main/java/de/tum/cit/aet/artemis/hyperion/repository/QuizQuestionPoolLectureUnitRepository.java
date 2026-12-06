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
     * Stores what a build saw of a lecture unit, leaving whether the unit is excluded untouched.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @param fingerprint   the fingerprint of the unit's material, or {@code null} when the unit has no readable material
     * @param builtAt       when the build reconciled the unit
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolLectureUnit unit
            SET unit.fingerprint = :fingerprint, unit.lastBuiltAt = :builtAt, unit.updatedAt = :builtAt
            WHERE unit.course.id = :courseId AND unit.lectureUnitId = :lectureUnitId
            """)
    int updateBuildState(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId, @Param("fingerprint") @Nullable String fingerprint,
            @Param("builtAt") ZonedDateTime builtAt);

    @Query("""
            SELECT unit
            FROM QuizQuestionPoolLectureUnit unit
            WHERE unit.course.id = :courseId AND unit.lectureUnitId = :lectureUnitId
            """)
    Optional<QuizQuestionPoolLectureUnit> findByCourseIdAndLectureUnitId(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId);

    /**
     * Finds the stored screening of a lecture unit's material.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @return the screening, empty when the unit has no record or its material has not been screened since it last changed
     */
    default Optional<QuizQuestionPoolScreening> findScreening(long courseId, long lectureUnitId) {
        return findByCourseIdAndLectureUnitId(courseId, lectureUnitId).map(QuizQuestionPoolLectureUnit::getScreening);
    }

    /**
     * Stores or clears the screening of a lecture unit's material, leaving everything else untouched.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @param screening     the screening, or {@code null} to have the material screened again at the next build
     * @param updatedAt     when the screening was stored or cleared
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolLectureUnit unit
            SET unit.screening = :screening, unit.updatedAt = :updatedAt
            WHERE unit.course.id = :courseId AND unit.lectureUnitId = :lectureUnitId
            """)
    int updateScreening(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId, @Param("screening") @Nullable QuizQuestionPoolScreening screening,
            @Param("updatedAt") ZonedDateTime updatedAt);

    /**
     * Finds the stored descriptions of the figures on the slides of a lecture unit's material.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @return the descriptions, empty when the unit has no record or no page of its material has been described since it last changed
     */
    default Optional<QuizQuestionPoolFigureDescriptions> findFigureDescriptions(long courseId, long lectureUnitId) {
        return findByCourseIdAndLectureUnitId(courseId, lectureUnitId).map(QuizQuestionPoolLectureUnit::getFigureDescriptions);
    }

    /**
     * Stores or clears the descriptions of the figures on the slides of a lecture unit's material, leaving everything else untouched.
     *
     * @param courseId           the course
     * @param lectureUnitId      the lecture unit
     * @param figureDescriptions the descriptions, or {@code null} to have the pages described again at the next build with visual analysis on
     * @param updatedAt          when the descriptions were stored or cleared
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolLectureUnit unit
            SET unit.figureDescriptions = :figureDescriptions, unit.updatedAt = :updatedAt
            WHERE unit.course.id = :courseId AND unit.lectureUnitId = :lectureUnitId
            """)
    int updateFigureDescriptions(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId,
            @Param("figureDescriptions") @Nullable QuizQuestionPoolFigureDescriptions figureDescriptions, @Param("updatedAt") ZonedDateTime updatedAt);

    /**
     * Stores or clears which slide pages of a lecture unit's material hold something to test, leaving everything else untouched.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @param testablePages the slide pages with a line to test, in ascending order; {@code null} for a text, and to clear them after the material changed
     * @param updatedAt     when the pages were stored or cleared
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolLectureUnit unit
            SET unit.testablePages = :testablePages, unit.updatedAt = :updatedAt
            WHERE unit.course.id = :courseId AND unit.lectureUnitId = :lectureUnitId
            """)
    int updateTestablePages(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId, @Param("testablePages") @Nullable List<Integer> testablePages,
            @Param("updatedAt") ZonedDateTime updatedAt);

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
