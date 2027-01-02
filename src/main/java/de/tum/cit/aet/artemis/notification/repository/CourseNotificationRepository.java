package de.tum.cit.aet.artemis.notification.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.notification.domain.CourseNotification;
import de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationStatusType;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationWithStatusDTO;

/**
 * Repository for the {@link CourseNotification} entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface CourseNotificationRepository extends ArtemisJpaRepository<CourseNotification, Long> {

    /**
     * Find all course notifications for a specific user and course where the status is not archived (value 2)
     * according to {{@link UserCourseNotificationStatusType}}.
     *
     * @param userId   the ID of the user
     * @param courseId the ID of the course
     * @param pageable pageable to filter for
     * @return list of course notifications that match the criteria
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.notification.dto.CourseNotificationWithStatusDTO(
                cn.id,
                cn.course.id,
                cn.type,
                cn.creationDate,
                us.status
            )
            FROM CourseNotification cn
                JOIN cn.userStatuses us
            WHERE us.user.id = :userId
                AND cn.course.id = :courseId
                AND us.status <> 2
            ORDER BY cn.id DESC
            """)
    Page<CourseNotificationWithStatusDTO> findCourseNotificationsByUserIdAndCourseIdAndStatusNotArchived(@Param("userId") Long userId, @Param("courseId") Long courseId,
            Pageable pageable);

    /**
     * Deletes the notifications that are past their deletion date. The database also deletes their parameters and their status for each user.
     *
     * @param date the notifications with an earlier deletion date are deleted
     * @return the number of deleted notifications
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM CourseNotification notification
            WHERE notification.deletionDate < :date
            """)
    int deleteAllByDeletionDateBefore(@Param("date") ZonedDateTime date);

    /**
     * Deletes the notifications of a course. The database also deletes their parameters and their status for each user.
     *
     * @param courseId the id of the course
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM CourseNotification notification
            WHERE notification.course.id = :courseId
            """)
    void deleteAllByCourseId(@Param("courseId") long courseId);
}
