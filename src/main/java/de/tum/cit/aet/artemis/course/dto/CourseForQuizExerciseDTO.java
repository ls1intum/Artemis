package de.tum.cit.aet.artemis.course.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseCourseDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
// TODO: we should reduce the amount of information here, not all fields are needed for the quiz exercise
public record CourseForQuizExerciseDTO(Long id, String title, String description, String shortName, ZonedDateTime startDate, ZonedDateTime endDate,
        ZonedDateTime enrollmentStartDate, ZonedDateTime enrollmentEndDate, ZonedDateTime unenrollmentEndDate, String semester, boolean testCourse, Language language,
        ProgrammingLanguage defaultProgrammingLanguage, Boolean onlineCourse, CourseInformationSharingConfiguration courseInformationSharingConfiguration, Integer maxComplaints,
        Integer maxTeamComplaints, int maxComplaintTimeDays, int maxRequestMoreFeedbackTimeDays, int maxComplaintTextLimit, int maxComplaintResponseTextLimit,
        boolean complaintsEnabled, boolean requestMoreFeedbackEnabled, Integer accuracyOfScores, Integer presentationScore, @Nullable Boolean athenaGradingFeedbackEnabled,
        @Nullable Boolean athenaFormativeFeedbackEnabled) {

    /** Used by the queries, which select the columns of the course. */
    public CourseForQuizExerciseDTO(Long id, String title, String description, String shortName, ZonedDateTime startDate, ZonedDateTime endDate, ZonedDateTime enrollmentStartDate,
            ZonedDateTime enrollmentEndDate, ZonedDateTime unenrollmentEndDate, String semester, boolean testCourse, Language language,
            ProgrammingLanguage defaultProgrammingLanguage, Boolean onlineCourse, CourseInformationSharingConfiguration courseInformationSharingConfiguration,
            Integer maxComplaints, Integer maxTeamComplaints, int maxComplaintTimeDays, int maxRequestMoreFeedbackTimeDays, int maxComplaintTextLimit,
            int maxComplaintResponseTextLimit, Integer accuracyOfScores, Integer presentationScore) {
        this(id, title, description, shortName, startDate, endDate, enrollmentStartDate, enrollmentEndDate, unenrollmentEndDate, semester, testCourse, language,
                defaultProgrammingLanguage, onlineCourse, courseInformationSharingConfiguration, maxComplaints, maxTeamComplaints, maxComplaintTimeDays,
                maxRequestMoreFeedbackTimeDays, maxComplaintTextLimit, maxComplaintResponseTextLimit, maxComplaintTimeDays > 0, maxRequestMoreFeedbackTimeDays > 0,
                accuracyOfScores, presentationScore, null, null);
    }

    /**
     * Used by queries for a response that does not report the Athena settings.
     */
    public CourseForQuizExerciseDTO(Long id, String title, String description, String shortName, ZonedDateTime startDate, ZonedDateTime endDate, ZonedDateTime enrollmentStartDate,
            ZonedDateTime enrollmentEndDate, ZonedDateTime unenrollmentEndDate, String semester, boolean testCourse, Language language,
            ProgrammingLanguage defaultProgrammingLanguage, boolean onlineCourse, CourseInformationSharingConfiguration courseInformationSharingConfiguration,
            Integer maxComplaints, Integer maxTeamComplaints, int maxComplaintTimeDays, int maxRequestMoreFeedbackTimeDays, int maxComplaintTextLimit,
            int maxComplaintResponseTextLimit, Integer accuracyOfScores, Integer presentationScore) {
        this(id, title, description, shortName, startDate, endDate, enrollmentStartDate, enrollmentEndDate, unenrollmentEndDate, semester, testCourse, language,
                defaultProgrammingLanguage, onlineCourse, courseInformationSharingConfiguration, maxComplaints, maxTeamComplaints, maxComplaintTimeDays,
                maxRequestMoreFeedbackTimeDays, maxComplaintTextLimit, maxComplaintResponseTextLimit, maxComplaintTimeDays > 0, maxRequestMoreFeedbackTimeDays > 0,
                accuracyOfScores, presentationScore, null, null);
    }

    /**
     * Create a CourseForQuizExerciseDTO from a Course, for a response that does not report the Athena settings
     *
     * @param course the course to convert
     * @return the converted CourseForQuizExerciseDTO
     */
    public static CourseForQuizExerciseDTO of(final Course course) {
        return of(course, null);
    }

    /**
     * Create a CourseForQuizExerciseDTO from a Course
     *
     * @param course       the course to convert
     * @param athenaConfig the Athena settings of the course, or null if the response does not report them
     * @return the converted CourseForQuizExerciseDTO
     */
    public static CourseForQuizExerciseDTO of(final Course course, @Nullable CourseAthenaConfigDTO athenaConfig) {
        if (course == null) {
            return null;
        }
        return new CourseForQuizExerciseDTO(course.getId(), course.getTitle(), course.getDescription(), course.getShortName(), course.getStartDate(), course.getEndDate(),
                course.getEnrollmentStartDate(), course.getEnrollmentEndDate(), course.getUnenrollmentEndDate(), course.getSemester(), course.isTestCourse(), course.getLanguage(),
                course.getDefaultProgrammingLanguage(), course.isOnlineCourse(), course.getCourseInformationSharingConfiguration(), course.getMaxComplaints(),
                course.getMaxTeamComplaints(), course.getMaxComplaintTimeDays(), course.getMaxRequestMoreFeedbackTimeDays(), course.getMaxComplaintTextLimit(),
                course.getMaxComplaintResponseTextLimit(), course.getComplaintsEnabled(), course.getRequestMoreFeedbackEnabled(), course.getAccuracyOfScores(),
                course.getPresentationScore(), athenaConfig == null ? null : athenaConfig.gradingFeedbackEnabled(),
                athenaConfig == null ? null : athenaConfig.formativeFeedbackEnabled());
    }

    /**
     * Create a CourseForQuizExerciseDTO from a course that was read with an exercise.
     *
     * @param course the course, with its Athena settings if the response reports them
     * @return the converted CourseForQuizExerciseDTO
     */
    public static @Nullable CourseForQuizExerciseDTO of(@Nullable ExerciseCourseDTO course) {
        if (course == null) {
            return null;
        }
        return new CourseForQuizExerciseDTO(course.id(), course.title(), course.description(), course.shortName(), course.startDate(), course.endDate(),
                course.enrollmentStartDate(), course.enrollmentEndDate(), course.unenrollmentEndDate(), course.semester(), course.testCourse(), course.language(),
                course.defaultProgrammingLanguage(), course.onlineCourse(), course.courseInformationSharingConfiguration(), course.maxComplaints(), course.maxTeamComplaints(),
                course.maxComplaintTimeDays(), course.maxRequestMoreFeedbackTimeDays(), course.maxComplaintTextLimit(), course.maxComplaintResponseTextLimit(),
                course.complaintsEnabled(), course.requestMoreFeedbackEnabled(), course.accuracyOfScores(), course.presentationScore(), course.athenaGradingFeedbackEnabled(),
                course.athenaFormativeFeedbackEnabled());
    }
}
