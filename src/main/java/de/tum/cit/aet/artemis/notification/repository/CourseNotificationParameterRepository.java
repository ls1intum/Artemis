package de.tum.cit.aet.artemis.notification.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.notification.domain.CourseNotificationParameter;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationParameterDTO;

/**
 * Repository for the {@link CourseNotificationParameter} entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface CourseNotificationParameterRepository extends ArtemisJpaRepository<CourseNotificationParameter, Long> {

    /**
     * @param notificationIds the IDs from the current user's page of visible notifications
     * @return the parameter rows for these notifications
     */
    @Query("""
            SELECT p.courseNotification.id, p.paramKey, p.paramValue
            FROM CourseNotificationParameter p
            WHERE p.courseNotification.id IN :notificationIds
            """)
    List<CourseNotificationParameterDTO> findParametersByNotificationIds(@Param("notificationIds") List<Long> notificationIds);
}
