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

    /** The outcome of {@link #joinSeries(long, long, String)}. */
    enum SeriesJoin {
        JOINED, DIFFERENT_SERIES, TEST_COURSE
    }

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

    @Query("""
            SELECT COUNT(c) > 0
            FROM Course c
            WHERE c.id IN :courseIds
                AND c.testCourse = TRUE
            """)
    boolean existsTestCourseAmong(@Param("courseIds") Collection<Long> courseIds);

    /**
     * Puts a course into the series of its previous course, creating the series if neither course has one. Both courses are locked first and their series are read
     * afterwards, so two links that involve the same course cannot both see it without a series and create two series.
     *
     * @param courseId      the course that continues the previous one
     * @param previousId    the earlier instance
     * @param previousTitle the title of a new series, which is the title of the earlier instance
     * @return {@link SeriesJoin#DIFFERENT_SERIES} if both courses are in different series already and {@link SeriesJoin#TEST_COURSE} if one of them turned into a test course
     *         after the caller checked it, in which case nothing was changed
     */
    @Transactional // ok because the courses are locked, read and assigned together
    default SeriesJoin joinSeries(long courseId, long previousId, String previousTitle) {
        lockCoursesInOrder(List.of(courseId, previousId));
        // The caller checked the flags before this transaction, so a concurrent update may have turned a course into a test course since
        if (existsTestCourseAmong(List.of(courseId, previousId))) {
            return SeriesJoin.TEST_COURSE;
        }
        Long courseSeriesId = findSeriesIdOfCourse(courseId).orElse(null);
        Long previousSeriesId = findSeriesIdOfCourse(previousId).orElse(null);
        if (courseSeriesId != null && previousSeriesId != null) {
            return courseSeriesId.equals(previousSeriesId) ? SeriesJoin.JOINED : SeriesJoin.DIFFERENT_SERIES;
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
        return SeriesJoin.JOINED;
    }
}
