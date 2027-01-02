package de.tum.cit.aet.artemis.notification.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationStatus;
import de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationStatusType;

/**
 * Repository for the {@link UserCourseNotificationStatus} entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface UserCourseNotificationStatusRepository extends ArtemisJpaRepository<UserCourseNotificationStatus, Long> {

    /**
     * Creates an unseen status of a new notification for each of the given users.
     *
     * @param courseNotificationId the ID of the notification
     * @param userIds              the IDs of the users who receive the notification
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            INSERT INTO UserCourseNotificationStatus (courseNotification, user, status)
            SELECT notification, user, de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationStatusType.UNSEEN
            FROM CourseNotification notification, User user
            WHERE notification.id = :courseNotificationId
                AND user.id IN :userIds
            """)
    void insertUnseenForUsers(@Param("courseNotificationId") long courseNotificationId, @Param("userIds") Set<Long> userIds);

    /**
     * Updates the status of multiple user course notifications for a specific user.
     *
     * @param courseNotificationIds the list of course notification IDs to update
     * @param userId                the ID of the user
     * @param status                the new status to set
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE UserCourseNotificationStatus ucns
            SET ucns.status = :status
            WHERE ucns.user.id = :userId
                AND ucns.courseNotification.id IN :courseNotificationIds
            """)
    void updateUserCourseNotificationStatusForUserIdAndCourseNotificationIds(@Param("courseNotificationIds") List<Long> courseNotificationIds, @Param("userId") Long userId,
            @Param("status") UserCourseNotificationStatusType status);

    /**
     * Marks displayed notifications as seen only while they are still unseen, preserving concurrent archives.
     *
     * @param courseNotificationIds the IDs of the displayed notifications
     * @param userId                the ID of the user who displayed them
     * @param courseId              the ID of the course whose notifications were displayed
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE UserCourseNotificationStatus ucns
            SET ucns.status = de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationStatusType.SEEN
            WHERE ucns.user.id = :userId
                AND ucns.status = 0
                AND ucns.courseNotification.id IN :courseNotificationIds
                AND ucns.courseNotification.id IN (
                    SELECT cn.id FROM CourseNotification cn WHERE cn.course.id = :courseId
                )
            """)
    void markUnseenNotificationsAsSeen(@Param("courseNotificationIds") List<Long> courseNotificationIds, @Param("userId") Long userId, @Param("courseId") Long courseId);

    /**
     * Updates the status of multiple user course notifications for a specific user.
     *
     * @param userId   the ID of the user
     * @param courseId the ID of the course
     * @param status   the new status to set
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE UserCourseNotificationStatus ucns
            SET ucns.status = :status
            WHERE ucns.user.id = :userId
                AND ucns.courseNotification.id IN (
                    SELECT ucn.id FROM CourseNotification ucn WHERE ucn.course.id = :courseId
                )
            """)
    void updateUserCourseNotificationStatusForUserIdCourseId(@Param("userId") Long userId, @Param("courseId") Long courseId,
            @Param("status") UserCourseNotificationStatusType status);

    record UnseenCount(long courseId, long count) {
    }

    /**
     * Count unseen notifications for the dashboard's visible courses in one pass.
     *
     * @param userId    the dashboard viewer
     * @param courseIds the active courses visible to the viewer
     * @return unseen counts by course, omitting courses with no unseen notifications
     */
    @Query("""
            SELECT s.courseNotification.course.id, COUNT(s)
            FROM UserCourseNotificationStatus s
            WHERE s.user.id = :userId AND s.status = 0 AND s.courseNotification.course.id IN :courseIds
            GROUP BY s.courseNotification.course.id
            """)
    List<UnseenCount> countUnseenByCourse(@Param("userId") long userId, @Param("courseIds") Set<Long> courseIds);

    /**
     * Deletes the status of all course notifications of a user.
     *
     * @param userId the ID of the user
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM UserCourseNotificationStatus s
            WHERE s.user.id = :userId
            """)
    void deleteAllByUserId(@Param("userId") long userId);
}
