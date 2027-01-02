package de.tum.cit.aet.artemis.tutorialgroup.repository;

import java.time.ZonedDateTime;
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
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.tutorialgroup.config.TutorialGroupEnabled;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupFreePeriod;

@Conditional(TutorialGroupEnabled.class)
@Lazy
@Repository
public interface TutorialGroupFreePeriodRepository extends ArtemisJpaRepository<TutorialGroupFreePeriod, Long> {

    /**
     * Finds the free periods that overlap with the given time span. A free period that only touches the span, for example because it ends when the span starts, does not overlap.
     *
     * @param course the course of the free periods
     * @param start  the start of the time span
     * @param end    the end of the time span
     * @return the overlapping free periods
     */
    @Query("""
            SELECT period
            FROM TutorialGroupFreePeriod period
            WHERE period.start < :end
                AND period.end > :start
                AND period.tutorialGroupsConfiguration.course = :course
            """)
    Set<TutorialGroupFreePeriod> findOverlappingInSameCourse(@Param("course") Course course, @Param("start") ZonedDateTime start, @Param("end") ZonedDateTime end);

    /**
     * Finds the first free period that overlaps with the given time span, see {@link #findOverlappingInSameCourse}.
     *
     * @param course the course of the free periods
     * @param start  the start of the time span
     * @param end    the end of the time span
     * @return the first overlapping free period, if there is one
     */
    default Optional<TutorialGroupFreePeriod> findFirstOverlappingInSameCourse(Course course, ZonedDateTime start, ZonedDateTime end) {
        return findOverlappingInSameCourse(course, start, end).stream().findFirst();
    }

    Set<TutorialGroupFreePeriod> findAllByTutorialGroupsConfigurationCourseId(Long courseId);

    /**
     * Deletes a free period. The sessions that it cancelled must be released first, because they reference it.
     *
     * @param freePeriodId the ID of the free period
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM TutorialGroupFreePeriod period
            WHERE period.id = :freePeriodId
            """)
    void deleteFreePeriod(@Param("freePeriodId") long freePeriodId);

    /**
     * Deletes all free periods of a course. The sessions that they cancelled must be deleted or released first, because they reference them.
     *
     * @param courseId the ID of the course
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM TutorialGroupFreePeriod period
            WHERE period.tutorialGroupsConfiguration.id IN (SELECT configuration.id FROM TutorialGroupsConfiguration configuration WHERE configuration.course.id = :courseId)
            """)
    void deleteAllByCourseId(@Param("courseId") long courseId);
}
