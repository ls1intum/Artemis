package de.tum.cit.aet.artemis.course.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.domain.CourseSeries;

/**
 * Spring Data JPA repository for the {@link CourseSeries} entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface CourseSeriesRepository extends ArtemisJpaRepository<CourseSeries, Long> {

    @Transactional // ok because of update
    @Modifying
    @Query("""
            UPDATE Course c
            SET c.seriesId = :seriesId
            WHERE c.id IN :courseIds
            """)
    int assignCourses(@Param("seriesId") long seriesId, @Param("courseIds") Collection<Long> courseIds);

    /**
     * Deletes the series if no course references it any more. One statement decides and deletes, so a course that joins
     * at the same time is never left without its series.
     *
     * @param seriesId the series to delete when it has no members
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM CourseSeries s
            WHERE s.id = :seriesId
                AND NOT EXISTS (SELECT c.id FROM Course c WHERE c.seriesId = :seriesId)
            """)
    void deleteIfWithoutCourses(@Param("seriesId") long seriesId);

    /**
     * Creates a series and puts the given courses into it, in one transaction so that no series without members is left
     * behind when assigning the courses fails.
     *
     * @param title     the title of the series
     * @param courseIds the courses that are the first members
     * @return the id of the new series
     */
    @Transactional // ok because the series and its first members must be stored together
    default long createSeriesFor(String title, Collection<Long> courseIds) {
        CourseSeries series = save(new CourseSeries(title));
        assignCourses(series.getId(), courseIds);
        return series.getId();
    }
}
