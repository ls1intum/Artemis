package de.tum.cit.aet.artemis.tutorialgroup.repository;

import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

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

}
