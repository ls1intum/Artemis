package de.tum.cit.aet.artemis.tutorialgroup.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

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
     * Replaces the registrations of the given type that the students hold in the course. A student that is already registered in the target group keeps that registration,
     * whatever its type, because a student is registered at most once for a tutorial group.
     *
     * @param students     the students whose registrations are replaced
     * @param type         the type of the registrations to replace
     * @param course       the course of the tutorial groups
     * @param replacements the new registrations, with one target group per student
     */
    @Transactional // ok because the deleted registrations have to survive if an insert is rejected
    default void replaceImportedRegistrations(Set<User> students, TutorialGroupRegistrationType type, Course course, List<TutorialGroupRegistration> replacements) {
        var targetGroups = replacements.stream().map(TutorialGroupRegistration::getTutorialGroup).collect(Collectors.toSet());
        var studentsByTargetGroupId = replacements.stream().collect(
                Collectors.groupingBy(replacement -> replacement.getTutorialGroup().getId(), Collectors.mapping(TutorialGroupRegistration::getStudent, Collectors.toSet())));
        var registrationsToKeep = findAllByTutorialGroupIn(targetGroups).stream()
                .filter(registration -> studentsByTargetGroupId.get(registration.getTutorialGroup().getId()).contains(registration.getStudent())).collect(Collectors.toSet());
        var studentsToKeep = registrationsToKeep.stream().map(TutorialGroupRegistration::getStudent).collect(Collectors.toSet());
        deleteImportedRegistrations(students, type, course, registrationsToKeep);
        saveAll(replacements.stream().filter(replacement -> !studentsToKeep.contains(replacement.getStudent())).toList());
    }

    /**
     * Deletes all tutorial group registrations for a given course.
     *
     * @param courseId the ID of the course
     */
    @Transactional // ok because of delete
    @Modifying
    void deleteAllByTutorialGroupCourseId(long courseId);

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
