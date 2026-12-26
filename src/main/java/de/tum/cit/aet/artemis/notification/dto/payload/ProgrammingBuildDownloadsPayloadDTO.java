package de.tum.cit.aet.artemis.notification.dto.payload;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The payload of the programming build downloads notification.
 *
 * @param exerciseId          the exercise whose template or solution build downloaded dependencies
 * @param exerciseTitle       the title of that exercise
 * @param dockerImage         the Docker image the build ran in
 * @param downloadedMegabytes the amount the build container received over the network, in megabytes
 * @param downloadKinds       the kinds of dependencies that were downloaded, as the names of the download kinds separated by commas, absent if the build agent could not
 *                                classify the download
 * @param downloadDetails     the downloaded dependencies as the instructor knows them, for example the Gradle version and the first libraries, or the amount if the build
 *                                agent could not classify the download
 * @param examId              the exam the exercise belongs to, absent for a course exercise
 * @param exerciseGroupId     the exam exercise group, when the exercise belongs to an exam
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ProgrammingBuildDownloadsPayloadDTO(Long exerciseId, String exerciseTitle, String dockerImage, String downloadedMegabytes, String downloadKinds,
        String downloadDetails, Long examId, Long exerciseGroupId) implements CourseNotificationPayloadDTO {
}
