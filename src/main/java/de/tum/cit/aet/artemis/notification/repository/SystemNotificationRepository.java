package de.tum.cit.aet.artemis.notification.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;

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
import de.tum.cit.aet.artemis.notification.domain.notification.SystemNotification;
import de.tum.cit.aet.artemis.notification.dto.SystemNotificationDTO;

/**
 * Spring Data repository for the Notification entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface SystemNotificationRepository extends ArtemisJpaRepository<SystemNotification, Long> {

    Page<SystemNotificationDTO> findAllProjectedBy(Pageable pageable);

    /**
     * Deletes a system notification.
     *
     * @param notificationId the ID of the notification
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM SystemNotification notification
            WHERE notification.id = :notificationId
            """)
    void deleteNotification(@Param("notificationId") long notificationId);

    @Query("""
            SELECT notification.id, notification.title, notification.text, notification.notificationDate, notification.expireDate, notification.type
            FROM SystemNotification notification
            WHERE notification.expireDate >= :now
                OR notification.expireDate IS NULL
            ORDER BY notification.notificationDate ASC
            """)
    List<SystemNotificationDTO> findAllActiveAndFutureSystemNotifications(@Param("now") ZonedDateTime now);
}
