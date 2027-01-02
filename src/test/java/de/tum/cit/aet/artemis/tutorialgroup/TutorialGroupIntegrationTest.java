package de.tum.cit.aet.artemis.tutorialgroup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipant;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.domain.conversation.OneToOneChat;
import de.tum.cit.aet.artemis.communication.test_repository.OneToOneChatTestRepository;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.domain.UserCourseRole;
import de.tum.cit.aet.artemis.core.dto.StudentDTO;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroup;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupRegistration;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupRegistrationType;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupSchedule;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupSession;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupSessionStatus;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupsConfiguration;
import de.tum.cit.aet.artemis.tutorialgroup.dto.CreateOrUpdateTutorialGroupRequestDTO;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupDetailDataDTO;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupExportDataDTO;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupImportDataDTO;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupScheduleDTO;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupSessionDTO;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupStudentDTO;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupStudentImportDataDTO;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupSummaryDTO;
import de.tum.cit.aet.artemis.tutorialgroup.util.TutorialGroupImportErrors;

class TutorialGroupIntegrationTest extends AbstractTutorialGroupIntegrationTest {

    private static final String TEST_PREFIX = "tutorialgroup";

    private User firstCourseTutor1;

    private User firstCourseTutor2;

    private User firstCourseStudent1;

    private User firstCourseStudent2;

    private User firstCourseStudent3;

    private User firstCourseStudent4;

    private TutorialGroup firstCourseTutorialGroup1;

    private Channel firstCourseChannel1;

    private List<TutorialGroupSession> firstCourseTutorialGroupSessions1;

    private TutorialGroup firstCourseTutorialGroup2;

    private TutorialGroupSession firstCourseTutorialGroupTwoSession;

    @Autowired
    private OneToOneChatTestRepository oneToOneChatRepository;

    @Autowired
    private UserCourseRoleTestRepository userCourseRoleRepository;

    @Autowired
    private TokenProvider tokenProvider;

    @BeforeEach
    @Override
    void setupTestScenario() {
        super.setupTestScenario();

        UsersInCourseOne usersInCourseOne = createAndSaveUsersInCourseOneData();
        firstCourseTutor1 = usersInCourseOne.tutor1();
        firstCourseTutor2 = usersInCourseOne.tutor2();
        firstCourseStudent1 = usersInCourseOne.student1();
        firstCourseStudent2 = usersInCourseOne.student2();
        firstCourseStudent3 = usersInCourseOne.student3();
        firstCourseStudent4 = usersInCourseOne.student4();

        TutorialGroupOneInCourseOneData tutorialGroupOneInCourseOneData = createAndSaveTutorialGroupOneInCourseOneData(firstCourseTutor1, firstCourseStudent1);
        firstCourseTutorialGroup1 = tutorialGroupOneInCourseOneData.group();
        firstCourseChannel1 = tutorialGroupOneInCourseOneData.channel();
        firstCourseTutorialGroupSessions1 = tutorialGroupOneInCourseOneData.sessions();

        TutorialGroupTwoInCourseOneData tutorialGroupTwoInCourseOneData = createAndSaveTutorialGroupTwoInCourseOneData(firstCourseTutor2, firstCourseStudent2);
        firstCourseTutorialGroup2 = tutorialGroupTwoInCourseOneData.group();
        firstCourseTutorialGroupTwoSession = tutorialGroupTwoInCourseOneData.session();

        createAndSaveUsersInCourseTwoData();
    }

    @Override
    String getTestPrefix() {
        return TEST_PREFIX;
    }

    @Test
    @WithMockUser(username = FIRST_COURSE_STUDENT1_LOGIN, roles = "USER")
    void getTitle_asUser_shouldReturnTitle() throws Exception {
        var tutorialGroupTitle = request.get("/api/tutorialgroup/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/title", HttpStatus.OK, String.class);
        assertThat(tutorialGroupTitle).isEqualTo(firstCourseTutorialGroup1.getTitle());
    }

    @Test
    @WithMockUser(username = SECOND_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
    void getTitle_asUserWithoutRoleInTheCourse_shouldReturnForbidden() throws Exception {
        request.get("/api/tutorialgroup/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/title", HttpStatus.FORBIDDEN, String.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "registered-students", "unregistered-students?loginOrName=student&pageIndex=0&pageSize=10" })
    void getStudentLists_afterCourseRoleGrantAndRevocation_shouldUseCurrentRoleWithSameToken(String endpoint) throws Exception {
        var course = courseRepository.findByIdElseThrow(exampleCourseId);
        userCourseRoleRepository.save(new UserCourseRole(firstCourseTutor1, course, CourseRole.STUDENT));
        userCourseRoleRepository.deleteByUser_IdAndCourse_IdAndRole(firstCourseTutor1.getId(), exampleCourseId, CourseRole.TEACHING_ASSISTANT);
        var authentication = new UsernamePasswordAuthenticationToken(firstCourseTutor1.getLogin(), "", List.of(new SimpleGrantedAuthority("ROLE_USER")));
        String token = tokenProvider.createToken(authentication, false);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        String path = "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/" + endpoint;

        request.get(path, HttpStatus.FORBIDDEN, String.class, headers);

        userCourseRoleRepository.save(new UserCourseRole(firstCourseTutor1, course, CourseRole.TEACHING_ASSISTANT));
        var students = request.get(path, HttpStatus.OK, String.class, headers);
        assertThat(students).contains(endpoint.startsWith("registered") ? FIRST_COURSE_STUDENT1_LOGIN : FIRST_COURSE_STUDENT2_LOGIN);

        userCourseRoleRepository.deleteByUser_IdAndCourse_IdAndRole(firstCourseTutor1.getId(), exampleCourseId, CourseRole.TEACHING_ASSISTANT);
        request.get(path, HttpStatus.FORBIDDEN, String.class, headers);
    }

    @Test
    @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
    void getUniqueLanguageValues_TwoUniqueValues_ShouldReturnBoth() throws Exception {
        var languageValues = request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/language-values", HttpStatus.OK, String.class);
        assertThat(languageValues).containsExactlyInAnyOrder(Language.ENGLISH.name(), Language.GERMAN.name());
    }

    @Test
    @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
    void getUniqueLanguageValues_asTutor_shouldReturnForbidden() throws Exception {
        request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/language-values", HttpStatus.FORBIDDEN, String.class);
    }

    @Nested
    class GetTutorialGroupsTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void registrationCountGrowsWithoutAdditionalOverviewQueries() throws Exception {
            String url = "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/for-instructor";
            queryInterceptor.startQueryCount();
            var before = request.getList(url, HttpStatus.OK, TutorialGroupSummaryDTO.class);
            long initialQueries = queryInterceptor.getQueryCount();
            Long groupId = firstCourseTutorialGroup1.getId();
            int initialCount = before.stream().filter(group -> group.id().equals(groupId)).findFirst().orElseThrow().numberOfRegisteredUsers();

            int additionalStudents = 16;
            for (int i = 0; i < additionalStudents; i++) {
                User student = userUtilService.createAndSaveUser(TEST_PREFIX + "overviewstudent" + i);
                tutorialGroupRegistrationTestRepository
                        .save(new TutorialGroupRegistration(student, firstCourseTutorialGroup1, TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION));
            }

            queryInterceptor.startQueryCount();
            var after = request.getList(url, HttpStatus.OK, TutorialGroupSummaryDTO.class);
            assertThat(queryInterceptor.getQueryCount()).as("queries for the same groups with more registrations").isPositive().isLessThanOrEqualTo(initialQueries);
            assertThat(after.stream().filter(group -> group.id().equals(groupId)).findFirst().orElseThrow().numberOfRegisteredUsers()).isEqualTo(initialCount + additionalStudents);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void getTutorialGroupsForCourse_afterTutorDemotion_shouldHidePrivateInformation() throws Exception {
            var course = courseRepository.findByIdElseThrow(exampleCourseId);
            userCourseRoleRepository.save(new UserCourseRole(firstCourseTutor1, course, CourseRole.STUDENT));
            userCourseRoleRepository.deleteByUser_IdAndCourse_IdAndRole(firstCourseTutor1.getId(), exampleCourseId, CourseRole.TEACHING_ASSISTANT);
            request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/for-tutor", HttpStatus.FORBIDDEN, TutorialGroupSummaryDTO.class);

            var tutorialGroups = request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", HttpStatus.OK, TutorialGroupSummaryDTO.class);

            assertThat(tutorialGroups).hasSize(2);
            for (var tutorialGroup : tutorialGroups) {
                verifyPrivateInformationIsHidden(tutorialGroup);
                assertThat(tutorialGroup.isUserTutor()).isFalse();
            }
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_STUDENT1_LOGIN, roles = "USER")
        void getTutorialGroupsForCourse_asStudent_shouldHidePrivateInformation() throws Exception {
            var tutorialGroupsOfCourse = request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", HttpStatus.OK, TutorialGroupSummaryDTO.class);
            assertThat(tutorialGroupsOfCourse.stream().map(TutorialGroupSummaryDTO::id).collect(Collectors.toSet())).contains(firstCourseTutorialGroup1.getId(),
                    firstCourseTutorialGroup2.getId());
            for (TutorialGroupSummaryDTO tutorialGroup : tutorialGroupsOfCourse) {
                verifyPrivateInformationIsHidden(tutorialGroup);
            }
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_STUDENT1_LOGIN, roles = "USER")
        void getTutorialGroupsForCourse_asStudent_shouldReportCapacityReachedWithoutRegistrationCount() throws Exception {
            // group one has one registration, so capping its capacity at one makes it full
            firstCourseTutorialGroup1.setCapacity(1);
            tutorialGroupTestRepository.save(firstCourseTutorialGroup1);

            var tutorialGroupsOfCourse = request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", HttpStatus.OK, TutorialGroupSummaryDTO.class);

            var fullGroup = tutorialGroupsOfCourse.stream().filter(group -> group.id().equals(firstCourseTutorialGroup1.getId())).findFirst().orElseThrow();
            // The student never sees the exact count, but still learns the group is full through capacityReached.
            assertThat(fullGroup.numberOfRegisteredUsers()).isNull();
            assertThat(fullGroup.capacityReached()).isTrue();

            var openGroup = tutorialGroupsOfCourse.stream().filter(group -> group.id().equals(firstCourseTutorialGroup2.getId())).findFirst().orElseThrow();
            assertThat(openGroup.numberOfRegisteredUsers()).isNull();
            assertThat(openGroup.capacityReached()).isFalse();
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void getTutorialGroupsForCourse_asEditor_shouldHidePrivateInformationExceptTutorNameAndRegistrationCount() throws Exception {
            var tutorialGroupsOfCourse = request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/for-tutor", HttpStatus.OK,
                    TutorialGroupSummaryDTO.class);
            assertThat(tutorialGroupsOfCourse.stream().map(TutorialGroupSummaryDTO::id).collect(Collectors.toSet())).contains(firstCourseTutorialGroup1.getId(),
                    firstCourseTutorialGroup2.getId());
            for (var tutorialGroup : tutorialGroupsOfCourse) {
                verifyOnlyTutorNameAndRegistrationCountAreShown(tutorialGroup);
            }
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void getTutorialGroupsForCourse_asTutorOfOneGroup_shouldShowPrivateInformationForOwnGroupAndOverviewForOthers() throws Exception {
            var tutorialGroupsOfCourse = request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/for-tutor", HttpStatus.OK,
                    TutorialGroupSummaryDTO.class);
            assertThat(tutorialGroupsOfCourse.stream().map(TutorialGroupSummaryDTO::id).collect(Collectors.toSet())).contains(firstCourseTutorialGroup1.getId(),
                    firstCourseTutorialGroup2.getId());
            var groupWhereTutor = tutorialGroupsOfCourse.stream().filter(tutorialGroup -> tutorialGroup.id().equals(firstCourseTutorialGroup1.getId())).findFirst().orElseThrow();
            verifyPrivateInformationIsShown(groupWhereTutor);

            var groupWhereNotTutor = tutorialGroupsOfCourse.stream().filter(tutorialGroup -> tutorialGroup.id().equals(firstCourseTutorialGroup2.getId())).findFirst()
                    .orElseThrow();
            verifyOnlyTutorNameAndRegistrationCountAreShown(groupWhereNotTutor);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void getTutorialGroupsForCourse_asInstructorOfCourse_shouldShowPrivateInformation() throws Exception {
            var tutorialGroupsOfCourse = request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/for-instructor", HttpStatus.OK,
                    TutorialGroupSummaryDTO.class);
            assertThat(tutorialGroupsOfCourse).hasSize(2);
            assertThat(tutorialGroupsOfCourse.stream().map(TutorialGroupSummaryDTO::id).collect(Collectors.toSet())).contains(firstCourseTutorialGroup1.getId(),
                    firstCourseTutorialGroup2.getId());
            var group1 = tutorialGroupsOfCourse.stream().filter(tutorialGroup -> tutorialGroup.id().equals(firstCourseTutorialGroup1.getId())).findFirst().orElseThrow();
            verifyPrivateInformationIsShown(group1);
            var group2 = tutorialGroupsOfCourse.stream().filter(tutorialGroup -> tutorialGroup.id().equals(firstCourseTutorialGroup2.getId())).findFirst().orElseThrow();
            verifyPrivateInformationIsShown(group2);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void baseProjectionStaysPrivateForInstructor() throws Exception {
            var groups = request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", HttpStatus.OK, TutorialGroupSummaryDTO.class);
            assertThat(groups).hasSize(2);
            groups.forEach(group -> {
                verifyPrivateInformationIsHidden(group);
                assertThat(group.isUserTutor()).isFalse();
            });
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_STUDENT1_LOGIN, roles = "USER")
        void studentCannotReadStaffProjections() throws Exception {
            request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/for-tutor", HttpStatus.FORBIDDEN, TutorialGroupSummaryDTO.class);
            request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/for-instructor", HttpStatus.FORBIDDEN, TutorialGroupSummaryDTO.class);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void tutorCannotReadInstructorProjection() throws Exception {
            request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/for-instructor", HttpStatus.FORBIDDEN, TutorialGroupSummaryDTO.class);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void baseProjectionStaysPrivateForAssignedTutor() throws Exception {
            var groups = request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", HttpStatus.OK, TutorialGroupSummaryDTO.class);
            assertThat(groups).hasSize(2);
            groups.forEach(this::verifyPrivateInformationIsHidden);
            // the course overview lists the groups a tutor teaches as their own groups, so the flag about the requesting user stays
            assertThat(groups).filteredOn(group -> Boolean.TRUE.equals(group.isUserTutor())).extracting(TutorialGroupSummaryDTO::id)
                    .containsExactly(firstCourseTutorialGroup1.getId());
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void tutorProjectionDoesNotGiveInstructorPrivateInformationForUnassignedGroups() throws Exception {
            var groups = request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/for-tutor", HttpStatus.OK, TutorialGroupSummaryDTO.class);
            assertThat(groups).hasSize(2);
            groups.forEach(this::verifyOnlyTutorNameAndRegistrationCountAreShown);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void foreignCourseInstructorCannotReadAnyProjection() throws Exception {
            for (String suffix : List.of("", "/for-tutor", "/for-instructor")) {
                request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups" + suffix, HttpStatus.FORBIDDEN, TutorialGroupSummaryDTO.class);
            }
        }

        private void verifyPrivateInformationIsHidden(TutorialGroupSummaryDTO tutorialGroup) {
            assertThat(tutorialGroup).isNotNull();
            assertThat(tutorialGroup.tutorialGroupSessions()).isNull();
            assertThat(tutorialGroup.numberOfRegisteredUsers()).isNull();
            assertThat(tutorialGroup.teachingAssistantName()).isNull();
            assertThat(tutorialGroup.teachingAssistantId()).isNull();
            assertThat(tutorialGroup.teachingAssistantImageUrl()).isNull();
            assertThat(tutorialGroup.courseTitle()).isNull();
        }

        private void verifyOnlyTutorNameAndRegistrationCountAreShown(TutorialGroupSummaryDTO tutorialGroup) {
            assertThat(tutorialGroup).isNotNull();
            assertThat(tutorialGroup.teachingAssistantName()).isNotBlank();
            assertThat(tutorialGroup.numberOfRegisteredUsers()).isNotNull();
            assertThat(tutorialGroup.numberOfRegisteredUsers()).isPositive();
            assertThat(tutorialGroup.tutorialGroupSessions()).isNull();
            assertThat(tutorialGroup.teachingAssistantId()).isNull();
            assertThat(tutorialGroup.teachingAssistantImageUrl()).isNull();
            assertThat(tutorialGroup.courseTitle()).isNull();
        }

        private void verifyPrivateInformationIsShown(TutorialGroupSummaryDTO tutorialGroup) {
            assertThat(tutorialGroup.tutorialGroupSessions()).isNull();
            assertThat(tutorialGroup.numberOfRegisteredUsers()).isNotNull();
            assertThat(tutorialGroup.numberOfRegisteredUsers()).isPositive();
            assertThat(tutorialGroup.teachingAssistantName()).isNotBlank();
            assertThat(tutorialGroup.teachingAssistantId()).isNotNull();
            assertThat(tutorialGroup.courseTitle()).isNotBlank();
        }
    }

    @Nested
    class GetTutorialGroupTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_STUDENT1_LOGIN, roles = "USER")
        void shouldReturnForbiddenIfCourseDoesNotExist() throws Exception {
            String nonExistentCourseId = "-1";
            String url = "/api/tutorialgroup/courses/" + nonExistentCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId();
            request.get(url, HttpStatus.FORBIDDEN, String.class);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void shouldReturnForbiddenIfUserNotInCourse() throws Exception {
            String url = "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId();
            request.get(url, HttpStatus.FORBIDDEN, String.class);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_STUDENT1_LOGIN, roles = "USER")
        void shouldReturnInternalServerErrorIfCourseHasNoTimezone() throws Exception {
            Course course = courseRepository.findById(exampleCourseId).orElseThrow();
            course.setTimeZone(null);
            courseRepository.save(course);
            String url = "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId();
            request.get(url, HttpStatus.INTERNAL_SERVER_ERROR, String.class);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_STUDENT1_LOGIN, roles = "USER")
        void shouldReturnNotFoundIfTutorialGroupDoesNotExist() throws Exception {
            String nonExistentTutorialGroupId = "-1";
            String url = "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + nonExistentTutorialGroupId;
            request.get(url, HttpStatus.NOT_FOUND, String.class);
        }

        /**
         * The list and the detail page used to compute the average attendance differently (the last three sessions rounded to a whole number versus every session), so the same
         * group showed two different percentages. Both endpoints must now report the same definition: the last three sessions that took place and were not cancelled.
         */
        @Test
        @WithMockUser(username = FIRST_COURSE_STUDENT1_LOGIN, roles = "USER")
        void listAndDetailReportTheSameAverageAttendance() throws Exception {
            // sessions by start: cancelled, relocated, changed time, changed date, attendance session, individual session in September
            int[] attendances = { 1, 2, 4, 6, 10 };
            for (int i = 0; i < attendances.length; i++) {
                var session = tutorialGroupSessionRepository.findById(firstCourseTutorialGroupSessions1.get(i).getId()).orElseThrow();
                session.setAttendanceCount(attendances[i]);
                tutorialGroupSessionRepository.saveAndFlush(session);
            }
            // the capacity is 10 and the last three sessions that took place and were not cancelled had 4, 6 and 10 attendees
            double expectedAverage = (4 + 6 + 10) / 3.0;
            int expectedPercentage = 67;

            var listed = request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", HttpStatus.OK, TutorialGroupSummaryDTO.class).stream()
                    .filter(group -> group.id().equals(firstCourseTutorialGroup1.getId())).findFirst().orElseThrow();
            var detailed = request.get("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(), HttpStatus.OK,
                    TutorialGroupDetailDataDTO.class);

            assertThat(listed.averageAttendance()).isCloseTo(expectedAverage, within(1e-9));
            assertThat(listed.attendancePercentage()).isEqualTo(expectedPercentage);
            assertThat(detailed.averageAttendance()).isCloseTo(expectedAverage, within(1e-9));
            assertThat(detailed.attendancePercentage()).isEqualTo(expectedPercentage);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_STUDENT1_LOGIN, roles = "USER")
        void shouldReturnCorrectGroupWithCorrectSessions() throws Exception {
            TutorialGroupSession cancelledSession = firstCourseTutorialGroupSessions1.getFirst();
            TutorialGroupSession relocatedSession = firstCourseTutorialGroupSessions1.get(1);
            TutorialGroupSession changedTimeSession = firstCourseTutorialGroupSessions1.get(2);
            TutorialGroupSession changedDateSession = firstCourseTutorialGroupSessions1.get(3);
            TutorialGroupSession attendanceCountSession = firstCourseTutorialGroupSessions1.get(4);
            TutorialGroupSession individualSession = firstCourseTutorialGroupSessions1.get(5);

            String url = "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId();
            TutorialGroupDetailDataDTO groupDTO = request.get(url, HttpStatus.OK, TutorialGroupDetailDataDTO.class);
            assertThat(groupDTO.id()).isEqualTo(firstCourseTutorialGroup1.getId());
            assertThat(groupDTO.title()).isEqualTo(firstCourseTutorialGroup1.getTitle());
            assertThat(groupDTO.language()).isEqualTo(firstCourseTutorialGroup1.getLanguage());
            assertThat(groupDTO.isOnline()).isEqualTo(firstCourseTutorialGroup1.getIsOnline());
            assertThat(groupDTO.tutorName()).isEqualTo(firstCourseTutor1.getName());
            assertThat(groupDTO.tutorLogin()).isEqualTo(firstCourseTutor1.getLogin());
            assertThat(groupDTO.capacity()).isEqualTo(firstCourseTutorialGroup1.getCapacity());
            assertThat(groupDTO.campus()).isEqualTo(firstCourseTutorialGroup1.getCampus());
            assertThat(groupDTO.groupChannelId()).isEqualTo(firstCourseChannel1.getId());

            List<TutorialGroupSessionDTO> sessionDTOs = groupDTO.sessions();
            assertThat(sessionDTOs).hasSize(6);
            TutorialGroupSessionDTO firstSessionDTO = sessionDTOs.getFirst();
            assertGroupDTOHasCorrectFields(firstSessionDTO, cancelledSession);
            assertGroupDTOHasCorrectFlags(firstSessionDTO, true, false, false, false);

            TutorialGroupSessionDTO secondSessionDTO = sessionDTOs.get(1);
            assertGroupDTOHasCorrectFields(secondSessionDTO, relocatedSession);
            assertGroupDTOHasCorrectFlags(secondSessionDTO, false, true, false, false);

            TutorialGroupSessionDTO thirdSessionDTO = sessionDTOs.get(2);
            assertGroupDTOHasCorrectFields(thirdSessionDTO, changedTimeSession);
            assertGroupDTOHasCorrectFlags(thirdSessionDTO, false, false, true, false);

            TutorialGroupSessionDTO fourthSessionDTO = sessionDTOs.get(3);
            assertGroupDTOHasCorrectFields(fourthSessionDTO, changedDateSession);
            assertGroupDTOHasCorrectFlags(fourthSessionDTO, false, false, false, true);

            TutorialGroupSessionDTO fifthSessionDTO = sessionDTOs.get(4);
            assertGroupDTOHasCorrectFields(fifthSessionDTO, attendanceCountSession);
            assertGroupDTOHasCorrectFlags(fifthSessionDTO, false, false, false, false);

            TutorialGroupSessionDTO sixthSessionDTO = sessionDTOs.get(5);
            assertGroupDTOHasCorrectFields(sixthSessionDTO, individualSession);
            assertGroupDTOHasCorrectFlags(sixthSessionDTO, false, false, true, false);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_STUDENT1_LOGIN, roles = "USER")
        void shouldReturnResponseWithoutTutorChatIdIfNoChatExists() throws Exception {
            TutorialGroup group = buildTutorialGroupWithoutSchedule("firstcoursetutor1");
            tutorialGroupTestRepository.save(group);
            TutorialGroupSchedule schedule = buildExampleSchedule(FIRST_AUGUST_MONDAY_00_00.toLocalDate(), SECOND_AUGUST_MONDAY_00_00.toLocalDate());
            schedule.setTutorialGroup(group);
            tutorialGroupScheduleTestRepository.save(schedule);

            String url = "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + group.getId();
            TutorialGroupDetailDataDTO response = request.get(url, HttpStatus.OK, TutorialGroupDetailDataDTO.class);
            assertThat(response.tutorChatId()).isNull();
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_STUDENT1_LOGIN, roles = "USER")
        void shouldReturnResponseWithTutorChatIdIfChatExists() throws Exception {
            TutorialGroup group = buildTutorialGroupWithoutSchedule("firstcoursetutor1");
            tutorialGroupTestRepository.save(group);
            TutorialGroupSchedule schedule = buildExampleSchedule(FIRST_AUGUST_MONDAY_00_00.toLocalDate(), SECOND_AUGUST_MONDAY_00_00.toLocalDate());
            schedule.setTutorialGroup(group);
            tutorialGroupScheduleTestRepository.save(schedule);

            Course course = courseRepository.findById(exampleCourseId).orElseThrow();
            var oneToOneChat = new OneToOneChat();
            oneToOneChat.setCourse(course);
            oneToOneChat.setCreator(firstCourseStudent1);
            oneToOneChatRepository.save(oneToOneChat);

            ConversationParticipant participationOfUserA = ConversationParticipant.createWithDefaultValues(firstCourseStudent1, oneToOneChat);
            ConversationParticipant participationOfUserB = ConversationParticipant.createWithDefaultValues(firstCourseTutor1, oneToOneChat);
            conversationParticipantRepository.saveAll(List.of(participationOfUserA, participationOfUserB));

            String url = "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + group.getId();
            TutorialGroupDetailDataDTO response = request.get(url, HttpStatus.OK, TutorialGroupDetailDataDTO.class);
            assertThat(response.tutorChatId()).isEqualTo(oneToOneChat.getId());
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_STUDENT1_LOGIN, roles = "USER")
        void shouldReturnOldestTutorChatIdIfThePairHasDuplicateChats() throws Exception {
            TutorialGroup group = buildTutorialGroupWithoutSchedule("firstcoursetutor1");
            tutorialGroupTestRepository.save(group);

            Course course = courseRepository.findById(exampleCourseId).orElseThrow();
            Long oldestChatId = null;
            for (int duplicate = 0; duplicate < 2; duplicate++) {
                var oneToOneChat = new OneToOneChat();
                oneToOneChat.setCourse(course);
                oneToOneChat.setCreator(firstCourseStudent1);
                oneToOneChatRepository.save(oneToOneChat);
                conversationParticipantRepository.saveAll(List.of(ConversationParticipant.createWithDefaultValues(firstCourseStudent1, oneToOneChat),
                        ConversationParticipant.createWithDefaultValues(firstCourseTutor1, oneToOneChat)));
                oldestChatId = oldestChatId == null ? oneToOneChat.getId() : oldestChatId;
            }

            String url = "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + group.getId();
            TutorialGroupDetailDataDTO response = request.get(url, HttpStatus.OK, TutorialGroupDetailDataDTO.class);
            assertThat(response.tutorChatId()).isEqualTo(oldestChatId);
        }
    }

    @Nested
    class GetTutorialGroupScheduleTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void getTutorialGroupSchedule_withSchedule_shouldReturnSchedule() throws Exception {
            var response = request.get("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/schedule", HttpStatus.OK,
                    TutorialGroupScheduleDTO.class);

            assertThat(response.firstSessionStart()).isEqualTo(FIRST_AUGUST_MONDAY_13_00);
            assertThat(response.firstSessionEnd()).isEqualTo(FIRST_AUGUST_MONDAY_14_00);
            assertThat(response.repetitionFrequency()).isEqualTo(1);
            assertThat(response.tutorialPeriodEnd()).isEqualTo(FIFTH_AUGUST_MONDAY);
            assertThat(response.location()).isEqualTo("01.05.13");
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void getTutorialGroupSchedule_withoutSchedule_shouldReturnNoContent() throws Exception {
            request.get("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup2.getId() + "/schedule", HttpStatus.NO_CONTENT,
                    String.class);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void getTutorialGroupSchedule_wrongCourse_shouldReturnNotFound() throws Exception {
            request.get("/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/schedule", HttpStatus.NOT_FOUND,
                    String.class);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void getTutorialGroupSchedule_asEditorNotInCourse_shouldReturnForbidden() throws Exception {
            request.get("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/schedule", HttpStatus.FORBIDDEN,
                    String.class);
        }
    }

    @Nested
    class CreateTutorialGroupTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void create_asEditorWithScheduleSet_shouldCreateTutorialGroup() throws Exception {
            TutorialGroupScheduleDTO tutorialGroupScheduleDTO = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_12_00, 1, FOURTH_AUGUST_MONDAY,
                    "01.03.12");
            CreateOrUpdateTutorialGroupRequestDTO createAndUpdateTutorialGroupDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mo 10", firstCourseTutor1.getId(), "English",
                    false, "Garching", 10, "Bring you machine.", tutorialGroupScheduleDTO);

            Long tutorialGroupId = request.postWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", createAndUpdateTutorialGroupDTO, Long.class,
                    HttpStatus.OK);

            TutorialGroup tutorialGroup = tutorialGroupTestRepository.findByIdWithTeachingAssistantAndRegistrationsAndScheduleAndSessionsElseThrow(tutorialGroupId);
            assertTutorialGroupHasExpectedProperties(tutorialGroup, createAndUpdateTutorialGroupDTO, firstCourseTutor1, 0);

            TutorialGroupSchedule tutorialGroupSchedule = tutorialGroup.getTutorialGroupSchedule();
            assertTutorialGroupScheduleHasExpectedProperties(tutorialGroupSchedule, tutorialGroupScheduleDTO);

            List<TutorialGroupSession> sessions = tutorialGroup.getTutorialGroupSessions().stream().sorted(Comparator.comparing(TutorialGroupSession::getStart)).toList();
            assertTutorialGroupSessionsConformingToScheduleHaveExpectedProperties(sessions, tutorialGroup, tutorialGroupScheduleDTO);

            Channel channel = tutorialGroup.getTutorialGroupChannel();
            assertTutorialGroupChannelHasExpectedProperties(channel, tutorialGroup, firstCourseTutor1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void create_asEditorWithScheduleSetCoveringDSTChange_shouldCreateTutorialGroup() throws Exception {
            TutorialGroupScheduleDTO tutorialGroupScheduleDTO = new TutorialGroupScheduleDTO(MONDAY_BEFORE_DST_SWITCH_10_00, MONDAY_BEFORE_DST_SWITCH_12_00, 1,
                    MONDAY_AFTER_DST_SWITCH, "01.03.12");
            CreateOrUpdateTutorialGroupRequestDTO createAndUpdateTutorialGroupDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mo DST", firstCourseTutor1.getId(), "English",
                    false, "Garching", 10, "Bring you machine.", tutorialGroupScheduleDTO);

            Long tutorialGroupId = request.postWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", createAndUpdateTutorialGroupDTO, Long.class,
                    HttpStatus.OK);

            TutorialGroup tutorialGroup = tutorialGroupTestRepository.findByIdWithTeachingAssistantAndRegistrationsAndScheduleAndSessionsElseThrow(tutorialGroupId);
            assertTutorialGroupHasExpectedProperties(tutorialGroup, createAndUpdateTutorialGroupDTO, firstCourseTutor1, 0);

            TutorialGroupSchedule tutorialGroupSchedule = tutorialGroup.getTutorialGroupSchedule();
            assertTutorialGroupScheduleHasExpectedProperties(tutorialGroupSchedule, tutorialGroupScheduleDTO);

            List<TutorialGroupSession> sessions = tutorialGroup.getTutorialGroupSessions().stream().sorted(Comparator.comparing(TutorialGroupSession::getStart)).toList();
            assertThat(sessions).hasSize(2);
            ZoneId timeZone = ZoneId.of(exampleTimeZone);
            TutorialGroupSession firstSession = sessions.getFirst();
            assertThat(firstSession.getStart().withZoneSameInstant(timeZone).toLocalDateTime()).isEqualTo(MONDAY_BEFORE_DST_SWITCH_10_00);
            assertThat(firstSession.getEnd().withZoneSameInstant(timeZone).toLocalDateTime()).isEqualTo(MONDAY_BEFORE_DST_SWITCH_12_00);
            TutorialGroupSession secondSession = sessions.get(1);
            assertThat(secondSession.getStart().withZoneSameInstant(timeZone).toLocalDateTime()).isEqualTo(MONDAY_AFTER_DST_SWITCH_10_00);
            assertThat(secondSession.getEnd().withZoneSameInstant(timeZone).toLocalDateTime()).isEqualTo(MONDAY_AFTER_DST_SWITCH_12_00);

            Channel channel = tutorialGroup.getTutorialGroupChannel();
            assertTutorialGroupChannelHasExpectedProperties(channel, tutorialGroup, firstCourseTutor1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void create_asEditorWithoutScheduleSet_shouldCreateTutorialGroup() throws Exception {
            tutorialGroupsConfigurationRepository.updateSettings(exampleCourseId, "2022-08-01", "2022-09-01", true, false);
            CreateOrUpdateTutorialGroupRequestDTO createAndUpdateTutorialGroupDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mo 10", firstCourseTutor1.getId(), "English",
                    false, "Garching", 10, "Bring you machine.", null);

            Long tutorialGroupId = request.postWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", createAndUpdateTutorialGroupDTO, Long.class,
                    HttpStatus.OK);

            TutorialGroup tutorialGroup = tutorialGroupTestRepository.findByIdWithTeachingAssistantAndRegistrationsAndScheduleAndSessionsElseThrow(tutorialGroupId);
            assertTutorialGroupHasExpectedProperties(tutorialGroup, createAndUpdateTutorialGroupDTO, firstCourseTutor1, 0);

            TutorialGroupSchedule tutorialGroupSchedule = tutorialGroup.getTutorialGroupSchedule();
            assertThat(tutorialGroupSchedule).isNull();

            Set<TutorialGroupSession> sessions = tutorialGroup.getTutorialGroupSessions();
            assertThat(sessions).isEmpty();

            Channel channel = tutorialGroup.getTutorialGroupChannel();
            assertTutorialGroupChannelHasExpectedProperties(channel, tutorialGroup, firstCourseTutor1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void create_asEditorWithTitleAlreadyExists_shouldReturnBadRequest() throws Exception {
            var existingTitle = tutorialGroupTestRepository.findById(firstCourseTutorialGroup1.getId()).orElseThrow().getTitle();
            CreateOrUpdateTutorialGroupRequestDTO createAndUpdateTutorialGroupDTO = new CreateOrUpdateTutorialGroupRequestDTO(existingTitle, firstCourseTutor1.getId(), "English",
                    false, "Garching", 10, "Bring you machine.", null);

            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", createAndUpdateTutorialGroupDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void create_asEditorWithNoTutorialGroupsConfiguration_shouldReturnBadRequest() throws Exception {
            TutorialGroupsConfiguration configuration = tutorialGroupsConfigurationRepository.findByCourseId(exampleCourseId).orElseThrow();
            configuration.setTutorialPeriodStartInclusive(null);
            configuration.setTutorialPeriodEndInclusive(null);
            tutorialGroupsConfigurationRepository.save(configuration);

            CreateOrUpdateTutorialGroupRequestDTO createOrUpdateTutorialGroupRequestDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mo 10", firstCourseTutor1.getId(),
                    "English", false, "Garching", 10, "Bring you machine.", null);

            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", createOrUpdateTutorialGroupRequestDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void create_asEditorWithScheduleMissingFirstSession_shouldReturnBadRequest() throws Exception {
            // A schedule sent without its first session is a malformed request, so it has to be rejected as one
            // rather than reaching the mapping code and failing there.
            TutorialGroupScheduleDTO scheduleWithoutFirstSession = new TutorialGroupScheduleDTO(null, FIRST_AUGUST_MONDAY_12_00, 1, FOURTH_AUGUST_MONDAY, "01.03.12");
            CreateOrUpdateTutorialGroupRequestDTO createOrUpdateTutorialGroupRequestDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mo 10", firstCourseTutor1.getId(),
                    "English", false, "Garching", 10, "Bring your machine.", scheduleWithoutFirstSession);

            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", createOrUpdateTutorialGroupRequestDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void create_asEditorOfOtherCourse_shouldReturnForbidden() throws Exception {
            CreateOrUpdateTutorialGroupRequestDTO createOrUpdateTutorialGroupRequestDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mo 10", firstCourseTutor1.getId(),
                    "English", false, "Garching", 10, "Bring you machine.", null);

            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", createOrUpdateTutorialGroupRequestDTO, HttpStatus.FORBIDDEN);
        }
    }

    @Nested
    class UpdateTutorialGroupTests {

        @ParameterizedTest
        @ValueSource(strings = { "tutorgroup-tg-mo-13", "tutorgroup-tg-mo-137", "tutorgroup-tg-mo-13-7" })
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_withUnchangedTitle_preservesChannelName(String channelName) throws Exception {
            firstCourseChannel1.setName(channelName);
            channelRepository.saveAndFlush(firstCourseChannel1);
            var update = new CreateOrUpdateTutorialGroupRequestDTO(firstCourseTutorialGroup1.getTitle(), firstCourseTutor2.getId(), "English", false, "Garching", 15,
                    "Updated information.", null);

            for (int i = 0; i < 2; i++) {
                request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(), update,
                        HttpStatus.NO_CONTENT);
                var updatedGroup = tutorialGroupTestRepository.findByIdWithTeachingAssistantAndRegistrationsElseThrow(firstCourseTutorialGroup1.getId());
                var updatedChannel = tutorialGroupTestRepository.getTutorialGroupChannel(firstCourseTutorialGroup1.getId()).orElseThrow();
                assertThat(updatedGroup.getTitle()).isEqualTo(firstCourseTutorialGroup1.getTitle());
                assertThat(updatedGroup.getTeachingAssistant()).isEqualTo(firstCourseTutor2);
                assertThat(updatedChannel.getId()).isEqualTo(firstCourseChannel1.getId());
                assertThat(updatedChannel.getName()).isEqualTo(channelName);
            }
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void updateSchedule_whenExtendingThePeriod_shouldKeepExistingSessionsAndTheirAttendance() throws Exception {
            // Create a group with a weekly schedule over four Mondays (Aug 1, 8, 15, 22).
            TutorialGroupScheduleDTO initialSchedule = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_12_00, 1, FOURTH_AUGUST_MONDAY, "Room A");
            CreateOrUpdateTutorialGroupRequestDTO createRequest = new CreateOrUpdateTutorialGroupRequestDTO("TG Preserve", firstCourseTutor1.getId(), "English", false, "Garching",
                    10, "info", initialSchedule);
            Long tutorialGroupId = request.postWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", createRequest, Long.class, HttpStatus.OK);

            List<TutorialGroupSession> initialSessions = tutorialGroupSessionRepository.findAllByTutorialGroupId(tutorialGroupId).stream()
                    .sorted(Comparator.comparing(TutorialGroupSession::getStart)).toList();
            assertThat(initialSessions).hasSize(4);
            List<Long> initialSessionIds = initialSessions.stream().map(TutorialGroupSession::getId).toList();
            TutorialGroupSession firstSession = initialSessions.getFirst();
            firstSession.setAttendanceCount(7);
            tutorialGroupSessionRepository.saveAndFlush(firstSession);

            // Extend the period by one week (Aug 29 added); day, time and location are unchanged.
            TutorialGroupScheduleDTO extendedSchedule = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_12_00, 1, FIFTH_AUGUST_MONDAY, "Room A");
            CreateOrUpdateTutorialGroupRequestDTO updateRequest = new CreateOrUpdateTutorialGroupRequestDTO("TG Preserve", firstCourseTutor1.getId(), "English", false, "Garching",
                    10, "info", extendedSchedule);
            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + tutorialGroupId, updateRequest, HttpStatus.NO_CONTENT);

            List<TutorialGroupSession> updatedSessions = tutorialGroupSessionRepository.findAllByTutorialGroupId(tutorialGroupId).stream()
                    .sorted(Comparator.comparing(TutorialGroupSession::getStart)).toList();
            assertThat(updatedSessions).hasSize(5);
            // Every session from the original schedule keeps its id; only the newly added week is new.
            assertThat(updatedSessions).extracting(TutorialGroupSession::getId).containsAll(initialSessionIds);
            TutorialGroupSession preservedFirstSession = updatedSessions.getFirst();
            assertThat(preservedFirstSession.getId()).isEqualTo(firstSession.getId());
            assertThat(preservedFirstSession.getAttendanceCount()).isEqualTo(7);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void updateSchedule_whenExtendingThePeriod_shouldNotDuplicateAnIndividuallyEditedSession() throws Exception {
            // Create a group with a weekly schedule over four Mondays.
            TutorialGroupScheduleDTO initialSchedule = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_12_00, 1, FOURTH_AUGUST_MONDAY, "Room A");
            CreateOrUpdateTutorialGroupRequestDTO createRequest = new CreateOrUpdateTutorialGroupRequestDTO("TG NoDuplicate", firstCourseTutor1.getId(), "English", false,
                    "Garching", 10, "info", initialSchedule);
            Long tutorialGroupId = request.postWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", createRequest, Long.class, HttpStatus.OK);

            List<TutorialGroupSession> initialSessions = tutorialGroupSessionRepository.findAllByTutorialGroupId(tutorialGroupId).stream()
                    .sorted(Comparator.comparing(TutorialGroupSession::getStart)).toList();
            assertThat(initialSessions).hasSize(4);

            // Editing a single session detaches it from the schedule (schedule set to null) while keeping its start, as the session edit
            // endpoint does when recording attendance. The regenerated slot must recognise this detached session instead of duplicating it.
            TutorialGroupSession firstSession = initialSessions.getFirst();
            firstSession.setAttendanceCount(7);
            firstSession.setTutorialGroupSchedule(null);
            tutorialGroupSessionRepository.saveAndFlush(firstSession);
            ZonedDateTime firstSessionStart = firstSession.getStart();

            // Extend the period by one week; day, time and location are unchanged, so the first slot still coincides with the edited session.
            TutorialGroupScheduleDTO extendedSchedule = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_12_00, 1, FIFTH_AUGUST_MONDAY, "Room A");
            CreateOrUpdateTutorialGroupRequestDTO updateRequest = new CreateOrUpdateTutorialGroupRequestDTO("TG NoDuplicate", firstCourseTutor1.getId(), "English", false,
                    "Garching", 10, "info", extendedSchedule);
            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + tutorialGroupId, updateRequest, HttpStatus.NO_CONTENT);

            List<TutorialGroupSession> updatedSessions = tutorialGroupSessionRepository.findAllByTutorialGroupId(tutorialGroupId).stream()
                    .sorted(Comparator.comparing(TutorialGroupSession::getStart)).toList();
            // Five slots after extending, not six: the detached session must not be duplicated by a regenerated one.
            assertThat(updatedSessions).hasSize(5);
            List<TutorialGroupSession> sessionsAtFirstSlot = updatedSessions.stream().filter(session -> session.getStart().isEqual(firstSessionStart)).toList();
            assertThat(sessionsAtFirstSlot).hasSize(1);
            assertThat(sessionsAtFirstSlot.getFirst().getId()).isEqualTo(firstSession.getId());
            assertThat(sessionsAtFirstSlot.getFirst().getAttendanceCount()).isEqualTo(7);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void updateSchedule_whenExtendingEndIntoAnIndividualSession_isRejectedAndKeepsBothSessions() throws Exception {
            // Schedule: Mondays 10:00-11:00 over four weeks.
            TutorialGroupScheduleDTO initialSchedule = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_11_00, 1, FOURTH_AUGUST_MONDAY, "Room A");
            CreateOrUpdateTutorialGroupRequestDTO createRequest = new CreateOrUpdateTutorialGroupRequestDTO("TG Overlap", firstCourseTutor1.getId(), "English", false, "Garching",
                    10, "info", initialSchedule);
            Long tutorialGroupId = request.postWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", createRequest, Long.class, HttpStatus.OK);

            List<TutorialGroupSession> initialSessions = tutorialGroupSessionRepository.findAllByTutorialGroupId(tutorialGroupId).stream()
                    .sorted(Comparator.comparing(TutorialGroupSession::getStart)).toList();
            assertThat(initialSessions).hasSize(4);
            TutorialGroupSession firstScheduledSession = initialSessions.getFirst();

            // An individual (detached) session sits from 12:00-13:00 on the first Monday, so it does not yet overlap the 10:00-11:00 slot.
            TutorialGroupSession individualSession = new TutorialGroupSession();
            individualSession.setTutorialGroup(firstScheduledSession.getTutorialGroup());
            individualSession.setStart(firstScheduledSession.getStart().plusHours(2));
            individualSession.setEnd(firstScheduledSession.getStart().plusHours(3));
            individualSession.setLocation("Room B");
            individualSession.setStatus(TutorialGroupSessionStatus.ACTIVE);
            individualSession.setAttendanceCount(5);
            individualSession = tutorialGroupSessionRepository.saveAndFlush(individualSession);
            Long individualSessionId = individualSession.getId();

            // Rename the group and reassign the tutor in the same request that extends the session end into the individual session.
            TutorialGroupScheduleDTO extendedSchedule = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_13_00, 1, FOURTH_AUGUST_MONDAY, "Room A");
            CreateOrUpdateTutorialGroupRequestDTO updateRequest = new CreateOrUpdateTutorialGroupRequestDTO("TG Overlap Renamed", firstCourseTutor2.getId(), "English", false,
                    "Garching", 10, "info", extendedSchedule);
            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + tutorialGroupId, updateRequest, HttpStatus.BAD_REQUEST);

            // The whole request is rejected before any write: both sessions keep their data and the group keeps its title and tutor.
            TutorialGroupSession reloadedScheduled = tutorialGroupSessionRepository.findByIdElseThrow(firstScheduledSession.getId());
            assertThat(reloadedScheduled.getEnd()).isEqualTo(firstScheduledSession.getEnd());
            TutorialGroupSession reloadedIndividual = tutorialGroupSessionRepository.findByIdElseThrow(individualSessionId);
            assertThat(reloadedIndividual.getAttendanceCount()).isEqualTo(5);
            assertThat(reloadedIndividual.getTutorialGroupSchedule()).isNull();
            assertThat(tutorialGroupSessionRepository.findAllByTutorialGroupId(tutorialGroupId)).hasSize(5);
            TutorialGroup reloadedGroup = tutorialGroupTestRepository.findByIdWithTeachingAssistantAndRegistrationsElseThrow(tutorialGroupId);
            assertThat(reloadedGroup.getTitle()).isEqualTo("TG Overlap");
            assertThat(reloadedGroup.getTeachingAssistant()).isEqualTo(firstCourseTutor1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void updateSchedule_whenTwoSessionsShareAStart_keepsTheOneWithRecordedData() throws Exception {
            TutorialGroupScheduleDTO initialSchedule = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_11_00, 1, FOURTH_AUGUST_MONDAY, "Room A");
            CreateOrUpdateTutorialGroupRequestDTO createRequest = new CreateOrUpdateTutorialGroupRequestDTO("TG Duplicate", firstCourseTutor1.getId(), "English", false, "Garching",
                    10, "info", initialSchedule);
            Long tutorialGroupId = request.postWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", createRequest, Long.class, HttpStatus.OK);

            List<TutorialGroupSession> initialSessions = tutorialGroupSessionRepository.findAllByTutorialGroupId(tutorialGroupId).stream()
                    .sorted(Comparator.comparing(TutorialGroupSession::getStart)).toList();
            TutorialGroupSession sessionWithData = initialSessions.getFirst();
            sessionWithData.setAttendanceCount(9);
            tutorialGroupSessionRepository.saveAndFlush(sessionWithData);

            // Simulate the surplus row that overlapping saves could create: a second session sharing the same start, but without any data.
            TutorialGroupSession duplicate = new TutorialGroupSession();
            duplicate.setTutorialGroup(sessionWithData.getTutorialGroup());
            duplicate.setTutorialGroupSchedule(sessionWithData.getTutorialGroupSchedule());
            duplicate.setStart(sessionWithData.getStart());
            duplicate.setEnd(sessionWithData.getEnd());
            duplicate.setLocation(sessionWithData.getLocation());
            duplicate.setStatus(TutorialGroupSessionStatus.ACTIVE);
            Long duplicateId = tutorialGroupSessionRepository.saveAndFlush(duplicate).getId();

            // Any schedule change triggers regeneration; extend the period by a week.
            TutorialGroupScheduleDTO extendedSchedule = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_11_00, 1, FIFTH_AUGUST_MONDAY, "Room A");
            CreateOrUpdateTutorialGroupRequestDTO updateRequest = new CreateOrUpdateTutorialGroupRequestDTO("TG Duplicate", firstCourseTutor1.getId(), "English", false, "Garching",
                    10, "info", extendedSchedule);
            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + tutorialGroupId, updateRequest, HttpStatus.NO_CONTENT);

            // The duplicate without data is removed; the session that recorded attendance is kept.
            List<TutorialGroupSession> sessionsAtSharedStart = tutorialGroupSessionRepository.findAllByTutorialGroupId(tutorialGroupId).stream()
                    .filter(session -> session.getStart().isEqual(sessionWithData.getStart())).toList();
            assertThat(sessionsAtSharedStart).hasSize(1);
            assertThat(sessionsAtSharedStart.getFirst().getAttendanceCount()).isEqualTo(9);
            assertThat(tutorialGroupSessionRepository.findById(duplicateId)).isEmpty();
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void updateSchedule_whenASessionNowOverlapsAFreePeriod_shouldCancelThatSession() throws Exception {
            // Schedule: Mondays 10:00-11:00. A free period sits at 12:00-13:00 on the first Monday, not overlapping the initial slot.
            TutorialGroupScheduleDTO initialSchedule = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_11_00, 1, FOURTH_AUGUST_MONDAY, "Room A");
            CreateOrUpdateTutorialGroupRequestDTO createRequest = new CreateOrUpdateTutorialGroupRequestDTO("TG FreePeriod", firstCourseTutor1.getId(), "English", false,
                    "Garching", 10, "info", initialSchedule);
            Long tutorialGroupId = request.postWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", createRequest, Long.class, HttpStatus.OK);
            tutorialGroupUtilService.addTutorialGroupFreePeriod(exampleConfigurationId, FIRST_AUGUST_MONDAY_12_00, FIRST_AUGUST_MONDAY_13_00, "Holiday");

            // Extend the end to 13:00 so the first session now overlaps the free period; its start is unchanged, so it is a matched session.
            TutorialGroupScheduleDTO changedSchedule = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_13_00, 1, FOURTH_AUGUST_MONDAY, "Room A");
            CreateOrUpdateTutorialGroupRequestDTO updateRequest = new CreateOrUpdateTutorialGroupRequestDTO("TG FreePeriod", firstCourseTutor1.getId(), "English", false,
                    "Garching", 10, "info", changedSchedule);
            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + tutorialGroupId, updateRequest, HttpStatus.NO_CONTENT);

            List<TutorialGroupSession> sessions = tutorialGroupSessionRepository.findAllByTutorialGroupId(tutorialGroupId).stream()
                    .sorted(Comparator.comparing(TutorialGroupSession::getStart)).toList();
            TutorialGroupSession firstSession = sessions.getFirst();
            assertThat(firstSession.getStatus()).isEqualTo(TutorialGroupSessionStatus.CANCELLED);
            assertThat(firstSession.getTutorialGroupFreePeriod()).isNotNull();
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void updateSchedule_whenAManuallyCancelledSessionCrossesAFreePeriod_shouldKeepTheManualCancellation() throws Exception {
            TutorialGroupScheduleDTO initialSchedule = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_11_00, 1, FOURTH_AUGUST_MONDAY, "Room A");
            CreateOrUpdateTutorialGroupRequestDTO createRequest = new CreateOrUpdateTutorialGroupRequestDTO("TG ManualCancel", firstCourseTutor1.getId(), "English", false,
                    "Garching", 10, "info", initialSchedule);
            Long tutorialGroupId = request.postWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups", createRequest, Long.class, HttpStatus.OK);
            tutorialGroupUtilService.addTutorialGroupFreePeriod(exampleConfigurationId, FIRST_AUGUST_MONDAY_12_00, FIRST_AUGUST_MONDAY_13_00, "Holiday");

            // Manually cancel the first session (CANCELLED without a free period, with an explanation).
            TutorialGroupSession firstSession = tutorialGroupSessionRepository.findAllByTutorialGroupId(tutorialGroupId).stream()
                    .min(Comparator.comparing(TutorialGroupSession::getStart)).orElseThrow();
            firstSession.setStatus(TutorialGroupSessionStatus.CANCELLED);
            firstSession.setStatusExplanation("Tutor is sick");
            firstSession.setTutorialGroupFreePeriod(null);
            tutorialGroupSessionRepository.saveAndFlush(firstSession);
            Long firstSessionId = firstSession.getId();

            // Extend the end into the free period: the manual cancellation and its explanation must survive, with no free period attached.
            TutorialGroupScheduleDTO intoFreePeriod = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_13_00, 1, FOURTH_AUGUST_MONDAY, "Room A");
            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + tutorialGroupId,
                    new CreateOrUpdateTutorialGroupRequestDTO("TG ManualCancel", firstCourseTutor1.getId(), "English", false, "Garching", 10, "info", intoFreePeriod),
                    HttpStatus.NO_CONTENT);
            TutorialGroupSession afterEntering = tutorialGroupSessionRepository.findByIdElseThrow(firstSessionId);
            assertThat(afterEntering.getStatus()).isEqualTo(TutorialGroupSessionStatus.CANCELLED);
            assertThat(afterEntering.getStatusExplanation()).isEqualTo("Tutor is sick");
            assertThat(afterEntering.getTutorialGroupFreePeriod()).isNull();

            // Shorten the end back out of the free period: it must not be silently reactivated.
            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + tutorialGroupId,
                    new CreateOrUpdateTutorialGroupRequestDTO("TG ManualCancel", firstCourseTutor1.getId(), "English", false, "Garching", 10, "info", initialSchedule),
                    HttpStatus.NO_CONTENT);
            TutorialGroupSession afterLeaving = tutorialGroupSessionRepository.findByIdElseThrow(firstSessionId);
            assertThat(afterLeaving.getStatus()).isEqualTo(TutorialGroupSessionStatus.CANCELLED);
            assertThat(afterLeaving.getStatusExplanation()).isEqualTo("Tutor is sick");
            assertThat(afterLeaving.getTutorialGroupFreePeriod()).isNull();
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_withTrailingWhitespaceInUnchangedTitle_preservesChannelName() throws Exception {
            firstCourseChannel1.setName("tutorgroup-custom-name-7");
            channelRepository.saveAndFlush(firstCourseChannel1);
            var update = new CreateOrUpdateTutorialGroupRequestDTO(firstCourseTutorialGroup1.getTitle() + "  ", firstCourseTutor2.getId(), "English", false, "Garching", 15,
                    "Updated information.", null);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(), update,
                    HttpStatus.NO_CONTENT);

            var updatedGroup = tutorialGroupTestRepository.findByIdWithTeachingAssistantAndRegistrationsElseThrow(firstCourseTutorialGroup1.getId());
            assertThat(updatedGroup.getTitle()).isEqualTo(firstCourseTutorialGroup1.getTitle());
            assertThat(updatedGroup.getTeachingAssistant()).isEqualTo(firstCourseTutor2);
            assertThat(tutorialGroupTestRepository.getTutorialGroupChannel(firstCourseTutorialGroup1.getId()).orElseThrow().getName()).isEqualTo("tutorgroup-custom-name-7");
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_withTrailingWhitespaceInDuplicateTitle_rejectsUpdate() throws Exception {
            var update = new CreateOrUpdateTutorialGroupRequestDTO(firstCourseTutorialGroup2.getTitle() + "  ", firstCourseTutor2.getId(), "English", false, "Garching", 15,
                    "Updated information.", null);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(), update,
                    HttpStatus.BAD_REQUEST);

            assertThat(tutorialGroupTestRepository.findByIdElseThrow(firstCourseTutorialGroup1.getId()).getTitle()).isEqualTo(firstCourseTutorialGroup1.getTitle());
            assertThat(tutorialGroupTestRepository.getTutorialGroupChannel(firstCourseTutorialGroup1.getId()).orElseThrow().getName()).isEqualTo(firstCourseChannel1.getName());
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_withTitleCollidingWithAnotherChannel_addsSuffix() throws Exception {
            var otherChannel = tutorialGroupTestRepository.getTutorialGroupChannel(firstCourseTutorialGroup2.getId()).orElseThrow();
            otherChannel.setName("tutorgroup-renamed");
            channelRepository.saveAndFlush(otherChannel);
            var update = new CreateOrUpdateTutorialGroupRequestDTO("Renamed", firstCourseTutor1.getId(), "English", false, "Garching", 15, "Updated information.", null);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(), update,
                    HttpStatus.NO_CONTENT);

            var updatedChannel = tutorialGroupTestRepository.getTutorialGroupChannel(firstCourseTutorialGroup1.getId()).orElseThrow();
            assertThat(updatedChannel.getName()).matches("tutorgroup-renamed-[0-9]+").hasSizeLessThanOrEqualTo(30);
            assertThat(channelRepository.findByIdElseThrow(otherChannel.getId()).getName()).isEqualTo("tutorgroup-renamed");
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_withTitleNormalizingToCurrentChannelName_doesNotAddSuffix() throws Exception {
            var title = firstCourseTutorialGroup1.getTitle().toUpperCase(Locale.ROOT);
            var channelName = "tutorgroup-" + title.replaceAll("\\s", "-").toLowerCase(Locale.ROOT);
            firstCourseChannel1.setName(channelName);
            channelRepository.saveAndFlush(firstCourseChannel1);
            var update = new CreateOrUpdateTutorialGroupRequestDTO(title, firstCourseTutor1.getId(), "English", false, "Garching", 15, "Updated information.", null);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(), update,
                    HttpStatus.NO_CONTENT);

            assertThat(tutorialGroupTestRepository.getTutorialGroupChannel(firstCourseTutorialGroup1.getId()).orElseThrow().getName()).isEqualTo(channelName);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_asEditorWithOldAndNewSchedule_shouldUpdateTutorialGroup() throws Exception {
            TutorialGroupSession individualSession = firstCourseTutorialGroupSessions1.get(5);
            TutorialGroupScheduleDTO tutorialGroupScheduleDTO = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_12_00, 1, FOURTH_AUGUST_MONDAY,
                    "01.03.12");
            CreateOrUpdateTutorialGroupRequestDTO createOrUpdateTutorialGroupRequestDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mo 10 Updated", firstCourseTutor2.getId(),
                    "English", false, "Garching", 10, "Bring your machine.", tutorialGroupScheduleDTO);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(),
                    createOrUpdateTutorialGroupRequestDTO, HttpStatus.NO_CONTENT);

            TutorialGroup updatedTutorialGroup = tutorialGroupTestRepository
                    .findByIdWithTeachingAssistantAndRegistrationsAndScheduleAndSessionsElseThrow(firstCourseTutorialGroup1.getId());
            assertTutorialGroupHasExpectedProperties(updatedTutorialGroup, createOrUpdateTutorialGroupRequestDTO, firstCourseTutor2, 1);

            TutorialGroupSchedule updatedTutorialGroupSchedule = updatedTutorialGroup.getTutorialGroupSchedule();
            assertTutorialGroupScheduleHasExpectedProperties(updatedTutorialGroupSchedule, tutorialGroupScheduleDTO);

            List<TutorialGroupSession> updatedSessions = updatedTutorialGroup.getTutorialGroupSessions().stream().sorted(Comparator.comparing(TutorialGroupSession::getStart))
                    .toList();
            assertThat(updatedSessions).contains(individualSession);
            updatedSessions = updatedSessions.stream().filter(session -> !session.equals(individualSession)).toList();
            assertTutorialGroupSessionsConformingToScheduleHaveExpectedProperties(updatedSessions, updatedTutorialGroup, tutorialGroupScheduleDTO);

            Channel updatedChannel = tutorialGroupTestRepository.getTutorialGroupChannel(firstCourseTutorialGroup1.getId()).orElseThrow();
            assertTutorialGroupChannelHasExpectedProperties(updatedChannel, updatedTutorialGroup, firstCourseTutor2);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_asEditorWithOldWithoutNewSchedule_shouldUpdateTutorialGroup() throws Exception {
            TutorialGroupSession individualSession = firstCourseTutorialGroupSessions1.get(5);
            CreateOrUpdateTutorialGroupRequestDTO createOrUpdateTutorialGroupRequestDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mo 13 Updated", firstCourseTutor2.getId(),
                    "English", true, "Munich", 12, "Updated information.", null);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(),
                    createOrUpdateTutorialGroupRequestDTO, HttpStatus.NO_CONTENT);

            TutorialGroup updatedTutorialGroup = tutorialGroupTestRepository
                    .findByIdWithTeachingAssistantAndRegistrationsAndScheduleAndSessionsElseThrow(firstCourseTutorialGroup1.getId());
            assertTutorialGroupHasExpectedProperties(updatedTutorialGroup, createOrUpdateTutorialGroupRequestDTO, firstCourseTutor2, 1);

            assertThat(updatedTutorialGroup.getTutorialGroupSchedule()).isNull();

            Set<TutorialGroupSession> sessions = updatedTutorialGroup.getTutorialGroupSessions();
            assertThat(sessions).containsExactly(individualSession);

            Channel updatedChannel = tutorialGroupTestRepository.getTutorialGroupChannel(firstCourseTutorialGroup1.getId()).orElseThrow();
            assertTutorialGroupChannelHasExpectedProperties(updatedChannel, updatedTutorialGroup, firstCourseTutor2);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_asEditorWithoutOldWithNewSchedule_shouldUpdateTutorialGroup() throws Exception {
            TutorialGroupScheduleDTO tutorialGroupScheduleDTO = new TutorialGroupScheduleDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_12_00, 1, FOURTH_AUGUST_MONDAY,
                    "01.03.12");
            CreateOrUpdateTutorialGroupRequestDTO createOrUpdateTutorialGroupRequestDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Tue 13 Updated", firstCourseTutor1.getId(),
                    "English", false, "Garching", 25, "Bring your machine.", tutorialGroupScheduleDTO);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup2.getId(),
                    createOrUpdateTutorialGroupRequestDTO, HttpStatus.NO_CONTENT);

            TutorialGroup updatedTutorialGroup = tutorialGroupTestRepository
                    .findByIdWithTeachingAssistantAndRegistrationsAndScheduleAndSessionsElseThrow(firstCourseTutorialGroup2.getId());
            assertTutorialGroupHasExpectedProperties(updatedTutorialGroup, createOrUpdateTutorialGroupRequestDTO, firstCourseTutor1, 1);

            TutorialGroupSchedule updatedTutorialGroupSchedule = updatedTutorialGroup.getTutorialGroupSchedule();
            assertTutorialGroupScheduleHasExpectedProperties(updatedTutorialGroupSchedule, tutorialGroupScheduleDTO);

            List<TutorialGroupSession> updatedSessions = updatedTutorialGroup.getTutorialGroupSessions().stream().sorted(Comparator.comparing(TutorialGroupSession::getStart))
                    .toList();
            assertThat(updatedSessions).contains(firstCourseTutorialGroupTwoSession);
            updatedSessions = updatedSessions.stream().filter(session -> !session.equals(firstCourseTutorialGroupTwoSession)).toList();
            assertTutorialGroupSessionsConformingToScheduleHaveExpectedProperties(updatedSessions, updatedTutorialGroup, tutorialGroupScheduleDTO);

            Channel updatedChannel = tutorialGroupTestRepository.getTutorialGroupChannel(firstCourseTutorialGroup2.getId()).orElseThrow();
            assertTutorialGroupChannelHasExpectedProperties(updatedChannel, updatedTutorialGroup, firstCourseTutor1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_asEditorWithoutOldAndNewSchedule_shouldUpdateTutorialGroup() throws Exception {
            CreateOrUpdateTutorialGroupRequestDTO createOrUpdateTutorialGroupRequestDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Tue 15", firstCourseTutor1.getId(),
                    "English", false, "Garching", 15, "Updated information without schedule.", null);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup2.getId(),
                    createOrUpdateTutorialGroupRequestDTO, HttpStatus.NO_CONTENT);

            TutorialGroup updatedTutorialGroup = tutorialGroupTestRepository
                    .findByIdWithTeachingAssistantAndRegistrationsAndScheduleAndSessionsElseThrow(firstCourseTutorialGroup2.getId());
            assertTutorialGroupHasExpectedProperties(updatedTutorialGroup, createOrUpdateTutorialGroupRequestDTO, firstCourseTutor1, 1);

            assertThat(updatedTutorialGroup.getTutorialGroupSchedule()).isNull();

            Set<TutorialGroupSession> sessions = updatedTutorialGroup.getTutorialGroupSessions();
            assertThat(sessions).containsExactly(firstCourseTutorialGroupTwoSession);

            Channel updatedChannel = tutorialGroupTestRepository.getTutorialGroupChannel(firstCourseTutorialGroup2.getId()).orElseThrow();
            assertTutorialGroupChannelHasExpectedProperties(updatedChannel, updatedTutorialGroup, firstCourseTutor1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_asEditorWithoutOldTutorialGroup_shouldReturnNotFound() throws Exception {
            CreateOrUpdateTutorialGroupRequestDTO createOrUpdateTutorialGroupRequestDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mon 15", firstCourseTutor1.getId(),
                    "English", false, "Garching", 15, "Updated information.", null);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/-1", createOrUpdateTutorialGroupRequestDTO, HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_asEditorWithoutMatchingCourse_shouldReturnBadRequest() throws Exception {
            CreateOrUpdateTutorialGroupRequestDTO createOrUpdateTutorialGroupRequestDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mon 15", firstCourseTutor1.getId(),
                    "English", false, "Garching", 15, "Updated information.", null);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(),
                    createOrUpdateTutorialGroupRequestDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_asEditorWithNonExistingNewTutor_shouldReturnNotFound() throws Exception {
            CreateOrUpdateTutorialGroupRequestDTO createOrUpdateTutorialGroupRequestDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mon 15", -1L, "English", false, "Garching",
                    15, "Updated information.", null);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(),
                    createOrUpdateTutorialGroupRequestDTO, HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_asEditorWithoutTutorialGroupsConfiguration_shouldReturnBadRequest() throws Exception {
            TutorialGroupsConfiguration configuration = tutorialGroupsConfigurationRepository.findByCourseId(exampleCourseId).orElseThrow();
            configuration.setTutorialPeriodStartInclusive(null);
            configuration.setTutorialPeriodEndInclusive(null);
            tutorialGroupsConfigurationRepository.save(configuration);

            CreateOrUpdateTutorialGroupRequestDTO createOrUpdateTutorialGroupRequestDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mon 15", firstCourseTutor1.getId(),
                    "English", false, "Garching", 15, "Updated information.", null);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(),
                    createOrUpdateTutorialGroupRequestDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_asEditorWithoutCourseTimezone_shouldReturnBadRequest() throws Exception {
            Course course = courseRepository.findByIdElseThrow(exampleCourseId);
            course.setTimeZone(null);
            courseRepository.save(course);

            CreateOrUpdateTutorialGroupRequestDTO createOrUpdateTutorialGroupRequestDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mon 15", firstCourseTutor1.getId(),
                    "English", false, "Garching", 15, "Updated information.", null);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(),
                    createOrUpdateTutorialGroupRequestDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_asEditorWithScheduleMissingFirstSession_shouldReturnBadRequest() throws Exception {
            TutorialGroupScheduleDTO scheduleWithoutFirstSession = new TutorialGroupScheduleDTO(null, FIRST_AUGUST_MONDAY_12_00, 1, FOURTH_AUGUST_MONDAY, "01.03.12");
            CreateOrUpdateTutorialGroupRequestDTO createOrUpdateTutorialGroupRequestDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mon 15", firstCourseTutor1.getId(),
                    "English", false, "Garching", 15, "Updated information.", scheduleWithoutFirstSession);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(),
                    createOrUpdateTutorialGroupRequestDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_asEditorOfOtherCourse_shouldReturnForbidden() throws Exception {
            CreateOrUpdateTutorialGroupRequestDTO createOrUpdateTutorialGroupRequestDTO = new CreateOrUpdateTutorialGroupRequestDTO("TG Mon 15", firstCourseTutor1.getId(),
                    "English", false, "Garching", 15, "Updated information.", null);

            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(),
                    createOrUpdateTutorialGroupRequestDTO, HttpStatus.FORBIDDEN);
        }
    }

    private void assertTutorialGroupHasExpectedProperties(TutorialGroup tutorialGroup, CreateOrUpdateTutorialGroupRequestDTO tutorialGroupDTO, User expectedTutor,
            int expectedRegistrationCount) {
        assertThat(tutorialGroup.getCourse().getId()).isEqualTo(exampleCourseId);
        assertThat(tutorialGroup.getTitle()).isEqualTo(tutorialGroupDTO.title());
        assertThat(tutorialGroup.getAdditionalInformation()).isEqualTo(tutorialGroupDTO.additionalInformation());
        assertThat(tutorialGroup.getCapacity()).isEqualTo(tutorialGroupDTO.capacity());
        assertThat(tutorialGroup.getIsOnline()).isEqualTo(tutorialGroupDTO.isOnline());
        assertThat(tutorialGroup.getCampus()).isEqualTo(tutorialGroupDTO.campus());
        assertThat(tutorialGroup.getLanguage()).isEqualTo(tutorialGroupDTO.language());
        assertThat(tutorialGroup.getTeachingAssistant()).isEqualTo(expectedTutor);
        assertThat(tutorialGroup.getRegistrations()).hasSize(expectedRegistrationCount);
    }

    private void assertTutorialGroupScheduleHasExpectedProperties(TutorialGroupSchedule tutorialGroupSchedule, TutorialGroupScheduleDTO tutorialGroupScheduleDTO) {
        assertThat(tutorialGroupSchedule.getDayOfWeek()).isEqualTo(tutorialGroupScheduleDTO.firstSessionStart().getDayOfWeek().getValue());
        assertThat(LocalTime.parse(tutorialGroupSchedule.getStartTime())).isEqualTo(tutorialGroupScheduleDTO.firstSessionStart().toLocalTime());
        assertThat(LocalTime.parse(tutorialGroupSchedule.getEndTime())).isEqualTo(tutorialGroupScheduleDTO.firstSessionEnd().toLocalTime());
        assertThat(tutorialGroupSchedule.getRepetitionFrequency()).isEqualTo(tutorialGroupScheduleDTO.repetitionFrequency());
        assertThat(LocalDate.parse(tutorialGroupSchedule.getValidFromInclusive())).isEqualTo(tutorialGroupScheduleDTO.firstSessionStart().toLocalDate());
        assertThat(LocalDate.parse(tutorialGroupSchedule.getValidToInclusive())).isEqualTo(tutorialGroupScheduleDTO.tutorialPeriodEnd());
        assertThat(tutorialGroupSchedule.getLocation()).isEqualTo(tutorialGroupScheduleDTO.location());
    }

    private void assertTutorialGroupSessionsConformingToScheduleHaveExpectedProperties(List<TutorialGroupSession> sessions, TutorialGroup tutorialGroup,
            TutorialGroupScheduleDTO tutorialGroupScheduleDTO) {
        var courseTimeZone = ZoneId.of(tutorialGroup.getCourse().getTimeZone());
        var expectedSessionStart = ZonedDateTime.of(tutorialGroupScheduleDTO.firstSessionStart(), courseTimeZone);
        var expectedSessionEnd = ZonedDateTime.of(tutorialGroupScheduleDTO.firstSessionEnd(), courseTimeZone);
        var tutorialPeriodEnd = tutorialGroupScheduleDTO.tutorialPeriodEnd();
        var repetitionFrequency = tutorialGroupScheduleDTO.repetitionFrequency();
        var expectedNumberOfSessions = 0;
        var nextSessionDate = tutorialGroupScheduleDTO.firstSessionStart().toLocalDate();
        while (!nextSessionDate.isAfter(tutorialPeriodEnd)) {
            expectedNumberOfSessions++;
            nextSessionDate = nextSessionDate.plusWeeks(repetitionFrequency);
        }
        assertThat(sessions).hasSize(expectedNumberOfSessions);
        for (var session : sessions) {
            assertThat(session.getStart()).isEqualTo(expectedSessionStart);
            assertThat(session.getEnd()).isEqualTo(expectedSessionEnd);
            assertThat(session.getLocation()).isEqualTo(tutorialGroupScheduleDTO.location());
            assertThat(session.getAttendanceCount()).isNull();
            expectedSessionStart = expectedSessionStart.plusWeeks(repetitionFrequency);
            expectedSessionEnd = expectedSessionEnd.plusWeeks(repetitionFrequency);
        }
    }

    private void assertTutorialGroupChannelHasExpectedProperties(Channel channel, TutorialGroup tutorialGroup, User currentTutor) {
        var cleanedTitle = tutorialGroup.getTitle().replaceAll("\\s", "-").toLowerCase(Locale.ROOT);
        var expectedChannelName = "tutorgroup-" + cleanedTitle.substring(0, Math.min(cleanedTitle.length(), 18));
        assertThat(channel).isNotNull();
        assertThat(channel.getName()).isEqualTo(expectedChannelName);
        var configuration = tutorialGroupsConfigurationRepository.findByCourseId(tutorialGroup.getCourse().getId()).orElseThrow();
        assertThat(channel.getIsPublic()).isEqualTo(configuration.getUsePublicTutorialGroupChannels());
        assertThat(channel.getIsAnnouncementChannel()).isFalse();
        assertThat(channel.getIsArchived()).isFalse();
        assertThat(channel.getIsCourseWide()).isFalse();
        assertThat(channel.getCourse()).isEqualTo(tutorialGroup.getCourse());
        assertThat(channel.getCreator()).isNull();

        var participants = conversationParticipantRepository.findConversationParticipantsByConversationId(channel.getId());
        assertThat(participants).filteredOn(participant -> Boolean.TRUE.equals(participant.getIsModerator())).singleElement()
                .satisfies(participant -> assertThat(participant.getUser()).isEqualTo(currentTutor));
    }

    @Nested
    class DeleteTutorialGroupTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void delete_asInstructor_shouldDeleteTutorialGroup() throws Exception {
            Long tutorialGroupId = firstCourseTutorialGroup1.getId();

            request.delete("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + tutorialGroupId, HttpStatus.NO_CONTENT);

            assertThat(tutorialGroupTestRepository.findById(tutorialGroupId)).isEmpty();
            assertThat(tutorialGroupScheduleTestRepository.findByTutorialGroupId(tutorialGroupId)).isEmpty();
            assertThat(tutorialGroupSessionRepository.findAllByTutorialGroupId(tutorialGroupId)).isEmpty();
            assertThat(tutorialGroupTestRepository.getTutorialGroupChannel(tutorialGroupId)).isEmpty();
            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(firstCourseStudent1, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isZero();
            assertThat(tutorialGroupTestRepository.findById(firstCourseTutorialGroup2.getId())).as("the other group of the course stays").isPresent();
            assertThat(tutorialGroupSessionRepository.findAllByTutorialGroupId(firstCourseTutorialGroup2.getId())).extracting(TutorialGroupSession::getId)
                    .containsExactly(firstCourseTutorialGroupTwoSession.getId());
            assertThat(tutorialGroupRegistrationTestRepository.findAllByTutorialGroup(firstCourseTutorialGroup2)).hasSize(1);
            assertThat(tutorialGroupTestRepository.getTutorialGroupChannel(firstCourseTutorialGroup2.getId())).isPresent();
            assertThat(notificationsOf(FIRST_COURSE_TUTOR1_LOGIN)).singleElement()
                    .satisfies(notification -> assertThat(notification.notificationType()).isEqualTo("tutorialGroupDeletedNotification"));
            assertThat(notificationsOf(FIRST_COURSE_STUDENT1_LOGIN)).isEmpty();
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void delete_asInstructorWithNonExistingGroup_shouldReturnNotFound() throws Exception {
            request.delete("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/-1", HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void delete_asInstructorWithNonMatchingCourse_shouldReturnBadRequest() throws Exception {
            request.delete("/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(), HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void delete_asInstructorOfOtherCourse_shouldReturnForbidden() throws Exception {
            request.delete("/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + firstCourseTutorialGroup1.getId(), HttpStatus.FORBIDDEN);
        }

    }

    @Nested
    class BatchRegisterStudentsTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void batchRegister_asTutorOfGroup_shouldReturnNoContent() throws Exception {
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/batch-register",
                    List.of(FIRST_COURSE_STUDENT3_LOGIN, FIRST_COURSE_STUDENT4_LOGIN), HttpStatus.NO_CONTENT);

            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(firstCourseStudent3, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isEqualTo(1);
            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(firstCourseStudent4, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isEqualTo(1);

            var channelParticipants = conversationParticipantRepository.findConversationParticipantsByConversationId(firstCourseChannel1.getId()).stream()
                    .map(ConversationParticipant::getUser).collect(Collectors.toSet());
            assertThat(channelParticipants).contains(firstCourseStudent1, firstCourseStudent3, firstCourseStudent4, firstCourseTutor1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void batchRegister_asEditorOfCourse_shouldReturnNoContent() throws Exception {
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/batch-register",
                    List.of(FIRST_COURSE_STUDENT3_LOGIN, FIRST_COURSE_STUDENT4_LOGIN), HttpStatus.NO_CONTENT);

            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(firstCourseStudent3, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isEqualTo(1);
            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(firstCourseStudent4, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isEqualTo(1);

            var channelParticipants = conversationParticipantRepository.findConversationParticipantsByConversationId(firstCourseChannel1.getId()).stream()
                    .map(ConversationParticipant::getUser).collect(Collectors.toSet());
            assertThat(channelParticipants).contains(firstCourseStudent1, firstCourseStudent3, firstCourseStudent4, firstCourseTutor1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR2_LOGIN, roles = "USER")
        void batchRegister_asTutorOfOtherGroup_shouldReturnForbidden() throws Exception {
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/batch-register",
                    List.of(FIRST_COURSE_STUDENT3_LOGIN, FIRST_COURSE_STUDENT4_LOGIN), HttpStatus.FORBIDDEN);

            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(firstCourseStudent3, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isZero();
            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(firstCourseStudent4, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isZero();
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void batchRegister_asEditorOfOtherCourse_shouldReturnForbidden() throws Exception {
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/batch-register",
                    List.of(FIRST_COURSE_STUDENT3_LOGIN, FIRST_COURSE_STUDENT4_LOGIN), HttpStatus.FORBIDDEN);

            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(firstCourseStudent3, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isZero();
            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(firstCourseStudent4, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isZero();
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void batchRegister_asTutorWithoutExistingGroup_shouldReturnNotFound() throws Exception {
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/-1/batch-register",
                    List.of(FIRST_COURSE_STUDENT3_LOGIN, FIRST_COURSE_STUDENT4_LOGIN), HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void batchRegister_asTutorWithoutMatchingCourse_shouldReturnBadRequest() throws Exception {
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/batch-register",
                    List.of(FIRST_COURSE_STUDENT3_LOGIN, FIRST_COURSE_STUDENT4_LOGIN), HttpStatus.BAD_REQUEST);
        }
    }

    @Nested
    class DeregisterStudentTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void deregisterStudent_asTutorOfGroup_shouldReturnNoContent() throws Exception {
            request.delete("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/deregister/" + FIRST_COURSE_STUDENT1_LOGIN,
                    HttpStatus.NO_CONTENT);

            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(firstCourseStudent1, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isZero();

            var channelParticipants = conversationParticipantRepository.findConversationParticipantsByConversationId(firstCourseChannel1.getId()).stream()
                    .map(ConversationParticipant::getUser).collect(Collectors.toSet());
            assertThat(channelParticipants).contains(firstCourseTutor1);
            assertThat(channelParticipants).doesNotContain(firstCourseStudent1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void deregisterStudent_shouldKeepTheRegistrationsOfOtherStudentsAndGroups() throws Exception {
            tutorialGroupRegistrationTestRepository
                    .save(new TutorialGroupRegistration(firstCourseStudent2, firstCourseTutorialGroup1, TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION));
            tutorialGroupRegistrationTestRepository
                    .save(new TutorialGroupRegistration(firstCourseStudent1, firstCourseTutorialGroup2, TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION));

            request.delete("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/deregister/" + FIRST_COURSE_STUDENT1_LOGIN,
                    HttpStatus.NO_CONTENT);

            assertThat(tutorialGroupRegistrationTestRepository.findAllByTutorialGroup(firstCourseTutorialGroup1)).extracting(TutorialGroupRegistration::getStudent)
                    .containsExactly(firstCourseStudent2);
            assertThat(tutorialGroupRegistrationTestRepository.findAllByTutorialGroup(firstCourseTutorialGroup2)).extracting(TutorialGroupRegistration::getStudent)
                    .containsExactlyInAnyOrder(firstCourseStudent1, firstCourseStudent2);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void deregisterStudent_asEditorOfCourse_shouldReturnNoContent() throws Exception {
            request.delete("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/deregister/" + FIRST_COURSE_STUDENT1_LOGIN,
                    HttpStatus.NO_CONTENT);

            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(firstCourseStudent1, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isZero();

            var channelParticipants = conversationParticipantRepository.findConversationParticipantsByConversationId(firstCourseChannel1.getId()).stream()
                    .map(ConversationParticipant::getUser).collect(Collectors.toSet());
            assertThat(channelParticipants).contains(firstCourseTutor1);
            assertThat(channelParticipants).doesNotContain(firstCourseStudent1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR2_LOGIN, roles = "USER")
        void deregisterStudent_asTutorOfOtherGroup_shouldReturnForbidden() throws Exception {
            request.delete("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/deregister/" + FIRST_COURSE_STUDENT1_LOGIN,
                    HttpStatus.FORBIDDEN);

            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(firstCourseStudent1, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isEqualTo(1);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void deregisterStudent_asEditorOfOtherCourse_shouldReturnForbidden() throws Exception {
            request.delete("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/deregister/" + FIRST_COURSE_STUDENT1_LOGIN,
                    HttpStatus.FORBIDDEN);

            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(firstCourseStudent1, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isEqualTo(1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void deregisterStudent_asTutorWithoutExistingGroup_shouldReturnNotFound() throws Exception {
            request.delete("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/-1/deregister/" + FIRST_COURSE_STUDENT1_LOGIN, HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void deregisterStudent_asTutorWithoutMatchingCourse_shouldReturnBadRequest() throws Exception {
            request.delete(
                    "/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/deregister/" + FIRST_COURSE_STUDENT1_LOGIN,
                    HttpStatus.BAD_REQUEST);
        }

    }

    /** A group loses its tutor when the account of the tutor is deleted. */
    @Nested
    class GroupWithoutTutorTests {

        private String groupPath;

        @BeforeEach
        void removeTutor() {
            firstCourseTutorialGroup1.setTeachingAssistant(null);
            tutorialGroupTestRepository.save(firstCourseTutorialGroup1);
            groupPath = "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId();
        }

        private Set<User> channelMembers() {
            return conversationParticipantRepository.findConversationParticipantsByConversationId(firstCourseChannel1.getId()).stream().map(ConversationParticipant::getUser)
                    .collect(Collectors.toSet());
        }

        @ParameterizedTest
        @ValueSource(strings = { FIRST_COURSE_EDITOR1_LOGIN, FIRST_COURSE_INSTRUCTOR1_LOGIN })
        void batchRegister_asEditorOrInstructor_shouldRegisterAndNotifyStudent(String login) throws Exception {
            userUtilService.changeUser(login);

            request.postWithoutResponseBody(groupPath + "/batch-register", List.of(FIRST_COURSE_STUDENT3_LOGIN), HttpStatus.NO_CONTENT);

            assertThat(tutorialGroupRegistrationTestRepository.findAllByTutorialGroup(firstCourseTutorialGroup1)).extracting(TutorialGroupRegistration::getStudent)
                    .containsExactlyInAnyOrder(firstCourseStudent1, firstCourseStudent3);
            assertThat(channelMembers()).contains(firstCourseStudent1, firstCourseStudent3);
            assertThat(notificationsOf(FIRST_COURSE_STUDENT3_LOGIN)).singleElement()
                    .satisfies(notification -> assertThat(notification.notificationType()).isEqualTo("registeredToTutorialGroupNotification"));
        }

        @ParameterizedTest
        @ValueSource(strings = { FIRST_COURSE_EDITOR1_LOGIN, FIRST_COURSE_INSTRUCTOR1_LOGIN })
        void deregisterStudent_asEditorOrInstructor_shouldDeregisterAndNotifyStudent(String login) throws Exception {
            userUtilService.changeUser(login);

            request.delete(groupPath + "/deregister/" + FIRST_COURSE_STUDENT1_LOGIN, HttpStatus.NO_CONTENT);

            assertThat(tutorialGroupRegistrationTestRepository.findAllByTutorialGroup(firstCourseTutorialGroup1)).isEmpty();
            assertThat(channelMembers()).doesNotContain(firstCourseStudent1);
            assertThat(notificationsOf(FIRST_COURSE_STUDENT1_LOGIN)).singleElement()
                    .satisfies(notification -> assertThat(notification.notificationType()).isEqualTo("deregisteredFromTutorialGroupNotification"));
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void update_shouldAssignAndNotifyNewTutor() throws Exception {
            var update = new CreateOrUpdateTutorialGroupRequestDTO(firstCourseTutorialGroup1.getTitle(), firstCourseTutor2.getId(), "English", false, "Garching", 15,
                    "Information.", null);

            request.putWithoutResponseBody(groupPath, update, HttpStatus.NO_CONTENT);

            var updatedGroup = tutorialGroupTestRepository.findByIdWithTeachingAssistantAndRegistrationsElseThrow(firstCourseTutorialGroup1.getId());
            assertThat(updatedGroup.getTeachingAssistant()).isEqualTo(firstCourseTutor2);
            assertThat(channelMembers()).contains(firstCourseTutor2);
            assertThat(notificationsOf(FIRST_COURSE_TUTOR2_LOGIN)).singleElement()
                    .satisfies(notification -> assertThat(notification.notificationType()).isEqualTo("tutorialGroupAssignedNotification"));
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR2_LOGIN, roles = "USER")
        void changeRegistrations_asTutorOfOtherGroup_shouldReturnForbidden() throws Exception {
            request.postWithoutResponseBody(groupPath + "/batch-register", List.of(FIRST_COURSE_STUDENT3_LOGIN), HttpStatus.FORBIDDEN);
            request.delete(groupPath + "/deregister/" + FIRST_COURSE_STUDENT1_LOGIN, HttpStatus.FORBIDDEN);

            assertThat(tutorialGroupRegistrationTestRepository.findAllByTutorialGroup(firstCourseTutorialGroup1)).extracting(TutorialGroupRegistration::getStudent)
                    .containsExactly(firstCourseStudent1);
        }
    }

    @Nested
    class SearchUnregisteredStudentsTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void searchUnregisteredStudents_asTutorOfGroupWithoutMatchingCourse_shouldReturnNotFound() throws Exception {
            request.getList("/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + firstCourseTutorialGroup1.getId()
                    + "/unregistered-students?loginOrName=student&pageIndex=0&pageSize=10", HttpStatus.NOT_FOUND, TutorialGroupStudentDTO.class);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR2_LOGIN, roles = "USER")
        void searchUnregisteredStudents_asTutorOfOtherGroup_shouldReturnForbidden() throws Exception {
            request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId()
                    + "/unregistered-students?loginOrName=student&pageIndex=0&pageSize=10", HttpStatus.FORBIDDEN, TutorialGroupStudentDTO.class);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void searchUnregisteredStudents_asEditorOfOtherCourse_shouldReturnForbidden() throws Exception {
            request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId()
                    + "/unregistered-students?loginOrName=student&pageIndex=0&pageSize=10", HttpStatus.FORBIDDEN, TutorialGroupStudentDTO.class);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void searchUnregisteredStudents_asTutorOfGroup_shouldReturnStudents() throws Exception {
            var unregisteredStudents = request.getList("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId()
                    + "/unregistered-students?loginOrName=student&pageIndex=0&pageSize=10", HttpStatus.OK, TutorialGroupStudentDTO.class);

            assertThat(unregisteredStudents).extracting(TutorialGroupStudentDTO::login, TutorialGroupStudentDTO::name, TutorialGroupStudentDTO::registrationNumber).containsExactly(
                    tuple(FIRST_COURSE_STUDENT2_LOGIN, FIRST_COURSE_STUDENT2_LOGIN + "First " + FIRST_COURSE_STUDENT2_LOGIN + "Last", null),
                    tuple(FIRST_COURSE_STUDENT3_LOGIN, FIRST_COURSE_STUDENT3_LOGIN + "First " + FIRST_COURSE_STUDENT3_LOGIN + "Last", "3"),
                    tuple(FIRST_COURSE_STUDENT4_LOGIN, FIRST_COURSE_STUDENT4_LOGIN + "First " + FIRST_COURSE_STUDENT4_LOGIN + "Last", "4"));
        }
    }

    @Nested
    class GetRegisteredStudentsTests {

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void getRegisteredStudents_asEditorOfCourseWithoutMatchingCourse_shouldReturnNotFound() throws Exception {
            request.getSet("/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/registered-students",
                    HttpStatus.NOT_FOUND, TutorialGroupStudentDTO.class);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_TUTOR1_LOGIN, roles = "USER")
        void getRegisteredStudents_asTutorOfOtherCourse_shouldReturnForbidden() throws Exception {
            request.getSet("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/registered-students", HttpStatus.FORBIDDEN,
                    TutorialGroupStudentDTO.class);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void getRegisteredStudents_asTutorOfCourse_shouldReturnOk() throws Exception {
            var registeredStudents = request.getSet(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/registered-students", HttpStatus.OK,
                    TutorialGroupStudentDTO.class);

            assertThat(registeredStudents).extracting(TutorialGroupStudentDTO::login, TutorialGroupStudentDTO::name, TutorialGroupStudentDTO::registrationNumber)
                    .containsExactlyInAnyOrder(tuple(FIRST_COURSE_STUDENT1_LOGIN, FIRST_COURSE_STUDENT1_LOGIN + "First " + FIRST_COURSE_STUDENT1_LOGIN + "Last", null));
        }
    }

    @Nested
    class ImportRegistrationsTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void importRegistrations_asInstructorOfCourseWithoutExistingGroup_shouldReturnNotFound() throws Exception {
            request.postListWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/-1/import-registrations",
                    List.of(new TutorialGroupStudentImportDataDTO(FIRST_COURSE_STUDENT3_LOGIN, null)), TutorialGroupStudentImportDataDTO.class, HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void importRegistrations_asInstructorOfCourseWithoutMatchingCourse_shouldReturnBadRequest() throws Exception {
            request.postListWithResponseBody("/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/import-registrations",
                    List.of(new TutorialGroupStudentImportDataDTO(FIRST_COURSE_STUDENT3_LOGIN, null)), TutorialGroupStudentImportDataDTO.class, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void importRegistrations_asInstructorOfOtherCourse_shouldReturnForbidden() throws Exception {
            request.postListWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/import-registrations",
                    List.of(new TutorialGroupStudentImportDataDTO(FIRST_COURSE_STUDENT3_LOGIN, null)), TutorialGroupStudentImportDataDTO.class, HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void importRegistrations_asInstructorOfCourse_shouldReturnOk() throws Exception {
            var existingStudentDto = new TutorialGroupStudentImportDataDTO(FIRST_COURSE_STUDENT3_LOGIN, null);
            var notFoundStudentDto = new TutorialGroupStudentImportDataDTO("doesNotExist", null);
            var importDtos = List.of(existingStudentDto, notFoundStudentDto);

            var notFoundStudents = request.postListWithResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/import-registrations", importDtos,
                    TutorialGroupStudentImportDataDTO.class, HttpStatus.OK);

            assertThat(notFoundStudents).containsExactly(notFoundStudentDto);
            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(firstCourseStudent3, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isEqualTo(1);

            var channelParticipants = conversationParticipantRepository.findConversationParticipantsByConversationId(firstCourseChannel1.getId()).stream()
                    .map(ConversationParticipant::getUser).collect(Collectors.toSet());
            assertThat(channelParticipants).contains(firstCourseStudent1, firstCourseStudent3, firstCourseTutor1);
        }
    }

    @Nested
    class ImportAndExportTutorialGroupsTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void jsonExportOnlyReadsRegistrationsWhenRequested() {
            tutorialGroupUtilService.createAndSaveTutorialGroup(exampleCourseId, "Empty", null, 10, false, null, "ENGLISH", firstCourseTutor1, Set.of());
            tutorialGroupUtilService.createAndSaveTutorialGroup(exampleCourseId, "Pair", null, 10, false, null, "ENGLISH", firstCourseTutor1,
                    Set.of(firstCourseStudent3, firstCourseStudent4));
            var groups = assertThatDb(() -> tutorialGroupService.exportTutorialGroupInformation(exampleCourseId, List.of("Title", "Day of Week", "Location")))
                    .hasBeenCalledTimes(1);
            assertThat(groups).extracting(TutorialGroupExportDataDTO::title).containsExactly("Empty", "Pair", "TG Mo 13", "TG Tue 13");
            assertThat(queryInterceptor.getStatements().getFirst()).doesNotContain("tutorial_group_registration");
            assertThat(groups).allSatisfy(group -> {
                assertThat(group.students()).isNull();
                assertThat(group.id()).isNull();
            });
            assertThat(groups.get(2).dayOfWeek()).isEqualTo("Monday");
            assertThat(groups.get(2).location()).isEqualTo("01.05.13");
            assertThat(groups.getLast().dayOfWeek()).isEqualTo("None");
            assertThat(groups.getLast().location()).isEmpty();

            var withStudents = assertThatDb(() -> tutorialGroupService.exportTutorialGroupInformation(exampleCourseId, List.of("Title", "Students"))).hasBeenCalledTimes(1);
            assertThat(withStudents.getFirst().students()).isEmpty();
            assertThat(withStudents).extracting(TutorialGroupExportDataDTO::title).containsExactly("Empty", "Pair", "TG Mo 13", "TG Tue 13");
            assertThat(withStudents.get(1).students()).extracting(student -> student.firstName()).containsExactlyInAnyOrder(firstCourseStudent3.getFirstName(),
                    firstCourseStudent4.getFirstName());
            assertThat(withStudents.get(2).students()).singleElement().satisfies(student -> {
                assertThat(student.firstName()).isEqualTo(firstCourseStudent1.getFirstName());
                assertThat(student.lastName()).isEqualTo(firstCourseStudent1.getLastName());
            });
            assertThat(withStudents.getLast().students()).singleElement().satisfies(student -> assertThat(student.firstName()).isEqualTo(firstCourseStudent2.getFirstName()));
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void importTutorialGroupsWithRegistrations_shouldWorkAsExpected() throws Exception {
            assertUserIsRegisteredInTutorialWithTitle(firstCourseTutorialGroup1.getTitle(), firstCourseStudent1);
            assertUserIsRegisteredInTutorialWithTitle(firstCourseTutorialGroup2.getTitle(), firstCourseStudent2);
            assertUserIsNotRegisteredInATutorialGroup(firstCourseStudent3);
            assertUserIsNotRegisteredInATutorialGroup(firstCourseStudent4);

            var freshTitle = "fresh-group";
            assertTutorialWithTitleDoesNotExistInDb(freshTitle);

            // from existing group to existing group
            var firstImport = new TutorialGroupImportDataDTO(firstCourseTutorialGroup2.getTitle(),
                    new StudentDTO(firstCourseStudent1.getLogin(), firstCourseStudent1.getFirstName(), firstCourseStudent1.getLastName(), "", ""), null, null, null, null, null);

            // from no group to existing group
            var secondImport = new TutorialGroupImportDataDTO(firstCourseTutorialGroup1.getTitle(), new StudentDTO("", firstCourseStudent3.getFirstName(),
                    firstCourseStudent3.getLastName(), firstCourseStudent3.getRegistrationNumber(), firstCourseStudent3.getEmail()), null, null, null, null, null);

            // from no group to fresh group
            var thirdImport = new TutorialGroupImportDataDTO(freshTitle, new StudentDTO(firstCourseStudent4), null, null, null, null, null);

            // from existing group to fresh group
            var fourthImport = new TutorialGroupImportDataDTO(freshTitle, new StudentDTO(firstCourseStudent2), null, null, null, null, null);

            queryInterceptor.startQueryCount();
            var importResult = request.postListWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/import",
                    List.of(firstImport, secondImport, thirdImport, fourthImport), TutorialGroupImportDataDTO.class, HttpStatus.OK);

            var statements = queryInterceptor.getStatements();
            assertThat(statements).filteredOn(sql -> !sql.contains(" from lti_platform_configuration ")).hasSizeLessThanOrEqualTo(90);
            // Membership broadcasts also fetch the group's title. Only the initial lookup should load group entities.
            assertThat(statements).filteredOn(sql -> sql.contains(" from tutorial_group ") && sql.contains(".additional_information")).hasSize(1);
            assertThat(statements).filteredOn(sql -> sql.contains(" from tutorial_group_schedule ")).hasSizeLessThanOrEqualTo(2);
            assertThat(statements).noneMatch(sql -> sql.contains(" from tutorial_group_registration ") && sql.contains(".tutorial_group_id=?"));
            assertThat(importResult).hasSize(4);
            assertThat(importResult.stream().map(TutorialGroupImportDataDTO::importSuccessful)).allMatch(Boolean.TRUE::equals);
            assertThat(importResult.stream().map(TutorialGroupImportDataDTO::error)).allMatch(Objects::isNull);
            assertThat(importResult).containsExactlyInAnyOrder(firstImport, secondImport, thirdImport, fourthImport);

            assertUserIsRegisteredInTutorialWithTitle(firstCourseTutorialGroup2.getTitle(), firstCourseStudent1);
            assertUserIsRegisteredInTutorialWithTitle(firstCourseTutorialGroup1.getTitle(), firstCourseStudent3);
            assertImportedTutorialGroupWithTitleInDb(freshTitle, Set.of(firstCourseStudent2, firstCourseStudent4), FIRST_COURSE_INSTRUCTOR1_LOGIN);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_EDITOR1_LOGIN, roles = "USER")
        void importTutorialGroupsWithRegistrations_asEditor_shouldCreateTutorialGroup() throws Exception {
            var freshTitle = "editor-import";
            assertTutorialWithTitleDoesNotExistInDb(freshTitle);
            var registration = new TutorialGroupImportDataDTO(freshTitle, new StudentDTO(firstCourseStudent4), null, null, null, null, null);

            var importResult = request.postListWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/import", List.of(registration),
                    TutorialGroupImportDataDTO.class, HttpStatus.OK);

            assertThat(importResult).hasSize(1);
            assertThat(importResult.getFirst().importSuccessful()).isTrue();
            assertImportedTutorialGroupWithTitleInDb(freshTitle, Set.of(firstCourseStudent4), FIRST_COURSE_EDITOR1_LOGIN);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void importTutorialGroupsWithRegistrations_asTutor_shouldReturnForbidden() throws Exception {
            var registration = new TutorialGroupImportDataDTO("tutor-import", new StudentDTO(firstCourseStudent4), null, null, null, null, null);
            request.postListWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/import", List.of(registration), TutorialGroupImportDataDTO.class,
                    HttpStatus.FORBIDDEN);
            assertTutorialWithTitleDoesNotExistInDb("tutor-import");
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void importTutorialGroupsWithRegistrations_withoutTitle_shouldNotCreateTutorialGroup() throws Exception {
            assertUserIsRegisteredInTutorialWithTitle(firstCourseTutorialGroup1.getTitle(), firstCourseStudent1);

            var emptyTitle = "";
            var registration = new TutorialGroupImportDataDTO(emptyTitle, new StudentDTO(firstCourseStudent1), null, null, null, null, null);

            var importResult = request.postListWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/import", List.of(registration),
                    TutorialGroupImportDataDTO.class, HttpStatus.OK);

            assertThat(importResult).hasSize(1);
            assertTutorialWithTitleDoesNotExistInDb(emptyTitle);
            assertThat(importResult.getFirst().importSuccessful()).isFalse();
            assertThat(importResult.getFirst().error()).isEqualTo(TutorialGroupImportErrors.NO_TITLE);
            assertUserIsRegisteredInTutorialWithTitle(firstCourseTutorialGroup1.getTitle(), firstCourseStudent1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void importTutorialGroupsWithRegistrations_titleButNonExistingStudent_shouldStillCreateTutorialGroupButNoRegistration() throws Exception {
            var freshTitle = "missing-student";
            var registration = new TutorialGroupImportDataDTO(freshTitle, new StudentDTO("notExisting", "firstName", "lastName", "", ""), null, null, null, null, null);
            assertTutorialWithTitleDoesNotExistInDb(freshTitle);

            var importResult = request.postListWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/import", List.of(registration),
                    TutorialGroupImportDataDTO.class, HttpStatus.OK);

            assertImportedTutorialGroupWithTitleInDb(freshTitle, Set.of(), FIRST_COURSE_INSTRUCTOR1_LOGIN);
            assertThat(importResult).hasSize(1);
            assertThat(importResult.getFirst().importSuccessful()).isFalse();
            assertThat(importResult.getFirst().error()).isEqualTo(TutorialGroupImportErrors.NO_USER_FOUND);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void importTutorialGroupsWithRegistrations_titleButSameStudentToMultipleGroups_shouldStillCreateTutorialGroupsButNoRegistration() throws Exception {
            var freshTitleOne = "duplicate-group-1";
            var freshTitleTwo = "duplicate-group-2";

            assertUserIsRegisteredInTutorialWithTitle(firstCourseTutorialGroup1.getTitle(), firstCourseStudent1);
            assertUserIsNotRegisteredInATutorialGroup(firstCourseStudent3);

            var reg1 = new TutorialGroupImportDataDTO(freshTitleOne, new StudentDTO(firstCourseStudent1), null, null, null, null, null);
            var reg2 = new TutorialGroupImportDataDTO(freshTitleTwo, new StudentDTO(firstCourseStudent1), null, null, null, null, null);
            var reg3 = new TutorialGroupImportDataDTO(freshTitleOne, new StudentDTO(firstCourseStudent3), null, null, null, null, null);
            var reg4 = new TutorialGroupImportDataDTO(freshTitleTwo, new StudentDTO(firstCourseStudent3), null, null, null, null, null);

            var importResult = request.postListWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/import", List.of(reg1, reg2, reg3, reg4),
                    TutorialGroupImportDataDTO.class, HttpStatus.OK);

            assertImportedTutorialGroupWithTitleInDb(freshTitleOne, Set.of(), FIRST_COURSE_INSTRUCTOR1_LOGIN);
            assertImportedTutorialGroupWithTitleInDb(freshTitleTwo, Set.of(), FIRST_COURSE_INSTRUCTOR1_LOGIN);
            assertThat(importResult).hasSize(4);
            assertThat(importResult.stream().map(TutorialGroupImportDataDTO::importSuccessful)).allMatch(Boolean.FALSE::equals);
            assertThat(importResult.stream().map(TutorialGroupImportDataDTO::error)).allMatch(TutorialGroupImportErrors.MULTIPLE_REGISTRATIONS::equals);
            assertThat(importResult).containsExactlyInAnyOrder(reg1, reg2, reg3, reg4);

            assertUserIsRegisteredInTutorialWithTitle(firstCourseTutorialGroup1.getTitle(), firstCourseStudent1);
            assertUserIsNotRegisteredInATutorialGroup(firstCourseStudent3);

            asserTutorialGroupChannelIsCorrectlyConfigured(firstCourseTutorialGroup1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void testCSVContentWithSampleData() throws Exception {
            tutorialGroupUtilService.createTutorialGroup(exampleCourseId, "SampleTitle1", "SampleCampus1", 10, false, "SampleInfo1", "ENGLISH", firstCourseTutor1,
                    Set.of(firstCourseStudent1));
            tutorialGroupUtilService.createTutorialGroup(exampleCourseId, "SampleTitle2", "SampleCampus2", 20, true, "SampleInfo2", "GERMAN", firstCourseTutor1,
                    Set.of(firstCourseStudent2));

            var params = new LinkedMultiValueMap<String, String>();
            params.add("fields", "ID,Title,Campus,Language,Capacity,IsOnline");
            String url = UriComponentsBuilder.fromPath("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/export/csv").queryParams(params).toUriString();
            String csvContent = request.get(url, HttpStatus.OK, String.class);

            assertThat(csvContent).contains("ID,Title,Campus,Language,Capacity,IsOnline");
            assertThat(csvContent).contains("SampleTitle1,SampleInfo1,ENGLISH,10");
            assertThat(csvContent).contains("SampleTitle2,SampleInfo2,GERMAN,20");
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void testExportTutorialGroupsToJSON() throws Exception {
            var params = new LinkedMultiValueMap<String, String>();
            params.add("fields", "ID,Title,Campus,Language");
            String url = UriComponentsBuilder.fromPath("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/export/json").queryParams(params).toUriString();
            String jsonResponse = request.get(url, HttpStatus.OK, String.class);

            assertThat(jsonResponse).contains("id");
            assertThat(jsonResponse).contains("title");
            assertThat(jsonResponse).contains("campus");
            assertThat(jsonResponse).contains("language");
            assertThat(jsonResponse).contains("TG Mo 13");
            assertThat(jsonResponse).contains("TG Tue 13");
            assertThat(jsonResponse).contains("Garching");
            assertThat(jsonResponse).contains("ENGLISH");
            assertThat(jsonResponse).contains("GERMAN");
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void testExportTutorialGroupsToCSVWithAllFields() throws Exception {
            var params = new LinkedMultiValueMap<String, String>();
            params.add("fields", "ID,Title,Campus,Language,Additional Information,Capacity,Is Online,Day of Week,Start Time,End Time,Location,Students");
            String url = UriComponentsBuilder.fromPath("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/export/csv").queryParams(params).toUriString();
            String csvContent = request.get(url, HttpStatus.OK, String.class);

            assertThat(csvContent).contains(
                    "ID,Title,Campus,Language,Additional Information,Capacity,Is Online,Day of Week,Start Time,End Time,Location,Registration Number,First Name,Last Name");
            assertThat(csvContent).contains("TG Mo 13");
            assertThat(csvContent).contains("TG Tue 13");
            assertThat(csvContent).contains("Garching");
            assertThat(csvContent).contains("ENGLISH");
            assertThat(csvContent).contains("GERMAN");
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void testJSONContentWithSampleData() throws Exception {
            tutorialGroupUtilService.createTutorialGroup(exampleCourseId, "SampleTitle1", "SampleCampus1", 10, false, "SampleInfo1", "ENGLISH", firstCourseTutor1,
                    Set.of(firstCourseStudent1));
            tutorialGroupUtilService.createTutorialGroup(exampleCourseId, "SampleTitle2", "SampleCampus2", 20, true, "SampleInfo2", "GERMAN", firstCourseTutor1,
                    Set.of(firstCourseStudent2));

            var params = new LinkedMultiValueMap<String, String>();
            params.add("fields", "ID,Title,Campus,Language,Capacity,Is Online");
            String url = UriComponentsBuilder.fromPath("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/export/json").queryParams(params).toUriString();
            String jsonResponse = request.get(url, HttpStatus.OK, String.class);

            assertThat(jsonResponse).contains("id");
            assertThat(jsonResponse).contains("title");
            assertThat(jsonResponse).contains("campus");
            assertThat(jsonResponse).contains("language");
            assertThat(jsonResponse).contains("capacity");
            assertThat(jsonResponse).contains("isOnline");
            assertThat(jsonResponse).contains("SampleTitle1");
            assertThat(jsonResponse).contains("SampleInfo1");
            assertThat(jsonResponse).contains("ENGLISH");
            assertThat(jsonResponse).contains("10");
            assertThat(jsonResponse).contains("SampleTitle2");
            assertThat(jsonResponse).contains("SampleInfo2");
            assertThat(jsonResponse).contains("GERMAN");
            assertThat(jsonResponse).contains("20");
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void testExportTutorialGroupsToJSONWithAllFields() throws Exception {
            var params = new LinkedMultiValueMap<String, String>();
            params.add("fields", "ID,Title,Campus,Language,Additional Information,Capacity,Is Online,Day of Week,Start Time,End Time,Location,Students");
            String url = UriComponentsBuilder.fromPath("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/export/json").queryParams(params).toUriString();
            String jsonResponse = request.get(url, HttpStatus.OK, String.class);

            assertThat(jsonResponse).contains("id");
            assertThat(jsonResponse).contains("title");
            assertThat(jsonResponse).contains("campus");
            assertThat(jsonResponse).contains("language");
            assertThat(jsonResponse).contains("additionalInformation");
            assertThat(jsonResponse).contains("capacity");
            assertThat(jsonResponse).contains("isOnline");
            assertThat(jsonResponse).contains("dayOfWeek");
            assertThat(jsonResponse).contains("startTime");
            assertThat(jsonResponse).contains("endTime");
            assertThat(jsonResponse).contains("location");
            assertThat(jsonResponse).contains("students");
            assertThat(jsonResponse).contains("TG Mo 13");
            assertThat(jsonResponse).contains("TG Tue 13");
            assertThat(jsonResponse).contains("Garching");
            assertThat(jsonResponse).contains("ENGLISH");
            assertThat(jsonResponse).contains("GERMAN");
            assertThat(jsonResponse).contains("SampleInfo1");
            assertThat(jsonResponse).contains("SampleInfo2");
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void testJSONContentWithSampleDataIncludingOptionalFields() throws Exception {
            tutorialGroupUtilService.createTutorialGroup(exampleCourseId, "SampleTitle1", "SampleCampus1", 10, false, "SampleInfo1", "ENGLISH", firstCourseTutor1,
                    Set.of(firstCourseStudent1));
            tutorialGroupUtilService.createTutorialGroup(exampleCourseId, "SampleTitle2", "SampleCampus2", 20, true, "SampleInfo2", "GERMAN", firstCourseTutor1,
                    Set.of(firstCourseStudent2));

            var params = new LinkedMultiValueMap<String, String>();
            params.add("fields", "ID,Title,Campus,Language,Additional Information,Capacity,Is Online,Day of Week,Start Time,End Time,Location,Students");
            String url = UriComponentsBuilder.fromPath("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/export/json").queryParams(params).toUriString();
            List<TutorialGroupExportDataDTO> exportData = request.getList(url, HttpStatus.OK, TutorialGroupExportDataDTO.class);

            assertThat(exportData).isNotEmpty();

            // createTutorialGroup signature: (courseId, title, additionalInformation, capacity, isOnline, campus, language, tutor, students)
            // Verify sample group 1
            assertThat(exportData).anySatisfy(dto -> {
                assertThat(dto.title()).isEqualTo("SampleTitle1");
                assertThat(dto.additionalInformation()).isEqualTo("SampleCampus1");
                assertThat(dto.campus()).isEqualTo("SampleInfo1");
                assertThat(dto.language()).isEqualTo("ENGLISH");
                assertThat(dto.capacity()).isEqualTo(10);
                assertThat(dto.isOnline()).isFalse();
                assertThat(dto.dayOfWeek()).isEqualTo("None");
                assertThat(dto.students()).isNotEmpty();
            });

            // Verify sample group 2
            assertThat(exportData).anySatisfy(dto -> {
                assertThat(dto.title()).isEqualTo("SampleTitle2");
                assertThat(dto.additionalInformation()).isEqualTo("SampleCampus2");
                assertThat(dto.campus()).isEqualTo("SampleInfo2");
                assertThat(dto.language()).isEqualTo("GERMAN");
                assertThat(dto.capacity()).isEqualTo(20);
                assertThat(dto.isOnline()).isTrue();
                assertThat(dto.dayOfWeek()).isEqualTo("None");
                assertThat(dto.students()).isNotEmpty();
            });
        }

        private void assertUserIsRegisteredInTutorialWithTitle(String title, User user) {
            var tutorialGroup = tutorialGroupTestRepository.findAllByCourseId(exampleCourseId).stream().filter(group -> title.equals(group.getTitle())).findFirst().orElseThrow();
            var registeredUsers = tutorialGroupRegistrationTestRepository.findAllByTutorialGroupAndType(tutorialGroup, TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)
                    .stream().map(registration -> registration.getStudent().getId()).collect(Collectors.toSet());
            assertThat(registeredUsers).contains(user.getId());
        }

        private void assertUserIsNotRegisteredInATutorialGroup(User user) {
            assertThat(tutorialGroupRegistrationTestRepository.countByStudentAndTutorialGroupCourseIdAndType(user, exampleCourseId,
                    TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)).isZero();
        }

        private void assertTutorialWithTitleDoesNotExistInDb(String title) {
            assertThat(tutorialGroupTestRepository.findAllByCourseId(exampleCourseId).stream().noneMatch(group -> title.equals(group.getTitle()))).isTrue();
        }

        private void assertImportedTutorialGroupWithTitleInDb(String title, Set<User> expectedStudents, String expectedTutorLogin) {
            var tutorialGroup = tutorialGroupTestRepository.findAllByCourseId(exampleCourseId).stream().filter(group -> title.equals(group.getTitle())).findFirst().orElseThrow();
            assertThat(tutorialGroup.getTeachingAssistant()).isNotNull();
            assertThat(tutorialGroup.getTeachingAssistant().getLogin()).isEqualTo(expectedTutorLogin);
            var registeredStudents = tutorialGroupRegistrationTestRepository.findAllByTutorialGroupAndType(tutorialGroup, TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION)
                    .stream().map(registration -> registration.getStudent().getId()).collect(Collectors.toSet());
            assertThat(registeredStudents).containsExactlyInAnyOrderElementsOf(expectedStudents.stream().map(User::getId).collect(Collectors.toSet()));
        }
    }

    @Nested
    class RegistrationDateTests {

        private Set<TutorialGroupStudentDTO> registeredStudentsOf(TutorialGroup tutorialGroup) throws Exception {
            return request.getSet("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + tutorialGroup.getId() + "/registered-students", HttpStatus.OK,
                    TutorialGroupStudentDTO.class);
        }

        private Instant registrationDateOf(TutorialGroup tutorialGroup, User student) throws Exception {
            return registeredStudentsOf(tutorialGroup).stream().filter(dto -> dto.login().equals(student.getLogin())).findFirst().orElseThrow().registrationDate();
        }

        private void importIntoGroup(TutorialGroup tutorialGroup, User student) throws Exception {
            var registration = new TutorialGroupImportDataDTO(tutorialGroup.getTitle(), new StudentDTO(student), null, null, null, null, null);
            request.postListWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/import", List.of(registration), TutorialGroupImportDataDTO.class,
                    HttpStatus.OK);
        }

        private Set<User> channelMembers(Channel channel) {
            return conversationParticipantRepository.findConversationParticipantsByConversationId(channel.getId()).stream().map(ConversationParticipant::getUser)
                    .collect(Collectors.toSet());
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void batchRegister_shouldRecordTheRegistrationDate() throws Exception {
            Instant before = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/batch-register",
                    List.of(FIRST_COURSE_STUDENT3_LOGIN), HttpStatus.NO_CONTENT);
            Instant after = Instant.now();

            assertThat(registrationDateOf(firstCourseTutorialGroup1, firstCourseStudent3)).isBetween(before, after);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void importRegistrations_shouldRecordTheRegistrationDate() throws Exception {
            Instant before = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            request.postListWithResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/import-registrations",
                    List.of(new TutorialGroupStudentImportDataDTO(FIRST_COURSE_STUDENT3_LOGIN, null)), TutorialGroupStudentImportDataDTO.class, HttpStatus.OK);
            Instant after = Instant.now();

            assertThat(registrationDateOf(firstCourseTutorialGroup1, firstCourseStudent3)).isBetween(before, after);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void importTutorialGroups_studentStayingInTheirGroup_shouldKeepRegistrationDateAndChannelMembership() throws Exception {
            Instant originalDate = registrationDateOf(firstCourseTutorialGroup1, firstCourseStudent1);
            assertThat(originalDate).isNotNull();

            importIntoGroup(firstCourseTutorialGroup1, firstCourseStudent1);

            assertThat(registrationDateOf(firstCourseTutorialGroup1, firstCourseStudent1)).isEqualTo(originalDate);
            assertThat(channelMembers(firstCourseChannel1)).contains(firstCourseStudent1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void importTutorialGroups_studentMovingToAnotherGroup_shouldGetNewRegistrationDateAndLeaveOldChannel() throws Exception {
            Instant before = Instant.now().truncatedTo(ChronoUnit.MILLIS);

            importIntoGroup(firstCourseTutorialGroup2, firstCourseStudent1);

            assertThat(registeredStudentsOf(firstCourseTutorialGroup1)).extracting(TutorialGroupStudentDTO::login).doesNotContain(FIRST_COURSE_STUDENT1_LOGIN);
            assertThat(registrationDateOf(firstCourseTutorialGroup2, firstCourseStudent1)).isAfterOrEqualTo(before);
            assertThat(channelMembers(firstCourseChannel1)).doesNotContain(firstCourseStudent1);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_INSTRUCTOR1_LOGIN, roles = "USER")
        void importTutorialGroups_newStudent_shouldRecordTheRegistrationDate() throws Exception {
            Instant before = Instant.now().truncatedTo(ChronoUnit.MILLIS);

            importIntoGroup(firstCourseTutorialGroup2, firstCourseStudent3);

            assertThat(registrationDateOf(firstCourseTutorialGroup2, firstCourseStudent3)).isAfterOrEqualTo(before);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void getRegisteredStudents_registrationWithoutDate_shouldOmitTheRegistrationDate() throws Exception {
            tutorialGroupRegistrationTestRepository.clearRegistrationDate(firstCourseTutorialGroup1.getId(), firstCourseStudent1.getId());

            String response = request.get("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/registered-students",
                    HttpStatus.OK, String.class);

            assertThat(response).contains(FIRST_COURSE_STUDENT1_LOGIN).doesNotContain("registrationDate");
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void searchUnregisteredStudents_shouldNotContainARegistrationDate() throws Exception {
            String response = request.get("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId()
                    + "/unregistered-students?loginOrName=student&pageIndex=0&pageSize=10", HttpStatus.OK, String.class);

            assertThat(response).contains(FIRST_COURSE_STUDENT3_LOGIN).doesNotContain("registrationDate");
        }
    }
}
