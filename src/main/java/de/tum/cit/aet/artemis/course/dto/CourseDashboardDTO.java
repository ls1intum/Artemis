package de.tum.cit.aet.artemis.course.dto;

import java.time.ZonedDateTime;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyResponseDTO;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.util.ServedFileUrl;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.exam.dto.ExamDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;

/** DTO-safe course graph returned by the single- and multi-course dashboard endpoints. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseDashboardDTO(long id, String title, String shortName, @Nullable String description, @Nullable String semester, @Nullable ZonedDateTime startDate,
        @Nullable ZonedDateTime endDate, boolean testCourse, @Nullable Language language, @Nullable ProgrammingLanguage defaultProgrammingLanguage, @Nullable String timeZone,
        @Nullable String color, @Nullable String courseIcon, @Nullable Boolean enrollmentEnabled, boolean unenrollmentEnabled, @Nullable ZonedDateTime enrollmentStartDate,
        @Nullable ZonedDateTime enrollmentEndDate, @Nullable ZonedDateTime unenrollmentEndDate, @Nullable String enrollmentConfirmationMessage, boolean onlineCourse,
        @Nullable CourseInformationSharingConfiguration courseInformationSharingConfiguration, @Nullable String courseInformationSharingMessagingCodeOfConduct,
        @Nullable Integer maxComplaints, @Nullable Integer maxTeamComplaints, int maxComplaintTimeDays, int maxRequestMoreFeedbackTimeDays, int maxComplaintTextLimit,
        int maxComplaintResponseTextLimit, @Nullable Integer presentationScore, @Nullable Integer maxPoints, @Nullable Integer accuracyOfScores, boolean complaintsEnabled,
        boolean requestMoreFeedbackEnabled, boolean learningPathsEnabled, Set<CourseDashboardExerciseDTO> exercises, Set<LectureForCourseManagementDTO> lectures,
        Set<ExamDTO> exams, Set<CourseCompetencyResponseDTO> competencies, Set<CoursePrerequisiteDTO> prerequisites) {

    /** Creates the course without its exercises from the columns that CourseRepository.findDashboardCourses selects, in that order. */
    public CourseDashboardDTO(long id, String title, String shortName, @Nullable String description, @Nullable String semester, @Nullable ZonedDateTime startDate,
            @Nullable ZonedDateTime endDate, boolean testCourse, @Nullable Language language, @Nullable ProgrammingLanguage defaultProgrammingLanguage, @Nullable String timeZone,
            @Nullable String color, @Nullable String courseIcon, @Nullable Boolean enrollmentEnabled, boolean unenrollmentEnabled, @Nullable ZonedDateTime enrollmentStartDate,
            @Nullable ZonedDateTime enrollmentEndDate, @Nullable ZonedDateTime unenrollmentEndDate, @Nullable String enrollmentConfirmationMessage, @Nullable Boolean onlineCourse,
            @Nullable CourseInformationSharingConfiguration courseInformationSharingConfiguration, @Nullable String courseInformationSharingMessagingCodeOfConduct,
            @Nullable Integer maxComplaints, @Nullable Integer maxTeamComplaints, int maxComplaintTimeDays, int maxRequestMoreFeedbackTimeDays, int maxComplaintTextLimit,
            int maxComplaintResponseTextLimit, @Nullable Integer presentationScore, @Nullable Integer maxPoints, @Nullable Integer accuracyOfScores, boolean learningPathsEnabled) {
        this(id, title, shortName, description, semester, startDate, endDate, testCourse, language, defaultProgrammingLanguage, timeZone, color,
                ServedFileUrl.courseIcon(id, courseIcon), enrollmentEnabled, unenrollmentEnabled, enrollmentStartDate, enrollmentEndDate, unenrollmentEndDate,
                enrollmentConfirmationMessage, Boolean.TRUE.equals(onlineCourse), courseInformationSharingConfiguration, courseInformationSharingMessagingCodeOfConduct,
                maxComplaints, maxTeamComplaints, maxComplaintTimeDays, maxRequestMoreFeedbackTimeDays, maxComplaintTextLimit, maxComplaintResponseTextLimit, presentationScore,
                maxPoints, accuracyOfScores, maxComplaintTimeDays > 0, maxRequestMoreFeedbackTimeDays > 0, learningPathsEnabled, Set.of(), Set.of(), Set.of(), Set.of(), Set.of());
    }

    /**
     * @param visibleExercises the exercises after all student visibility filters were applied
     * @return the same course with the exercises
     */
    public CourseDashboardDTO withExercises(Set<CourseDashboardExerciseDTO> visibleExercises) {
        return new CourseDashboardDTO(id, title, shortName, description, semester, startDate, endDate, testCourse, language, defaultProgrammingLanguage, timeZone, color,
                courseIcon, enrollmentEnabled, unenrollmentEnabled, enrollmentStartDate, enrollmentEndDate, unenrollmentEndDate, enrollmentConfirmationMessage, onlineCourse,
                courseInformationSharingConfiguration, courseInformationSharingMessagingCodeOfConduct, maxComplaints, maxTeamComplaints, maxComplaintTimeDays,
                maxRequestMoreFeedbackTimeDays, maxComplaintTextLimit, maxComplaintResponseTextLimit, presentationScore, maxPoints, accuracyOfScores, complaintsEnabled,
                requestMoreFeedbackEnabled, learningPathsEnabled, visibleExercises, lectures, exams, competencies, prerequisites);
    }
}
