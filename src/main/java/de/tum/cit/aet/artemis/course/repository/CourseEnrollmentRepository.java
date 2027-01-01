package de.tum.cit.aet.artemis.course.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CoursePrerequisiteRowDTO;
import de.tum.cit.aet.artemis.course.dto.EnrollableCourseDTO;

/**
 * Reads what a user sees and what the server checks before the user enrolls in a course.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface CourseEnrollmentRepository extends ArtemisJpaRepository<Course, Long> {

    /** Selects the enrollment settings of the courses {@code c} for the user with the login {@code :login}. */
    String SELECT_ENROLLABLE_COURSE = """
            SELECT new de.tum.cit.aet.artemis.course.dto.EnrollableCourseDTO(
                c.id, c.title, c.description, c.semester, c.enrollmentConfirmationMessage, c.enrollmentEnabled, c.enrollmentStartDate, c.enrollmentEndDate, c.onlineCourse,
                CASE WHEN EXISTS (
                        SELECT organization.id
                        FROM Course limitedCourse
                            JOIN limitedCourse.organizations organization
                        WHERE limitedCourse.id = c.id
                    )
                    AND NOT EXISTS (
                        SELECT ownOrganization.id
                        FROM User viewer
                            JOIN viewer.organizations ownOrganization
                        WHERE viewer.login = :login
                            AND ownOrganization.id IN (
                                SELECT courseOrganization.id
                                FROM Course organizationCourse
                                    JOIN organizationCourse.organizations courseOrganization
                                WHERE organizationCourse.id = c.id
                            )
                    )
                    THEN TRUE ELSE FALSE END
            )
            FROM Course c
            """;

    /**
     * Finds the courses that are open for enrollment and in which the user is not a student yet.
     *
     * @param login the login of the user
     * @param now   the time at which the enrollment has to be open
     * @return the enrollment settings of the courses
     */
    @Query(SELECT_ENROLLABLE_COURSE + """
            WHERE c.enrollmentEnabled = TRUE
                AND c.enrollmentStartDate <= :now
                AND c.enrollmentEndDate >= :now
                AND NOT EXISTS (
                    SELECT ucr.id
                    FROM UserCourseRole ucr
                    WHERE ucr.course.id = c.id
                        AND ucr.user.login = :login
                        AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
                )
            """)
    List<EnrollableCourseDTO> findAllEnrollmentActiveForUser(@Param("login") String login, @Param("now") ZonedDateTime now);

    @Query(SELECT_ENROLLABLE_COURSE + """
            WHERE c.id = :courseId
            """)
    Optional<EnrollableCourseDTO> findEnrollableCourse(@Param("courseId") long courseId, @Param("login") String login);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.course.dto.CoursePrerequisiteRowDTO(
                c.id, prerequisite.id, prerequisite.title, prerequisite.description, prerequisite.taxonomy, prerequisite.softDueDate, prerequisite.masteryThreshold,
                prerequisite.optional
            )
            FROM Course c
                JOIN c.prerequisites prerequisite
            WHERE c.id IN :courseIds
            """)
    List<CoursePrerequisiteRowDTO> findPrerequisitesByCourseIds(@Param("courseIds") Collection<Long> courseIds);

    /**
     * Get the enrollment settings of a single course for a user.
     *
     * @param courseId the id of the course
     * @param login    the login of the user who wants to enroll
     * @return the enrollment settings of the course
     */
    default EnrollableCourseDTO findEnrollableCourseElseThrow(long courseId, String login) {
        return getArbitraryValueElseThrow(findEnrollableCourse(courseId, login), String.valueOf(courseId));
    }
}
