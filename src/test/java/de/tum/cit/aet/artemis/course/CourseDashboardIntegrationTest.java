package de.tum.cit.aet.artemis.course;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.util.CourseFactory;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.course.dto.CourseDashboardDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForDashboardDTO;
import de.tum.cit.aet.artemis.course.dto.CoursesForDashboardDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

/** Which courses the consolidated dashboard shows to whom, and that it shows the stored values of a course. */
class CourseDashboardIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "coursedashboard";

    @Autowired
    private UserUtilService userUtilService;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 0, 0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void userWithSeveralRolesSeesACourseOnceAndNoCourseOfOthers() throws Exception {
        Course future = saveCourse(1, 5);
        Course futureAsStudent = saveCourse(1, 5);
        Course active = saveCourse(-1, 5);
        Course ended = saveCourse(-5, -1);
        Course foreign = saveCourse(-1, 5);
        var user = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        for (Course course : List.of(future, active, ended)) {
            userUtilService.enrollUserInCourse(user, course, CourseRole.STUDENT);
            userUtilService.enrollUserInCourse(user, course, CourseRole.TEACHING_ASSISTANT);
        }
        userUtilService.enrollUserInCourse(user, futureAsStudent, CourseRole.STUDENT);

        assertThat(dashboardCourses()).extracting(CourseDashboardDTO::id).contains(future.getId(), active.getId()).doesNotHaveDuplicates().doesNotContain(futureAsStudent.getId(),
                ended.getId(), foreign.getId());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void administratorSeesEveryCourseThatHasNotEnded() throws Exception {
        Course future = saveCourse(1, 5);
        Course active = saveCourse(-1, 5);
        Course ended = saveCourse(-5, -1);

        assertThat(dashboardCourses()).extracting(CourseDashboardDTO::id).doesNotHaveDuplicates().contains(future.getId(), active.getId()).doesNotContain(ended.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void courseCarriesItsStoredValues() throws Exception {
        ZonedDateTime now = ZonedDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        Course course = CourseFactory.generateCourse(null, now.minusDays(1), now.plusDays(9), new HashSet<>());
        course.setTitle("Title");
        course.setDescription("Description");
        course.setSemester("WS26/27");
        course.setTestCourse(true);
        course.setLanguage(Language.GERMAN);
        course.setDefaultProgrammingLanguage(ProgrammingLanguage.KOTLIN);
        course.setTimeZone("Europe/Berlin");
        course.setColor("#123456");
        course.setCourseIcon("course/icons/1/icon.png");
        course.setEnrollmentEnabled(true);
        course.setUnenrollmentEnabled(true);
        course.setEnrollmentStartDate(now.minusDays(2));
        course.setEnrollmentEndDate(now.plusDays(2));
        course.setUnenrollmentEndDate(now.plusDays(3));
        course.setEnrollmentConfirmationMessage("Confirmation");
        course.setOnlineCourse(true);
        course.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_ONLY);
        course.setCourseInformationSharingMessagingCodeOfConduct("Conduct");
        course.setMaxComplaints(11);
        course.setMaxTeamComplaints(12);
        course.setMaxComplaintTimeDays(13);
        course.setMaxRequestMoreFeedbackTimeDays(0);
        course.setMaxComplaintTextLimit(1500);
        course.setMaxComplaintResponseTextLimit(1600);
        course.setPresentationScore(17);
        course.setMaxPoints(180);
        course.setAccuracyOfScores(2);
        course.setLearningPathsEnabled(true);
        course = courseRepository.save(course);
        userUtilService.enrollPrefixedUsersInCourse(course, TEST_PREFIX);

        long courseId = course.getId();
        CourseDashboardDTO response = dashboardCourses().stream().filter(candidate -> candidate.id() == courseId).findFirst().orElseThrow();

        assertThat(response).usingRecursiveComparison().withEqualsForType(ZonedDateTime::isEqual, ZonedDateTime.class)
                .ignoringFields("courseIcon", "complaintsEnabled", "requestMoreFeedbackEnabled", "exercises", "lectures", "exams", "competencies", "prerequisites")
                .isEqualTo(course);
        assertThat(response.courseIcon()).isEqualTo(course.getCourseIcon()).isNotEmpty();
        assertThat(response.complaintsEnabled()).isTrue();
        assertThat(response.requestMoreFeedbackEnabled()).isFalse();
    }

    private Course saveCourse(int startInDays, int endInDays) {
        ZonedDateTime now = ZonedDateTime.now();
        return courseRepository.save(CourseFactory.generateCourse(null, now.plusDays(startInDays), now.plusDays(endInDays), new HashSet<>()));
    }

    private List<CourseDashboardDTO> dashboardCourses() throws Exception {
        return request.get("/api/course/courses/for-dashboard", HttpStatus.OK, CoursesForDashboardDTO.class).courses().stream().map(CourseForDashboardDTO::course).toList();
    }
}
