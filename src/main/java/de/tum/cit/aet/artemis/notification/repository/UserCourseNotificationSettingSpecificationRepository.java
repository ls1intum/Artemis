package de.tum.cit.aet.artemis.notification.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.notification.domain.NotificationChannelOption;
import de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationSettingSpecification;
import de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationSettingSpecification.UserCourseNotificationSettingSpecificationId;
import de.tum.cit.aet.artemis.notification.dto.UserCourseNotificationSettingSpecificationDTO;
import de.tum.cit.aet.artemis.notification.dto.UserCourseNotificationSettingSpecificationEntryDTO;

/**
 * Repository for the {@link UserCourseNotificationSettingSpecification} entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface UserCourseNotificationSettingSpecificationRepository
        extends ArtemisJpaRepository<UserCourseNotificationSettingSpecification, UserCourseNotificationSettingSpecificationId> {

    /**
     * Read the affected rows once and update them while managed. Only new notification types need inserts.
     *
     * @param userId   owner of the settings
     * @param courseId course for the settings
     * @param changes  explicitly provided channel values per notification type
     */
    @Transactional // ok because the read and updates must share one persistence context
    default void applyChannelChanges(long userId, long courseId, Map<Short, Map<NotificationChannelOption, Boolean>> changes) {
        var existing = findAllByUserIdAndCourseIdAndCourseNotificationTypeIn(userId, courseId, List.copyOf(changes.keySet())).stream()
                .collect(Collectors.toMap(UserCourseNotificationSettingSpecification::getCourseNotificationType, spec -> spec));
        changes.forEach((type, channels) -> {
            var setting = existing.get(type);
            if (setting == null) {
                insertSetting(userId, courseId, type, channels.getOrDefault(NotificationChannelOption.EMAIL, false), channels.getOrDefault(NotificationChannelOption.PUSH, false),
                        channels.getOrDefault(NotificationChannelOption.WEBAPP, false));
            }
            else {
                setting.setEmail(channels.getOrDefault(NotificationChannelOption.EMAIL, setting.isEmail()));
                setting.setPush(channels.getOrDefault(NotificationChannelOption.PUSH, setting.isPush()));
                setting.setWebapp(channels.getOrDefault(NotificationChannelOption.WEBAPP, setting.isWebapp()));
            }
        });
    }

    /**
     * Creates the setting of a user for a notification type that has none yet in the course.
     *
     * @param userId   owner of the setting
     * @param courseId course for the setting
     * @param type     identifier of the notification type
     * @param email    whether the user receives emails
     * @param push     whether the user receives push notifications
     * @param webapp   whether the user sees the notifications in the web application
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            INSERT INTO UserCourseNotificationSettingSpecification (user, course, courseNotificationType, email, push, webapp, summary)
            SELECT user, course, :type, :email, :push, :webapp, FALSE
            FROM User user, Course course
            WHERE user.id = :userId
                AND course.id = :courseId
            """)
    void insertSetting(@Param("userId") long userId, @Param("courseId") long courseId, @Param("type") short type, @Param("email") boolean email, @Param("push") boolean push,
            @Param("webapp") boolean webapp);

    /***
     * Get the user setting specification for a given notification type id, user id and course id. Not cached.
     *
     * @param userId           to query for
     * @param courseId         to query for
     * @param notificationType to query for
     *
     * @return The setting specification entity or null if not exists
     */
    List<UserCourseNotificationSettingSpecification> findAllByUserIdAndCourseIdAndCourseNotificationTypeIn(Long userId, Long courseId, List<Short> notificationType);

    /***
     * Get the user setting specifications for a given user id and course id. Cached until changed (save or delete is called).
     *
     * @param userId   to query for
     * @param courseId to query for
     *
     * @return The channels the user has enabled per notification type.
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.notification.dto.UserCourseNotificationSettingSpecificationDTO(
                s.courseNotificationType, s.email, s.push, s.webapp)
            FROM UserCourseNotificationSettingSpecification s
            WHERE s.user.id = :userId
                AND s.course.id = :courseId
            """)
    List<UserCourseNotificationSettingSpecificationDTO> findAllByUserIdAndCourseId(@Param("userId") Long userId, @Param("courseId") Long courseId);

    /***
     * Get the setting specifications of every given user in a course, in one query.
     * <p>
     * The counterpart of the batched preset read: only users on a custom preset need their specifications, and asking
     * per user put a query on every one of them.
     *
     * @param userIds  the users to query for
     * @param courseId to query for
     *
     * @return one entry per user and notification type the users have specifications for
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.notification.dto.UserCourseNotificationSettingSpecificationEntryDTO(
                s.user.id, s.courseNotificationType, s.email, s.push, s.webapp)
            FROM UserCourseNotificationSettingSpecification s
            WHERE s.user.id IN :userIds
                AND s.course.id = :courseId
            """)
    List<UserCourseNotificationSettingSpecificationEntryDTO> findAllByUserIdsAndCourseId(@Param("userIds") Collection<Long> userIds, @Param("courseId") Long courseId);

    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM UserCourseNotificationSettingSpecification s
            WHERE s.user.id = :userId AND s.course.id = :courseId
            """)
    void deleteSpecifications(long userId, long courseId);

    /***
     * Deleting will clear the user's cached settings.
     *
     * @param userCourseNotificationSettingSpecification to delete
     */
    @Transactional // OK because of delete
    @Modifying
    @Override
    void delete(UserCourseNotificationSettingSpecification userCourseNotificationSettingSpecification);

    /**
     * Find all course notification setting specifications by user id.
     *
     * @param userId id to query for
     * @return list of course notification setting specifications for the user
     */
    List<UserCourseNotificationSettingSpecification> findAllByUserId(long userId);

    /**
     * Checks whether the user with the given login has explicitly switched the e-mail channel on for at least one notification
     * type in at least one course.
     *
     * @param login the login of the user
     * @return true if a specification of the user enables e-mail
     */
    @Query("""
            SELECT COUNT(s) > 0
            FROM UserCourseNotificationSettingSpecification s
            WHERE s.email = TRUE
                AND s.user.login = :login
            """)
    boolean existsEmailEnabledByUserLogin(@Param("login") String login);

    // NOTE: we need to clear all cached entries because we don't know which users had a specification for the course
    @Transactional // OK because of delete
    @Modifying
    void deleteAllByCourseId(long courseId);
}
