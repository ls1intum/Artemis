package de.tum.cit.aet.artemis.course.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Lock;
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
     * Locks the given course rows, in the order of their ids so that two transactions locking the same courses cannot wait for each other.
     *
     * @param courseIds the courses to lock
     * @return the ids of the locked courses
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT c.id
            FROM Course c
            WHERE c.id IN :courseIds
            ORDER BY c.id
            """)
    List<Long> lockCoursesInOrder(@Param("courseIds") Collection<Long> courseIds);

    @Query("""
            SELECT c.seriesId
            FROM Course c
            WHERE c.id = :courseId
            """)
    Optional<Long> findSeriesIdOfCourse(@Param("courseId") long courseId);

    /**
     * Puts a course into the series of its previous course, creating the series if neither course has one. Both courses are locked first and their series are read
     * afterwards, so two links that involve the same course cannot both see it without a series and create two series.
     *
     * @param courseId      the course that continues the previous one
     * @param previousId    the earlier instance
     * @param previousTitle the title of a new series, which is the title of the earlier instance
     * @return false if both courses are in different series already, in which case nothing was changed
     */
    @Transactional // ok because the courses are locked, read and assigned together
    default boolean joinSeries(long courseId, long previousId, String previousTitle) {
        lockCoursesInOrder(List.of(courseId, previousId));
        Long courseSeriesId = findSeriesIdOfCourse(courseId).orElse(null);
        Long previousSeriesId = findSeriesIdOfCourse(previousId).orElse(null);
        if (courseSeriesId != null && previousSeriesId != null) {
            return courseSeriesId.equals(previousSeriesId);
        }
        if (previousSeriesId != null) {
            assignCourses(previousSeriesId, List.of(courseId));
        }
        else if (courseSeriesId != null) {
            assignCourses(courseSeriesId, List.of(previousId));
        }
        else {
            long seriesId = save(new CourseSeries(previousTitle)).getId();
            assignCourses(seriesId, List.of(courseId, previousId));
        }
        return true;
    }
}
