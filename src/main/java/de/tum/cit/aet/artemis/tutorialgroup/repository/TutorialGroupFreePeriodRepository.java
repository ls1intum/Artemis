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

    @Query("""
            SELECT period
            FROM TutorialGroupFreePeriod period
            WHERE period.start <= :toInclusive
                AND period.end >= :fromInclusive
                AND period.tutorialGroupsConfiguration.course = :course
            """)
    Set<TutorialGroupFreePeriod> findOverlappingInSameCourse(@Param("course") Course course, @Param("fromInclusive") ZonedDateTime fromInclusive,
            @Param("toInclusive") ZonedDateTime toInclusive);

    @Query("""
            SELECT period
            FROM TutorialGroupFreePeriod period
            WHERE period.start < :toExclusive
                AND period.end > :fromExclusive
                AND period.tutorialGroupsConfiguration.course = :course
            """)
    Set<TutorialGroupFreePeriod> findOverlappingInSameCourseExclusive(@Param("course") Course course, @Param("fromExclusive") ZonedDateTime fromExclusive,
            @Param("toExclusive") ZonedDateTime toExclusive);

    /**
     * Finds the first overlapping tutorial group free period in the same course.
     *
     * @param course        The course to check for overlapping periods. * @param fromInclusive The start date and time of the period to check.
     * @param fromInclusive The start date and time of the period to check.
     * @param toInclusive   The end date and time of the period to check.
     * @return An Optional containing the first overlapping TutorialGroupFreePeriod, if any.
     */
    default Optional<TutorialGroupFreePeriod> findFirstOverlappingInSameCourse(Course course, ZonedDateTime fromInclusive, ZonedDateTime toInclusive) {
        return findOverlappingInSameCourse(course, fromInclusive, toInclusive).stream().findFirst();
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
