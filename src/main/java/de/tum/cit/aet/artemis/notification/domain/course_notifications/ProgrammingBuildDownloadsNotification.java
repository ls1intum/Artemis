package de.tum.cit.aet.artemis.notification.domain.course_notifications;

import java.time.ZonedDateTime;
import java.util.Map;

import de.tum.cit.aet.artemis.notification.annotations.CourseNotificationType;
import de.tum.cit.aet.artemis.notification.dto.payload.ProgrammingBuildDownloadsPayloadDTO;
import de.tum.cit.aet.artemis.notification.util.CourseNotificationPayloads;

/**
 * Notification that tells editors and instructors that the build of a programming exercise downloads data that its Docker image does not contain. Every student build
 * repeats the download, which slows the builds down and can fill the build queue.
 */
@CourseNotificationType(29)
public class ProgrammingBuildDownloadsNotification extends CourseNotification {

    private final ProgrammingBuildDownloadsPayloadDTO payload;

    /**
     * Default constructor used when creating a new build downloads notification.
     */
    public ProgrammingBuildDownloadsNotification(Long courseId, String courseTitle, String courseImageUrl, Long exerciseId, String exerciseTitle, String dockerImage,
            String downloadedMegabytes, String downloadKinds, String downloadDetails, Long examId, Long exerciseGroupId) {
        super(null, courseId, courseTitle, courseImageUrl, ZonedDateTime.now());
        this.payload = new ProgrammingBuildDownloadsPayloadDTO(exerciseId, exerciseTitle, dockerImage, downloadedMegabytes, downloadKinds, downloadDetails, examId,
                exerciseGroupId);
    }

    /**
     * Constructor used when loading the existing notification from the database.
     */
    public ProgrammingBuildDownloadsNotification(Long notificationId, Long courseId, ZonedDateTime creationDate, Map<String, String> parameters) {
        super(notificationId, courseId, creationDate, parameters);
        this.payload = CourseNotificationPayloads.parse(parameters, ProgrammingBuildDownloadsPayloadDTO.class);
    }

    @Override
    protected CourseNotificationDeliveryPolicy getDeliveryPolicy() {
        return CourseNotificationDeliveryPolicy.EXERCISE;
    }

    @Override
    public String getRelativeWebAppUrl() {
        if (payload.examId() != null && payload.exerciseGroupId() != null) {
            return "/course-management/" + courseId + "/exams/" + payload.examId() + "/exercise-groups/" + payload.exerciseGroupId() + "/programming-exercises/"
                    + payload.exerciseId();
        }
        return "/course-management/" + courseId + "/programming-exercises/" + payload.exerciseId();
    }

    @Override
    public ProgrammingBuildDownloadsPayloadDTO payload() {
        return payload;
    }
}
