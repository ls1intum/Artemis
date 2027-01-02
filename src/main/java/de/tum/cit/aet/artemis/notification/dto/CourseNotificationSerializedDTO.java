package de.tum.cit.aet.artemis.notification.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationStatusType;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.CourseNotificationCategory;
import de.tum.cit.aet.artemis.notification.dto.payload.CourseNotificationPayloadDTO;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseNotificationSerializedDTO(String notificationType, long notificationId, long courseId, String creationDate, CourseNotificationCategory category,
        @Nullable String courseTitle, @Nullable String courseIconUrl, @Nullable CourseNotificationPayloadDTO payload, UserCourseNotificationStatusType status) {

    /**
     * This record is the body of a push notification, so its shape is a contract with released Android and iOS
     * versions, and {@code PushNotificationDataDTO} carries the version that has to be raised to change it.
     *
     * @param courseNotificationDTO the notification being pushed
     */
    public CourseNotificationSerializedDTO(CourseNotificationDTO courseNotificationDTO) {
        this(courseNotificationDTO.notificationType(), courseNotificationDTO.notificationId(), courseNotificationDTO.courseId(), courseNotificationDTO.creationDate().toString(),
                courseNotificationDTO.category(), courseNotificationDTO.courseTitle(), courseNotificationDTO.courseIconUrl(), courseNotificationDTO.payload(),
                courseNotificationDTO.status());
    }
}
