package de.tum.cit.aet.artemis.notification.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_SCHEDULING;

import java.time.ZonedDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.notification.repository.CourseNotificationRepository;

@Lazy
@Service
@Profile(PROFILE_SCHEDULING)
public class CourseNotificationCleanupService {

    private static final Logger log = LoggerFactory.getLogger(CourseNotificationCleanupService.class);

    private final CourseNotificationRepository courseNotificationRepository;

    public CourseNotificationCleanupService(CourseNotificationRepository courseNotificationRepository) {
        this.courseNotificationRepository = courseNotificationRepository;
    }

    /**
     * Cleans up all notifications that are past their deletion date.
     */
    @Scheduled(cron = "0 0 0 * * *")
    public void cleanupCourseNotifications() {
        int deletedNotifications = courseNotificationRepository.deleteAllByDeletionDateBefore(ZonedDateTime.now());
        if (deletedNotifications > 0) {
            log.info("Deleted {} course notifications", deletedNotifications);
        }
    }
}
