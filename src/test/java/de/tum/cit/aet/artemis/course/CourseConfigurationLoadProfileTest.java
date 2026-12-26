package de.tum.cit.aet.artemis.course;

import static de.tum.cit.aet.artemis.core.util.QueryCountAssert.assertThatDb;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseAthenaConfig;
import de.tum.cit.aet.artemis.course.domain.CourseConfiguration;
import de.tum.cit.aet.artemis.course.dto.CourseDropdownDTO;
import de.tum.cit.aet.artemis.course.dto.CourseManagementDTO;
import de.tum.cit.aet.artemis.course.dto.CourseWithIdDTO;
import de.tum.cit.aet.artemis.course.repository.CourseAthenaConfigRepository;
import de.tum.cit.aet.artemis.course.repository.CourseConfigurationRepository;
import de.tum.cit.aet.artemis.course.repository.CourseLinkRepository;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;
import de.tum.cit.aet.artemis.tutorialgroup.test_repository.TutorialGroupsConfigurationTestRepository;

/**
 * Pins what reading a course costs.
 * <p>
 * The Athena configuration and the course configuration hold the key to their course, and the course carries no mapped
 * association to either, so loading a course reads the course row and nothing else. This pins that, because it is easy
 * to lose: a 2000 student benchmark read {@code course_athena_config} a quarter of a million times while the
 * identically annotated course configuration - whose foreign key is set on every course - was read thirty-five times.
 * The mapping was not the cause, which is what this test established; the reads came from queries that fetch it and
 * from code that touches the association. With the key on the configuration there is nothing left to fetch or touch, so
 * the tests below look at the statements themselves rather than at their number: no read of a course, an exam or an
 * exercise may mention either table, and the flows that do need them read each one exactly once.
 */
class CourseConfigurationLoadProfileTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "courseloadprofile";

    // a word boundary, because online_course_configuration is another table that contains the name
    private static final Pattern ATHENA_CONFIG_TABLE = Pattern.compile("\\bcourse_athena_config\\b");

    private static final Pattern COURSE_CONFIGURATION_TABLE = Pattern.compile("\\bcourse_configuration\\b");

    @Autowired
    private CourseTestRepository courseRepository;

    @Autowired
    private CourseLinkRepository courseLinkRepository;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private CourseAthenaConfigRepository courseAthenaConfigRepository;

    @Autowired
    private CourseConfigurationRepository courseConfigurationRepository;

    @Autowired
    private TutorialGroupsConfigurationTestRepository tutorialGroupsConfigurationRepository;

    private long courseId;

    private long examId;

    private long exerciseId;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course.setOnlineCourse(true);
        course.setEnrollmentEnabled(false);
        CourseAthenaConfig athenaConfig = new CourseAthenaConfig();
        athenaConfig.setGradingFeedbackEnabled(true);
        course.setAthenaConfig(athenaConfig);
        CourseConfiguration configuration = new CourseConfiguration();
        configuration.setGradeRelevant(false);
        configuration.setPresentationAssessmentsEnabled(true);
        course.setCourseConfiguration(configuration);
        courseId = courseUtilService.saveWithConfigurations(course).getId();
        tutorialGroupsConfigurationRepository.updateSettings(courseId, "2026-10-01", "2027-02-01", false, false);

        Exam exam = examUtilService.addExamWithExerciseGroup(courseRepository.findByIdElseThrow(courseId), true);
        examId = exam.getId();
        TextExercise examExercise = TextExerciseFactory.generateTextExerciseForExam(exam.getExerciseGroups().getFirst());
        exerciseId = exerciseRepository.save(examExercise).getId();
    }

    @Test
    void readingACourseDoesNotReadItsConfigurations() throws Exception {
        assertThatDb(() -> courseRepository.findByIdElseThrow(courseId)).hasBeenCalledTimes(1);
        assertThat(tablesRead(() -> courseRepository.findByIdElseThrow(courseId))).isEmpty();
    }

    @Test
    void readingAnExamReadsTheExamAndItsCourseOnly() throws Exception {
        // Exam.course is an eager @ManyToOne, so two rows; the course's configurations must stay out of it
        assertThatDb(() -> examRepository.findByIdElseThrow(examId)).hasBeenCalledAtMostTimes(2);
        assertThat(tablesRead(() -> examRepository.findByIdElseThrow(examId))).isEmpty();
    }

    @Test
    void readingAnExamExerciseReadsTheChainAndNothingElse() throws Exception {
        // Exercise.exerciseGroup, ExerciseGroup.exam and Exam.course are all eager @ManyToOne, so the chain is read
        // whatever we do. What must not be added on top is the Athena configuration of either course.
        assertThatDb(() -> exerciseRepository.findByIdElseThrow(exerciseId)).hasBeenCalledAtMostTimes(4);
        assertThat(tablesRead(() -> exerciseRepository.findByIdElseThrow(exerciseId))).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void aStudentReadingTheCourseDoesNotReadItsConfigurations() throws Exception {
        assertThat(tablesRead(() -> request.get("/api/course/courses/" + courseId, HttpStatus.OK, CourseManagementDTO.class))).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void activeCourseListsShareMembershipAndReturnEachCourseOnlyOnce() throws Exception {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        Course memberCourse = courseRepository.findByIdElseThrow(courseId);
        memberCourse.setStartDate(ZonedDateTime.now().minusDays(1));
        memberCourse.setEndDate(ZonedDateTime.now().plusDays(1));
        memberCourse.setCourseIcon("course-icon.png");
        courseRepository.save(memberCourse);
        userUtilService.enrollUserInCourse(student, memberCourse, CourseRole.TEACHING_ASSISTANT);
        Course foreignCourse = courseUtilService.createCourse();

        var dropdown = request.getList("/api/course/courses/for-dropdown", HttpStatus.OK, CourseDropdownDTO.class);
        assertThat(dropdown).extracting(CourseDropdownDTO::id).containsOnlyOnce(courseId).doesNotContain(foreignCourse.getId());
        var entry = dropdown.stream().filter(row -> row.id() == courseId).findFirst().orElseThrow();
        assertThat(entry.title()).isEqualTo(memberCourse.getTitle());
        assertThat(entry.courseIcon()).isEqualTo(memberCourse.getCourseIcon()).endsWith("/icons/course-icon.png");

        var subscriptions = request.getList("/api/course/courses/for-notifications", HttpStatus.OK, CourseWithIdDTO.class);
        assertThat(subscriptions).extracting(CourseWithIdDTO::id).containsExactlyInAnyOrderElementsOf(dropdown.stream().map(CourseDropdownDTO::id).toList());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void activeCourseListsIncludeCoursesWithoutMembershipForAdministrators() throws Exception {
        Course course = courseUtilService.createCourse();
        course.setStartDate(ZonedDateTime.now().minusDays(1));
        course.setEndDate(ZonedDateTime.now().plusDays(1));
        courseRepository.save(course);
        assertThat(request.getList("/api/course/courses/for-dropdown", HttpStatus.OK, CourseDropdownDTO.class)).extracting(CourseDropdownDTO::id).contains(course.getId());
        assertThat(request.getList("/api/course/courses/for-notifications", HttpStatus.OK, CourseWithIdDTO.class)).extracting(CourseWithIdDTO::id).contains(course.getId());
    }

    @Test
    void courseListsLeaveTheDescriptionAndOtherUnusedColumnsInTheDatabase() {
        var userId = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1").getId();
        queryInterceptor.startQueryCount();
        var ids = courseRepository.findActiveForUser(userId, false, ZonedDateTime.now(), CourseWithIdDTO.class);
        assertThat(ids).contains(new CourseWithIdDTO(courseId));
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains("course_icon") || sql.contains("description"));
        var dropdown = courseRepository.findActiveForUser(userId, false, ZonedDateTime.now(), CourseDropdownDTO.class);
        assertThat(dropdown).extracting(CourseDropdownDTO::id).contains(courseId);
        var page = PageRequest.of(0, 10);
        var imports = courseLinkRepository.findByTitleInCoursesWhereInstructorOrEditor("", userId, null, null, null, null, page);
        assertThat(imports.getContent()).anyMatch(course -> course.id() == courseId);
        assertThat(courseLinkRepository.findByTitleRankedForImport("", null, null, null, null, page).getContent()).isNotEmpty();
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains("description"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void theCourseDropdownDoesNotReadTheConfigurationsOfAnyCourse() throws Exception {
        assertThat(tablesRead(() -> request.get("/api/course/courses/for-dropdown", HttpStatus.OK, String.class))).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void anInstructorReadingTheCourseReadsEachConfigurationExactlyOnce() throws Exception {
        List<String> statements = statementsOf(() -> request.get("/api/course/courses/" + courseId + "/for-instructor", HttpStatus.OK, CourseManagementDTO.class));

        assertThat(statements.stream().filter(sql -> ATHENA_CONFIG_TABLE.matcher(sql).find())).as("reads of course_athena_config").hasSize(1);
        assertThat(statements.stream().filter(sql -> COURSE_CONFIGURATION_TABLE.matcher(sql).find())).as("reads of course_configuration").hasSize(1);

        assertThat(statements.stream().filter(sql -> sql.contains("tutorial_groups_configuration"))).hasSize(1);
        assertThat(statements.stream().filter(sql -> sql.contains("online_course_configuration"))).hasSize(1);
        assertThat(statements.stream().filter(sql -> sql.contains("count(distinct") && sql.contains("user_course_role"))).hasSize(1);

        // and what they read reaches the response, which is what the instructor edits
        CourseManagementDTO course = request.get("/api/course/courses/" + courseId + "/for-instructor", HttpStatus.OK, CourseManagementDTO.class);
        assertThat(course.hasTeachingMaterial()).isTrue();
        assertThat(course.athenaGradingFeedbackEnabled()).isTrue();
        assertThat(course.courseConfiguration()).isNotNull();
        assertThat(course.courseConfiguration().gradeRelevant()).isFalse();
        assertThat(course.presentationAssessmentsEnabled()).isTrue();
        assertThat(course.numberOfStudents()).isEqualTo(1);
        assertThat(course.tutorialGroupsConfiguration()).isNotNull();
        assertThat(course.onlineCourseConfiguration()).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void instructorCanDistinguishAnEmptyCourseFromOneWithAnExam() throws Exception {
        Course emptyCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        String url = "/api/course/courses/" + emptyCourse.getId() + "/for-instructor";
        assertThat(request.get(url, HttpStatus.OK, CourseManagementDTO.class).hasTeachingMaterial()).isFalse();
        examUtilService.addExamWithExerciseGroup(emptyCourse, true);
        assertThat(request.get(url, HttpStatus.OK, CourseManagementDTO.class).hasTeachingMaterial()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void studentProjectionStaysScalarForInstructor() throws Exception {
        assertThat(tablesRead(() -> request.get("/api/course/courses/" + courseId, HttpStatus.OK, CourseManagementDTO.class))).isEmpty();
        CourseManagementDTO dto = request.get("/api/course/courses/" + courseId, HttpStatus.OK, CourseManagementDTO.class);
        assertThat(dto.courseConfiguration()).isNull();
        assertThat(dto.onlineCourseConfiguration()).isNull();
        assertThat(dto.tutorialGroupsConfiguration()).isNull();
        assertThat(dto.hasTeachingMaterial()).isNull();
        assertThat(dto.numberOfStudents()).isNull();
        assertThat(dto.presentationAssessmentsEnabled()).isFalse();
        assertThat(dto.athenaGradingFeedbackEnabled()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void tutorProjectionStaysLimitedForInstructor() throws Exception {
        List<String> statements = statementsOf(() -> request.get("/api/course/courses/" + courseId + "/for-tutor", HttpStatus.OK, CourseManagementDTO.class));
        assertThat(statements.stream().filter(sql -> ATHENA_CONFIG_TABLE.matcher(sql).find())).isEmpty();
        assertThat(statements.stream().filter(sql -> COURSE_CONFIGURATION_TABLE.matcher(sql).find())).hasSize(1);
        assertThat(statements.stream().filter(sql -> sql.contains("online_course_configuration"))).isEmpty();
        assertThat(statements.stream().filter(sql -> sql.contains("tutorial_groups_configuration"))).hasSize(1);
        assertThat(statements.stream().filter(sql -> sql.contains("count(distinct") && sql.contains("user_course_role"))).hasSize(1);
        CourseManagementDTO dto = request.get("/api/course/courses/" + courseId + "/for-tutor", HttpStatus.OK, CourseManagementDTO.class);
        assertThat(dto.courseConfiguration()).isNull();
        assertThat(dto.onlineCourseConfiguration()).isNull();
        assertThat(dto.hasTeachingMaterial()).isNull();
        assertThat(dto.numberOfStudents()).isEqualTo(1);
        assertThat(dto.tutorialGroupsConfiguration()).isNotNull();
        assertThat(dto.presentationAssessmentsEnabled()).isTrue();
        assertThat(dto.athenaGradingFeedbackEnabled()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentCannotReadStaffProjectionsOrForeignCourse() throws Exception {
        request.get("/api/course/courses/" + courseId + "/for-tutor", HttpStatus.FORBIDDEN, CourseManagementDTO.class);
        request.get("/api/course/courses/" + courseId + "/for-instructor", HttpStatus.FORBIDDEN, CourseManagementDTO.class);
        long foreignCourseId = courseUtilService.createCourse().getId();
        request.get("/api/course/courses/" + foreignCourseId, HttpStatus.FORBIDDEN, CourseManagementDTO.class);
        request.get("/api/course/courses/" + foreignCourseId + "/for-tutor", HttpStatus.FORBIDDEN, CourseManagementDTO.class);
        request.get("/api/course/courses/" + foreignCourseId + "/for-instructor", HttpStatus.FORBIDDEN, CourseManagementDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorCannotReadInstructorProjection() throws Exception {
        var tutorCourse = request.get("/api/course/courses/" + courseId + "/for-tutor", HttpStatus.OK, CourseManagementDTO.class);
        assertThat(tutorCourse.presentationAssessmentsEnabled()).isTrue();
        assertThat(tutorCourse.courseConfiguration()).isNull();
        assertThat(tutorCourse.numberOfStudents()).isEqualTo(1);
        request.get("/api/course/courses/" + courseId + "/for-instructor", HttpStatus.FORBIDDEN, CourseManagementDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void unconfiguredCourseKeepsOptionalConfigurationsNull() throws Exception {
        long unconfiguredCourseId = courseUtilService.createEnrolledCourse(TEST_PREFIX).getId();
        for (String suffix : List.of("/for-tutor", "/for-instructor")) {
            var dto = request.get("/api/course/courses/" + unconfiguredCourseId + suffix, HttpStatus.OK, CourseManagementDTO.class);
            assertThat(dto.tutorialGroupsConfiguration()).isNull();
            assertThat(dto.onlineCourseConfiguration()).isNull();
        }
    }

    @Test
    void deletingTheCourseDeletesBothConfigurations() {
        Course bare = courseUtilService.createCourse();
        CourseAthenaConfig athenaConfig = new CourseAthenaConfig();
        bare.setAthenaConfig(athenaConfig);
        bare.setCourseConfiguration(new CourseConfiguration());
        long bareId = courseUtilService.saveWithConfigurations(bare).getId();
        assertThat(courseAthenaConfigRepository.findByCourseId(bareId)).isPresent();
        assertThat(courseConfigurationRepository.findByCourseId(bareId)).isPresent();

        // the configurations hold the key to their course, so the database removes them with it
        courseRepository.deleteById(bareId);

        assertThat(courseAthenaConfigRepository.findByCourseId(bareId)).isEmpty();
        assertThat(courseConfigurationRepository.findByCourseId(bareId)).isEmpty();
    }

    @Test
    void aConfigurationWithoutACourseCannotBeWritten() {
        assertThatThrownBy(() -> courseAthenaConfigRepository.saveAndFlush(new CourseAthenaConfig())).as("an Athena configuration without a course").isNotNull();
        assertThatThrownBy(() -> courseConfigurationRepository.saveAndFlush(new CourseConfiguration())).as("a course configuration without a course").isNotNull();
    }

    @Test
    void bulkAttachingConfigurationsCostsOneQuery() throws Exception {
        Course second = courseUtilService.createCourse();
        second.setCourseConfiguration(new CourseConfiguration());
        second = courseUtilService.saveWithConfigurations(second);
        List<Course> courses = List.of(courseRepository.findByIdElseThrow(courseId), courseRepository.findByIdElseThrow(second.getId()));

        assertThatDb(() -> {
            courseConfigurationRepository.attachTo(courses);
            return courses;
        }).hasBeenCalledTimes(1);

        assertThat(courses).allSatisfy(course -> assertThat(course.getCourseConfiguration()).isNotNull());
    }

    /**
     * Runs a call and returns the configuration tables it read.
     *
     * @param call the call to run
     * @return the names of the configuration tables mentioned by the statements the call executed; empty if it read neither
     */
    private List<String> tablesRead(ThrowingCall call) throws Exception {
        List<String> statements = statementsOf(call);
        return List.of("course_athena_config", "course_configuration", "tutorial_groups_configuration", "online_course_configuration").stream()
                .filter(table -> statements.stream().anyMatch(sql -> Pattern.compile("\\b" + table + "\\b").matcher(sql).find())).toList();
    }

    private List<String> statementsOf(ThrowingCall call) throws Exception {
        queryInterceptor.startQueryCount();
        call.run();
        return queryInterceptor.getStatements();
    }

    @FunctionalInterface
    private interface ThrowingCall {

        void run() throws Exception;
    }
}
