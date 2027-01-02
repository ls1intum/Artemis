package de.tum.cit.aet.artemis.tutorialgroup.repository;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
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
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupRegistrationExportDTO;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupStudentDTO;

@Conditional(TutorialGroupEnabled.class)
@Lazy
@Repository
public interface TutorialGroupRegistrationRepository extends ArtemisJpaRepository<TutorialGroupRegistration, Long> {

    Set<TutorialGroupRegistration> findAllByTutorialGroupAndType(TutorialGroup tutorialGroup, TutorialGroupRegistrationType type);

    Set<TutorialGroupRegistration> findAllByTutorialGroup(TutorialGroup tutorialGroup);

    /**
     * @param tutorialGroupIds the tutorial groups to notify
     * @return the delivery details of all registered students who are still in the course, each of them once per tutorial group
     */
    @Query("""
            SELECT DISTINCT new de.tum.cit.aet.artemis.tutorialgroup.repository.TutorialGroupNotificationRecipient(
                registration.tutorialGroup.id,
                new de.tum.cit.aet.artemis.notification.dto.CourseNotificationRecipientDTO(
                    student.id, student.login, student.email, student.langKey, student.firstName, student.lastName, student.isTestUser))
            FROM TutorialGroupRegistration registration
                JOIN registration.student student
            WHERE registration.tutorialGroup.id IN :tutorialGroupIds
                AND student.deleted = FALSE
                AND EXISTS (SELECT role FROM UserCourseRole role WHERE role.user = student AND role.course = registration.tutorialGroup.course)
            """)
    List<TutorialGroupNotificationRecipient> findStudentNotificationRecipients(@Param("tutorialGroupIds") Collection<Long> tutorialGroupIds);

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
     * Deletes the registrations of the given students in the tutorial groups of the course, except the given ones, whose registration date is kept.
     *
     * @param students            the students whose registrations are deleted
     * @param type                the registration type to delete
     * @param course              the course of the tutorial groups
     * @param registrationsToKeep the registrations of students who stay in their tutorial group
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM TutorialGroupRegistration registration
            WHERE registration.student IN :students AND registration.type = :type
                AND registration.tutorialGroup IN (SELECT tg FROM TutorialGroup tg WHERE tg.course = :course)
                AND registration NOT IN :registrationsToKeep
            """)
    void deleteImportedRegistrations(Set<User> students, TutorialGroupRegistrationType type, Course course, Set<TutorialGroupRegistration> registrationsToKeep);

    /**
     * Deletes the registration of a student in a tutorial group.
     *
     * @param tutorialGroupId the ID of the tutorial group
     * @param studentId       the ID of the student
     * @param type            the registration type to delete
     * @return the number of deleted registrations, 0 if the student is not registered with this type
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM TutorialGroupRegistration registration
            WHERE registration.tutorialGroup.id = :tutorialGroupId
                AND registration.student.id = :studentId
                AND registration.type = :type
            """)
    int deleteByTutorialGroupIdAndStudentIdAndType(@Param("tutorialGroupId") long tutorialGroupId, @Param("studentId") long studentId,
            @Param("type") TutorialGroupRegistrationType type);

    /**
     * Deletes all tutorial group registrations for a given course.
     *
     * @param courseId the ID of the course
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM TutorialGroupRegistration registration
            WHERE registration.tutorialGroup.id IN (SELECT tg.id FROM TutorialGroup tg WHERE tg.course.id = :courseId)
            """)
    void deleteAllByTutorialGroupCourseId(@Param("courseId") long courseId);

    /**
     * @param courseId course being archived
     * @return one row per registration, including all registration types
     */
    @Query("""
            SELECT g.id, g.title, student.login, student.firstName, student.lastName, r.type
            FROM TutorialGroupRegistration r
                JOIN r.tutorialGroup g
                LEFT JOIN r.student student
            WHERE g.course.id = :courseId
            """)
    List<TutorialGroupRegistrationExportDTO> findRegistrationsForCourseExport(@Param("courseId") long courseId);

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

    @EntityGraph(attributePaths = "student")
    List<TutorialGroupRegistration> findAllByTutorialGroupIn(Collection<TutorialGroup> groups);
}
