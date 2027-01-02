package de.tum.cit.aet.artemis.notification.domain.course_notifications;

import java.time.ZonedDateTime;
import java.util.Map;

import de.tum.cit.aet.artemis.notification.annotations.CourseNotificationType;
import de.tum.cit.aet.artemis.notification.dto.payload.TutorialGroupSessionReactivatedPayloadDTO;
import de.tum.cit.aet.artemis.notification.util.CourseNotificationPayloads;

/**
 * Notification that tells the students of a tutorial group that one or more of its cancelled sessions take place after all.
 */
@CourseNotificationType(31)
public class TutorialGroupSessionReactivatedNotification extends CourseNotification {

    private final TutorialGroupSessionReactivatedPayloadDTO payload;

    /**
     * Default constructor used when creating the notification.
     */
    public TutorialGroupSessionReactivatedNotification(Long courseId, String courseTitle, String courseImageUrl, String groupTitle, Long groupId, String sessionDates) {
        super(null, courseId, courseTitle, courseImageUrl, ZonedDateTime.now());
        this.payload = new TutorialGroupSessionReactivatedPayloadDTO(groupTitle, groupId, sessionDates);
    }

    /**
     * Constructor used when loading the existing notification from the database.
     */
    public TutorialGroupSessionReactivatedNotification(Long notificationId, Long courseId, ZonedDateTime creationDate, Map<String, String> parameters) {
        super(notificationId, courseId, creationDate, parameters);
        this.payload = CourseNotificationPayloads.parse(parameters, TutorialGroupSessionReactivatedPayloadDTO.class);
    }

    @Override
    protected CourseNotificationDeliveryPolicy getDeliveryPolicy() {
        return CourseNotificationDeliveryPolicy.GENERAL;
    }

    @Override
    public String getRelativeWebAppUrl() {
        return "/courses/" + courseId + "/tutorial-groups/" + payload.groupId();
    }

    @Override
    public TutorialGroupSessionReactivatedPayloadDTO payload() {
        return payload;
    }
}
