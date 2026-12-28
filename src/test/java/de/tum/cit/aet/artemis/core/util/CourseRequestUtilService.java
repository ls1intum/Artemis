package de.tum.cit.aet.artemis.core.util;

import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_TEST;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.stereotype.Service;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseCreateDTO;
import de.tum.cit.aet.artemis.course.dto.CourseManagementDTO;
import de.tum.cit.aet.artemis.course.dto.CourseUpdateDTO;

/** Builds the multipart requests that create and update a course. */
@Lazy
@Service
@Profile(SPRING_PROFILE_TEST)
public class CourseRequestUtilService {

    @Autowired
    private JsonMapper objectMapper;

    public MockMultipartHttpServletRequestBuilder buildCreateCourse(@NonNull Course course) throws JacksonException {
        return buildCreateCourse(course, null);
    }

    public MockMultipartHttpServletRequestBuilder buildCreateCourse(@NonNull Course course, String fileContent) throws JacksonException {
        CourseCreateDTO dto = toCourseCreateDTO(course);
        var coursePart = new MockMultipartFile("course", "", MediaType.APPLICATION_JSON_VALUE, objectMapper.writeValueAsString(dto).getBytes());
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.POST, "/api/admin/courses").file(coursePart);
        if (fileContent != null) {
            var filePart = new MockMultipartFile("file", "placeholderName.png", MediaType.IMAGE_PNG_VALUE, pngImage(fileContent));
            builder.file(filePart);
        }
        return builder.contentType(MediaType.MULTIPART_FORM_DATA_VALUE);
    }

    /**
     * Converts a Course entity to a CourseCreateDTO for use in API tests.
     *
     * @param course the course entity to convert
     * @return the corresponding CourseCreateDTO
     */
    public static CourseCreateDTO toCourseCreateDTO(@NonNull Course course) {
        return new CourseCreateDTO(course.getTitle(), course.getShortName(), course.getDescription(), course.getSemester(), course.getStartDate(), course.getEndDate(),
                course.getEnrollmentStartDate(), course.getEnrollmentEndDate(), course.getUnenrollmentEndDate(), course.isTestCourse(), course.isOnlineCourse(),
                course.getLanguage(), course.getDefaultProgrammingLanguage(), course.getMaxComplaints(), course.getMaxTeamComplaints(), course.getMaxComplaintTimeDays(),
                course.getMaxRequestMoreFeedbackTimeDays(), course.getMaxComplaintTextLimit(), course.getMaxComplaintResponseTextLimit(), course.getColor(),
                course.isEnrollmentEnabled(), course.getEnrollmentConfirmationMessage(), course.isUnenrollmentEnabled(), course.getLearningPathsEnabled(),
                course.getPresentationAssessmentsEnabled(), course.getPresentationScore(), course.getMaxPoints(), course.getAccuracyOfScores(), course.getTimeZone(),
                course.getCourseInformationSharingConfiguration(), course.isGradeRelevant(), course.getAutoOrchestratorEnabled(), course.getDebounceWindowSecondsOverride(),
                course.getMaxDailyOrchestrationOverride(), course.getCourseConfiguration() == null ? null : course.getCourseConfiguration().getStudentWelcomeContext());
    }

    public MockMultipartHttpServletRequestBuilder buildUpdateCourse(long id, @NonNull Course course) throws JacksonException {
        return buildUpdateCourse(id, course, null);
    }

    public MockMultipartHttpServletRequestBuilder buildUpdateCourse(long id, @NonNull Course course, String fileContent) throws JacksonException {
        var coursePart = new MockMultipartFile("course", "", MediaType.APPLICATION_JSON_VALUE, objectMapper.writeValueAsString(toCourseUpdateDTO(course)).getBytes());
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/course/courses/" + id).file(coursePart);
        if (fileContent != null) {
            var filePart = new MockMultipartFile("file", "placeholderName.png", MediaType.IMAGE_PNG_VALUE, pngImage(fileContent));
            builder.file(filePart);
        }
        return builder.contentType(MediaType.MULTIPART_FORM_DATA_VALUE);
    }

    public static CourseUpdateDTO toCourseUpdateDTO(@NonNull Course course) {
        return toCourseUpdateDTO(course, null);
    }

    /**
     * The update DTO leaves out null and empty values, but a client can send them.
     *
     * @param mapper the mapper of the server
     * @return a mapper that writes every value of the update DTO
     */
    public static JsonMapper withEmptyValues(JsonMapper mapper) {
        var always = JsonInclude.Value.construct(JsonInclude.Include.ALWAYS, JsonInclude.Include.ALWAYS);
        return mapper.rebuild().withConfigOverride(CourseUpdateDTO.class, override -> override.setInclude(always)).build();
    }

    /**
     * Converts a Course entity to a CourseUpdateDTO that also changes the welcome text for students.
     *
     * @param course                the course entity to convert
     * @param studentWelcomeContext the welcome text, or null to leave it unchanged
     * @return the corresponding CourseUpdateDTO
     */
    public static CourseUpdateDTO toCourseUpdateDTO(@NonNull Course course, String studentWelcomeContext) {
        return new CourseUpdateDTO(course.getId(), course.getTitle(), course.getShortName(), course.getDescription(), course.getSemester(), course.getStartDate(),
                course.getEndDate(), course.getEnrollmentStartDate(), course.getEnrollmentEndDate(), course.getUnenrollmentEndDate(), course.isTestCourse(),
                course.isOnlineCourse(), course.getLanguage(), course.getDefaultProgrammingLanguage(), course.getMaxComplaints(), course.getMaxTeamComplaints(),
                course.getMaxComplaintTimeDays(), course.getMaxRequestMoreFeedbackTimeDays(), course.getMaxComplaintTextLimit(), course.getMaxComplaintResponseTextLimit(),
                course.getColor(), course.getCourseIcon(), course.isEnrollmentEnabled(), course.getEnrollmentConfirmationMessage(), course.isUnenrollmentEnabled(),
                course.getCourseInformationSharingMessagingCodeOfConduct(), course.getLearningPathsEnabled(), course.getPresentationAssessmentsEnabled(),
                course.getPresentationScore(), course.getMaxPoints(), course.getAccuracyOfScores(), course.getTimeZone(), course.getCourseInformationSharingConfiguration(),
                course.isOnboardingDone(), course.isGradeRelevant(), course.isDataRetentionHold(), course.getAutoOrchestratorEnabled(), course.getDebounceWindowSecondsOverride(),
                course.getMaxDailyOrchestrationOverride(), studentWelcomeContext, null);
    }

    /**
     * Builds the request that the settings form sends: it repeats the values of the loaded course.
     *
     * @param course      the course as the server returned it
     * @param description the changed description
     * @return the corresponding CourseUpdateDTO
     */
    public static CourseUpdateDTO toCourseUpdateDTO(@NonNull CourseManagementDTO course, String description) {
        var configuration = course.courseConfiguration();
        return new CourseUpdateDTO(course.id(), course.title(), course.shortName(), description, course.semester(), course.startDate(), course.endDate(),
                course.enrollmentStartDate(), course.enrollmentEndDate(), course.unenrollmentEndDate(), course.testCourse(), course.onlineCourse(), course.language(),
                course.defaultProgrammingLanguage(), course.maxComplaints(), course.maxTeamComplaints(), course.maxComplaintTimeDays(), course.maxRequestMoreFeedbackTimeDays(),
                course.maxComplaintTextLimit(), course.maxComplaintResponseTextLimit(), course.color(), course.courseIcon(), course.enrollmentEnabled(),
                course.enrollmentConfirmationMessage(), course.unenrollmentEnabled(), course.courseInformationSharingMessagingCodeOfConduct(), course.learningPathsEnabled(),
                course.presentationAssessmentsEnabled(), course.presentationScore(), course.maxPoints(), course.accuracyOfScores(), course.timeZone(),
                course.courseInformationSharingConfiguration(), course.onboardingDone(), configuration == null ? null : configuration.gradeRelevant(),
                configuration == null ? null : configuration.dataRetentionHold(), configuration != null && configuration.autoOrchestratorEnabled(),
                configuration == null ? null : configuration.debounceWindowSecondsOverride(), configuration == null ? null : configuration.maxDailyOrchestrationOverride(), null,
                null);
    }

    /**
     * The server only stores a course icon whose content starts like a PNG image, so the marker follows a PNG signature.
     *
     * @param marker the content that tells icons apart
     * @return bytes the server accepts as a PNG image
     */
    public static byte[] pngImage(String marker) {
        byte[] signature = { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n' };
        byte[] content = marker.getBytes(StandardCharsets.UTF_8);
        byte[] image = Arrays.copyOf(signature, signature.length + content.length);
        System.arraycopy(content, 0, image, signature.length, content.length);
        return image;
    }
}
