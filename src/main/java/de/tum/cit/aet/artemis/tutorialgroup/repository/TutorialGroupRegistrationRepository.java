package de.tum.cit.aet.artemis.tutorialgroup.repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.tutorialgroup.config.TutorialGroupEnabled;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroup;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupRegistration;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupRegistrationType;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupStudentDTO;

@Conditional(TutorialGroupEnabled.class)
@Lazy
@Repository
public interface TutorialGroupRegistrationRepository extends ArtemisJpaRepository<TutorialGroupRegistration, Long> {

    Optional<TutorialGroupRegistration> findTutorialGroupRegistrationByTutorialGroupAndStudentAndType(TutorialGroup tutorialGroup, User student,
            TutorialGroupRegistrationType type);

    Set<TutorialGroupRegistration> findAllByTutorialGroupAndType(TutorialGroup tutorialGroup, TutorialGroupRegistrationType type);

    Set<TutorialGroupRegistration> findAllByTutorialGroup(TutorialGroup tutorialGroup);

    /**
     * Reads one summary per group with registrations. Groups with no registrations have no row.
     *
     * @param courseId the ID of the course
     * @param userId   the ID of the requesting user
     * @return the registration counts and the requesting user's membership
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.tutorialgroup.repository.TutorialGroupRegistrationSummary(
                r.tutorialGroup.id, COUNT(r), COUNT(CASE WHEN r.student.id = :userId THEN 1 END) > 0)
            FROM TutorialGroupRegistration r
            WHERE r.tutorialGroup.course.id = :courseId
            GROUP BY r.tutorialGroup.id
            """)
    List<TutorialGroupRegistrationSummary> findRegistrationSummariesForCourse(@Param("courseId") long courseId, @Param("userId") long userId);

    /**
     * Deletes the registrations of the given students in every tutorial group of the course except the given one, so their registration in that group, and its date, is kept.
     *
     * @param students      the students whose other registrations are deleted
     * @param type          the registration type to delete
     * @param course        the course of the tutorial groups
     * @param tutorialGroup the tutorial group whose registrations are kept
     */
    @Transactional // ok because of delete
    @Modifying
    void deleteAllByStudentIsInAndTypeAndTutorialGroupCourseAndTutorialGroupNot(Set<User> students, TutorialGroupRegistrationType type, Course course, TutorialGroup tutorialGroup);

    /**
     * Deletes all tutorial group registrations for a given course.
     *
     * @param courseId the ID of the course
     */
    @Transactional // ok because of delete
    @Modifying
    void deleteAllByTutorialGroupCourseId(long courseId);

    /**
     * Finds all tutorial group registrations for a given course with student and tutorial group information.
     *
     * @param courseId the ID of the course
     * @return set of all registrations in the course
     */
    Set<TutorialGroupRegistration> findAllByTutorialGroupCourseId(long courseId);

    /**
     * Finds all tutorial group registrations for a given user for GDPR data export.
     *
     * @param userId the ID of the user
     * @return list of all registrations for the user with tutorial group information
     */
    @Query("""
            SELECT r
            FROM TutorialGroupRegistration r
                LEFT JOIN FETCH r.tutorialGroup tg
                LEFT JOIN FETCH tg.course
            WHERE r.student.id = :userId
            ORDER BY tg.course.title, tg.title
            """)
    List<TutorialGroupRegistration> findAllByStudentIdWithTutorialGroupAndCourse(@Param("userId") long userId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupStudentDTO(
                    student.id,
                    CONCAT(COALESCE(student.firstName, ''), ' ', COALESCE(student.lastName, '')),
                    student.imageUrl,
                    student.login,
                    student.email,
                    student.registrationNumber
            )
            FROM User student
            WHERE EXISTS (SELECT ucr FROM UserCourseRole ucr WHERE ucr.user = student AND ucr.course.id = :courseId AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT)
                AND (LOWER(student.login) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%') OR LOWER(CONCAT(student.firstName, ' ', student.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%'))
                AND NOT EXISTS (
                    SELECT 1
                    FROM TutorialGroupRegistration registration
                    WHERE registration.tutorialGroup.id = :tutorialGroupId AND registration.student.id = student.id
                )
            ORDER BY
                student.login ASC,
                CONCAT(COALESCE(student.firstName, ''), ' ', COALESCE(student.lastName, '')) ASC,
                student.id ASC
            """)
    List<TutorialGroupStudentDTO> searchUnregisteredStudents(@Param("tutorialGroupId") long tutorialGroupId, @Param("courseId") long courseId,
            @Param("loginOrName") String loginOrName, Pageable pageable);
}
