package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.util.ServedFileUrl;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The course context the exercise views read off {@code exercise.course}.
 * <p>
 * The exercise pages themselves only evaluate a handful of these: the id the client derives its access rights and every
 * management link from, the title it renders, the score precision the header and the result components round with, the
 * complaint and feedback-request settings the complaint forms gate on, the two Athena switches the assessment dashboard
 * reads, and the communication configuration the exercise pages use to decide whether to offer a channel.
 * <p>
 * The remaining components exist because {@code GET exercises/{exerciseId}} is also reachable with a SCORPIO tool token
 * from a client that cannot be audited in this tree. That route used to hand out the {@code Course} entity, so every
 * scalar the entity serialized is repeated here, the same superset {@link de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseCourseDTO}
 * already keeps for the SCORPIO latest-result route. The set was read off the entity rather than off a fixture dump,
 * because {@code NON_EMPTY} hides every property a fixture leaves at its default. What the entity serialized here and
 * this record deliberately does not carry is only:
 * <ul>
 * <li>the associations - {@code exercises}, {@code lectures}, {@code exams}, {@code competencies},
 * {@code prerequisites}, {@code learningPaths}, {@code tutorialGroups}, {@code tutorialGroupsConfiguration},
 * {@code organizations}, {@code exerciseVariantGroups}, {@code onlineCourseConfiguration} and
 * {@code courseConfiguration}. None of them is initialized by an exercise fetch graph, so the entity dropped them here
 * as well; re-emitting one would cost a select per response or re-enter the exercise cycle.</li>
 * <li>the numbers of members per role and the settings of the {@code CourseConfiguration}, such as {@code gradeRelevant}.
 * No exercise page reads them, so they are not worth a query here.</li>
 * </ul>
 * The two Athena switches come from the {@code CourseAthenaConfig}, which only the endpoints read whose page shows them.
 *
 * @param id                                             the id of the course
 * @param title                                          the title of the course
 * @param description                                    the description of the course
 * @param shortName                                      the short name of the course
 * @param startDate                                      the start date of the course
 * @param endDate                                        the end date of the course
 * @param enrollmentStartDate                            the date enrollment opens
 * @param enrollmentEndDate                              the date enrollment closes
 * @param unenrollmentEndDate                            the date unenrollment closes
 * @param semester                                       the semester the course runs in
 * @param testCourse                                     whether the course is a test course
 * @param language                                       the language of the course
 * @param defaultProgrammingLanguage                     the programming language new programming exercises default to
 * @param onlineCourse                                   whether the course is an online (LTI) course
 * @param accuracyOfScores                               the number of decimal places scores are rounded to
 * @param maxComplaints                                  the number of complaints a student may file per course
 * @param maxTeamComplaints                              the number of complaints a team may file per course
 * @param maxComplaintTimeDays                           the number of days a complaint may be filed after the result
 * @param maxComplaintTextLimit                          the character limit of a complaint text
 * @param maxComplaintResponseTextLimit                  the character limit of a complaint response text
 * @param complaintsEnabled                              whether complaints are enabled in the course
 * @param requestMoreFeedbackEnabled                     whether more-feedback requests are enabled in the course
 * @param maxRequestMoreFeedbackTimeDays                 the number of days a more-feedback request may be filed after the result
 * @param presentationScore                              the number of presentations counted towards the course score
 * @param maxPoints                                      the maximum number of points reachable in the course
 * @param timeZone                                       the time zone dates are displayed in
 * @param color                                          the colour the course is rendered in
 * @param courseIcon                                     the icon of the course
 * @param enrollmentEnabled                              whether students may enroll themselves
 * @param enrollmentConfirmationMessage                  the message shown on enrollment
 * @param unenrollmentEnabled                            whether students may unenroll themselves
 * @param onboardingDone                                 whether the course onboarding was completed
 * @param learningPathsEnabled                           whether learning paths are enabled in the course
 * @param courseArchivePath                              the path of the course archive
 * @param athenaGradingFeedbackEnabled                   whether Athena grading feedback is enabled in the course, null if the endpoint does not report it
 * @param athenaFormativeFeedbackEnabled                 whether Athena formative feedback is enabled in the course, null if the endpoint does not report it
 * @param courseInformationSharingConfiguration          the communication and messaging configuration of the course
 * @param courseInformationSharingMessagingCodeOfConduct the code of conduct shown before messaging
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseCourseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, @Nullable String title, @Nullable String description, @Nullable String shortName,
        @Nullable ZonedDateTime startDate, @Nullable ZonedDateTime endDate, @Nullable ZonedDateTime enrollmentStartDate, @Nullable ZonedDateTime enrollmentEndDate,
        @Nullable ZonedDateTime unenrollmentEndDate, @Nullable String semester, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean testCourse,
        @Nullable Language language, @Nullable ProgrammingLanguage defaultProgrammingLanguage, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean onlineCourse,
        @Nullable Integer accuracyOfScores, @Nullable Integer maxComplaints, @Nullable Integer maxTeamComplaints,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int maxComplaintTimeDays, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int maxComplaintTextLimit,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int maxComplaintResponseTextLimit, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean complaintsEnabled,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean requestMoreFeedbackEnabled,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int maxRequestMoreFeedbackTimeDays, @Nullable Integer presentationScore, @Nullable Integer maxPoints,
        @Nullable String timeZone, @Nullable String color, @Nullable String courseIcon, @Nullable Boolean enrollmentEnabled, @Nullable String enrollmentConfirmationMessage,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean unenrollmentEnabled, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean onboardingDone,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean learningPathsEnabled, @Nullable String courseArchivePath, @Nullable Boolean athenaGradingFeedbackEnabled,
        @Nullable Boolean athenaFormativeFeedbackEnabled, @Nullable CourseInformationSharingConfiguration courseInformationSharingConfiguration,
        @Nullable String courseInformationSharingMessagingCodeOfConduct) {

    /** Maps the columns of a query. The Athena settings are added with {@link #withAthenaConfig} where a response reports them. */
    public ExerciseCourseDTO(long id, String title, String description, String shortName, ZonedDateTime startDate, ZonedDateTime endDate, ZonedDateTime enrollmentStartDate,
            ZonedDateTime enrollmentEndDate, ZonedDateTime unenrollmentEndDate, String semester, boolean testCourse, Language language,
            ProgrammingLanguage defaultProgrammingLanguage, Boolean onlineCourse, Integer accuracyOfScores, Integer maxComplaints, Integer maxTeamComplaints,
            int maxComplaintTimeDays, int maxComplaintTextLimit, int maxComplaintResponseTextLimit, int maxRequestMoreFeedbackTimeDays, Integer presentationScore,
            Integer maxPoints, String timeZone, String color, String storedCourseIcon, Boolean enrollmentEnabled, String enrollmentConfirmationMessage, boolean unenrollmentEnabled,
            boolean onboardingDone, boolean learningPathsEnabled, String courseArchivePath, CourseInformationSharingConfiguration courseInformationSharingConfiguration,
            String courseInformationSharingMessagingCodeOfConduct) {
        this(id, title, description, shortName, startDate, endDate, enrollmentStartDate, enrollmentEndDate, unenrollmentEndDate, semester, testCourse, language,
                defaultProgrammingLanguage, Boolean.TRUE.equals(onlineCourse), accuracyOfScores, maxComplaints, maxTeamComplaints, maxComplaintTimeDays, maxComplaintTextLimit,
                maxComplaintResponseTextLimit, maxComplaintTimeDays > 0, maxRequestMoreFeedbackTimeDays > 0, maxRequestMoreFeedbackTimeDays, presentationScore, maxPoints, timeZone,
                color, ServedFileUrl.courseIcon(id, storedCourseIcon), enrollmentEnabled, enrollmentConfirmationMessage, unenrollmentEnabled, onboardingDone, learningPathsEnabled,
                courseArchivePath, null, null, courseInformationSharingConfiguration, courseInformationSharingMessagingCodeOfConduct);
    }

    /**
     * Adds the Athena settings of the course for a response that reports them.
     *
     * @param athenaConfig the Athena settings of the course
     * @return the same course context with the settings
     */
    public ExerciseCourseDTO withAthenaConfig(CourseAthenaConfigDTO athenaConfig) {
        return new ExerciseCourseDTO(id, title, description, shortName, startDate, endDate, enrollmentStartDate, enrollmentEndDate, unenrollmentEndDate, semester, testCourse,
                language, defaultProgrammingLanguage, onlineCourse, accuracyOfScores, maxComplaints, maxTeamComplaints, maxComplaintTimeDays, maxComplaintTextLimit,
                maxComplaintResponseTextLimit, complaintsEnabled, requestMoreFeedbackEnabled, maxRequestMoreFeedbackTimeDays, presentationScore, maxPoints, timeZone, color,
                courseIcon, enrollmentEnabled, enrollmentConfirmationMessage, unenrollmentEnabled, onboardingDone, learningPathsEnabled, courseArchivePath,
                athenaConfig.gradingFeedbackEnabled(), athenaConfig.formativeFeedbackEnabled(), courseInformationSharingConfiguration,
                courseInformationSharingMessagingCodeOfConduct);
    }

    /**
     * Maps a course to the context the exercise views need, without touching any of its associations.
     *
     * @param course       the course, may be {@code null} for an exercise whose course is not loaded
     * @param athenaConfig the Athena settings of the course, or {@code null} if the response does not report them
     * @return the course context, or {@code null} when no course was given
     */
    public static @Nullable ExerciseCourseDTO of(@Nullable Course course, @Nullable CourseAthenaConfigDTO athenaConfig) {
        if (course == null) {
            return null;
        }
        return new ExerciseCourseDTO(course.getId(), course.getTitle(), course.getDescription(), course.getShortName(), course.getStartDate(), course.getEndDate(),
                course.getEnrollmentStartDate(), course.getEnrollmentEndDate(), course.getUnenrollmentEndDate(), course.getSemester(), course.isTestCourse(), course.getLanguage(),
                course.getDefaultProgrammingLanguage(), course.isOnlineCourse(), course.getAccuracyOfScores(), course.getMaxComplaints(), course.getMaxTeamComplaints(),
                course.getMaxComplaintTimeDays(), course.getMaxComplaintTextLimit(), course.getMaxComplaintResponseTextLimit(), course.getComplaintsEnabled(),
                course.getRequestMoreFeedbackEnabled(), course.getMaxRequestMoreFeedbackTimeDays(), course.getPresentationScore(), course.getMaxPoints(), course.getTimeZone(),
                course.getColor(), course.getCourseIcon(), course.isEnrollmentEnabled(), course.getEnrollmentConfirmationMessage(), course.isUnenrollmentEnabled(),
                course.isOnboardingDone(), course.getLearningPathsEnabled(), course.getCourseArchivePath(), athenaConfig == null ? null : athenaConfig.gradingFeedbackEnabled(),
                athenaConfig == null ? null : athenaConfig.formativeFeedbackEnabled(), course.getCourseInformationSharingConfiguration(),
                course.getCourseInformationSharingMessagingCodeOfConduct());
    }
}
