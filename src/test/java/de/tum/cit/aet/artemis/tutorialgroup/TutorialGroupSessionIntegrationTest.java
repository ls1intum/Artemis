package de.tum.cit.aet.artemis.tutorialgroup;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.notification.dto.payload.TutorialGroupSessionCancelledPayloadDTO;
import de.tum.cit.aet.artemis.notification.dto.payload.TutorialGroupSessionReactivatedPayloadDTO;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroup;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupRegistration;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupRegistrationType;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupSession;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupSessionStatus;
import de.tum.cit.aet.artemis.tutorialgroup.dto.CreateOrUpdateTutorialGroupSessionRequestDTO;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupSessionDTO;

class TutorialGroupSessionIntegrationTest extends AbstractTutorialGroupIntegrationTest {

    @Override
    String getTestPrefix() {
        return TEST_PREFIX;
    }

    private static final String TEST_PREFIX = "tutorialgroupsession";

    private static final LocalTime SESSION_START_10_00 = LocalTime.of(10, 0);

    private static final LocalTime SESSION_END_12_00 = LocalTime.of(12, 0);

    private static final String SESSION_LOCATION = "01.05.12";

    private TutorialGroup firstCourseTutorialGroup1;

    private List<TutorialGroupSession> firstCourseTutorialGroup1Sessions;

    private TutorialGroup secondCourseTutorialGroup1;

    private List<TutorialGroupSession> secondCourseTutorialGroup1Sessions;

    @BeforeEach
    @Override
    void setupTestScenario() {
        super.setupTestScenario();

        UsersInCourseOne usersInCourseOne = createAndSaveUsersInCourseOneData();
        var firstCourseTutor1 = usersInCourseOne.tutor1();
        var firstCourseStudent1 = usersInCourseOne.student1();

        TutorialGroupOneInCourseOneData tutorialGroupOneInCourseOneData = createAndSaveTutorialGroupOneInCourseOneData(firstCourseTutor1, firstCourseStudent1);
        firstCourseTutorialGroup1 = tutorialGroupOneInCourseOneData.group();
        firstCourseTutorialGroup1Sessions = tutorialGroupOneInCourseOneData.sessions();

        UsersInCourseTwo usersInCourseTwo = createAndSaveUsersInCourseTwoData();
        User secondCourseTutor1 = usersInCourseTwo.tutor();

        TutorialGroupOneInCourseTwoData tutorialGroupOneInCourseTwoData = createAndSaveTutorialGroupOneInCourseTwoData(secondCourseTutor1);
        secondCourseTutorialGroup1 = tutorialGroupOneInCourseTwoData.group();
        secondCourseTutorialGroup1Sessions = tutorialGroupOneInCourseTwoData.sessions();
    }

    @Nested
    class CreateSessionTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void createSession_asTutorOfGroupWithoutExistingGroup_shouldReturnNotFound() throws Exception {
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/-1/sessions", tutorialGroupSessionDTO, HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR2_LOGIN, roles = "USER")
        void createSession_asTutorOfOtherGroup_shouldReturnAccessForbidden() throws Exception {
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions",
                    tutorialGroupSessionDTO, HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void createSession_asEditorOfOtherCourse_shouldReturnAccessForbidden() throws Exception {
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions",
                    tutorialGroupSessionDTO, HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void createSession_asTutorOfGroupWithSessionWithStartNotBeforeEnd_shouldReturnBadRequest() throws Exception {
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_END_12_00,
                    SESSION_START_10_00, SESSION_LOCATION, null);
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions",
                    tutorialGroupSessionDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_TUTOR1_LOGIN, roles = "USER")
        void createSession_asTutorOfGroupWithoutConfiguration_shouldReturnBadRequest() throws Exception {
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + secondCourseTutorialGroup1.getId() + "/sessions",
                    tutorialGroupSessionDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void createSession_asTutorOfGroupWithoutTimeZone_shouldReturnBadRequest() throws Exception {
            Course course = courseRepository.findByIdElseThrow(exampleCourseId);
            course.setTimeZone(null);
            courseRepository.save(course);

            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions",
                    tutorialGroupSessionDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void createSession_asTutorOfGroupWithInvalidTimeZone_shouldReturnBadRequest() throws Exception {
            Course course = courseRepository.findByIdElseThrow(exampleCourseId);
            course.setTimeZone("Invalid/Zone");
            courseRepository.save(course);

            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions",
                    tutorialGroupSessionDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_TUTOR1_LOGIN, roles = "USER")
        void createSession_asTutorOfGroupWithNonMatchingCourse_shouldReturnForbidden() throws Exception {
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + secondCourseTutorialGroup1.getId() + "/sessions",
                    tutorialGroupSessionDTO, HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_TUTOR1_LOGIN, roles = "USER")
        void createSession_asTutorOfGroupWithNonMatchingTutorialGroup_shouldReturnForbidden() throws Exception {
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + secondCourseTutorialGroup1.getId() + "/sessions",
                    tutorialGroupSessionDTO, HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void createSession_asTutorOfGroupWithOverlappingSession_shouldReturnBadRequest() throws Exception {
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_AUGUST_MONDAY, LocalTime.of(13, 30),
                    LocalTime.of(14, 30), SESSION_LOCATION, null);
            request.postWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions",
                    tutorialGroupSessionDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void createSession_asTutorOfGroupWithoutOverlappingFreePeriod_shouldReturnCreated() throws Exception {
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            TutorialGroupSessionDTO sessionDTO = request.postWithResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions", tutorialGroupSessionDTO,
                    TutorialGroupSessionDTO.class, HttpStatus.CREATED);

            assertThat(sessionDTO.id()).isNotNull();
            assertThat(sessionDTO.start()).isEqualTo(getExampleSessionStartOnDate(FIRST_SEPTEMBER_MONDAY));
            assertThat(sessionDTO.end()).isEqualTo(getExampleSessionEndOnDate(FIRST_SEPTEMBER_MONDAY));
            assertThat(sessionDTO.location()).isEqualTo(SESSION_LOCATION);
            assertThat(sessionDTO.isCancelled()).isFalse();
            assertThat(sessionDTO.locationChanged()).isTrue();
            assertThat(sessionDTO.timeChanged()).isTrue();
            assertThat(sessionDTO.dateChanged()).isFalse();
            assertThat(sessionDTO.attendanceCount()).isNull();
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void createSession_asTutorOfGroupWithOverlappingFreePeriod_shouldReturnCreated() throws Exception {
            tutorialGroupUtilService.addTutorialGroupFreePeriod(exampleConfigurationId, FIRST_SEPTEMBER_MONDAY_10_00, FIRST_SEPTEMBER_MONDAY_12_00, "Holiday");
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            TutorialGroupSessionDTO sessionDTO = request.postWithResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions", tutorialGroupSessionDTO,
                    TutorialGroupSessionDTO.class, HttpStatus.CREATED);

            assertThat(sessionDTO.id()).isNotNull();
            assertThat(sessionDTO.start()).isEqualTo(getExampleSessionStartOnDate(FIRST_SEPTEMBER_MONDAY));
            assertThat(sessionDTO.end()).isEqualTo(getExampleSessionEndOnDate(FIRST_SEPTEMBER_MONDAY));
            assertThat(sessionDTO.location()).isEqualTo(SESSION_LOCATION);
            assertThat(sessionDTO.isCancelled()).isTrue();
            assertThat(sessionDTO.locationChanged()).isTrue();
            assertThat(sessionDTO.timeChanged()).isTrue();
            assertThat(sessionDTO.dateChanged()).isFalse();
            assertThat(sessionDTO.attendanceCount()).isNull();
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void createSession_directlyAfterFreePeriod_shouldNotCancelSession() throws Exception {
            tutorialGroupUtilService.addTutorialGroupFreePeriod(exampleConfigurationId, FIRST_SEPTEMBER_MONDAY_00_00, FIRST_SEPTEMBER_MONDAY_10_00, "Holiday");
            var newSession = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00, SESSION_END_12_00, SESSION_LOCATION, null);

            var createdSession = request.postWithResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions", newSession,
                    TutorialGroupSessionDTO.class, HttpStatus.CREATED);

            assertThat(createdSession.isCancelled()).isFalse();
        }
    }

    @Nested
    class UpdateSessionTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void updateSession_asTutorOfGroupWithoutExistingGroup_shouldReturnNotFound() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/-1/sessions/" + session.getId(), tutorialGroupSessionDTO,
                    HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR2_LOGIN, roles = "USER")
        void updateSession_asTutorOfOtherGroup_shouldReturnAccessForbidden() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.putWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    tutorialGroupSessionDTO, HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void updateSession_asEditorOfOtherCourse_shouldReturnAccessForbidden() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.putWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    tutorialGroupSessionDTO, HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void updateSession_asTutorOfGroupWithoutExistingSession_shouldReturnNotFound() throws Exception {
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.putWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/-1",
                    tutorialGroupSessionDTO, HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_TUTOR1_LOGIN, roles = "USER")
        void updateSession_asTutorOfGroupWithNonMatchingGroup_shouldReturnBadRequest() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.putWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + secondCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    tutorialGroupSessionDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void updateSession_asTutorOfGroupWithNonMatchingCourse_shouldReturnForbidden() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.putWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    tutorialGroupSessionDTO, HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_TUTOR1_LOGIN, roles = "USER")
        void updateSession_asTutorOfGroupWithoutConfiguration_shouldReturnBadRequest() throws Exception {
            var session = secondCourseTutorialGroup1Sessions.getFirst();
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_AUGUST_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.putWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + secondCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    tutorialGroupSessionDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void updateSession_asTutorOfGroupWithoutTimeZone_shouldReturnBadRequest() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            Course course = courseRepository.findByIdElseThrow(exampleCourseId);
            course.setTimeZone(null);
            courseRepository.save(course);

            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.putWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    tutorialGroupSessionDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void updateSession_asTutorOfGroupWithInvalidTimeZone_shouldReturnBadRequest() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            Course course = courseRepository.findByIdElseThrow(exampleCourseId);
            course.setTimeZone("Invalid/Zone");
            courseRepository.save(course);

            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            request.putWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    tutorialGroupSessionDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void updateSession_asTutorOfGroupWithOverlappingSession_shouldReturnBadRequest() throws Exception {
            var firstSession = firstCourseTutorialGroup1Sessions.getFirst();
            var secondSession = firstCourseTutorialGroup1Sessions.get(1);
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(secondSession.getStart().toLocalDate(),
                    secondSession.getStart().toLocalTime(), secondSession.getEnd().toLocalTime(), secondSession.getLocation(), null);
            request.putWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + firstSession.getId(),
                    tutorialGroupSessionDTO, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void updateSession_withManualCancellation_shouldKeepItCancelled() throws Exception {
            // The first session is manually cancelled in the setup (CANCELLED without a free period). Editing it to a slot without an
            // overlapping free period must keep the manual cancellation rather than silently reactivating it.
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            TutorialGroupSessionDTO sessionDTO = request.putWithResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    tutorialGroupSessionDTO, TutorialGroupSessionDTO.class, HttpStatus.OK);

            assertThat(sessionDTO.id()).isEqualTo(session.getId());
            assertThat(sessionDTO.start()).isEqualTo(ZonedDateTime.of(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00, ZoneId.of(exampleTimeZone)));
            assertThat(sessionDTO.end()).isEqualTo(ZonedDateTime.of(FIRST_SEPTEMBER_MONDAY, SESSION_END_12_00, ZoneId.of(exampleTimeZone)));
            assertThat(sessionDTO.location()).isEqualTo(SESSION_LOCATION);
            assertThat(sessionDTO.isCancelled()).isTrue();
            assertThat(sessionDTO.attendanceCount()).isNull();
            TutorialGroupSession updatedSession = tutorialGroupSessionRepository.findByIdElseThrow(session.getId());
            assertThat(updatedSession.getStatus()).isEqualTo(TutorialGroupSessionStatus.CANCELLED);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void updateSession_withFreePeriodCancellation_whenMovedOutOfFreePeriod_shouldReactivate() throws Exception {
            var freePeriod = tutorialGroupUtilService.addTutorialGroupFreePeriod(exampleConfigurationId, FIRST_AUGUST_MONDAY_13_00, FIRST_AUGUST_MONDAY_14_00, "Holiday");
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            session.setStatus(TutorialGroupSessionStatus.CANCELLED);
            session.setTutorialGroupFreePeriod(freePeriod);
            tutorialGroupSessionRepository.save(session);

            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            TutorialGroupSessionDTO sessionDTO = request.putWithResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    tutorialGroupSessionDTO, TutorialGroupSessionDTO.class, HttpStatus.OK);

            assertThat(sessionDTO.isCancelled()).isFalse();
            TutorialGroupSession updatedSession = tutorialGroupSessionRepository.findByIdElseThrow(session.getId());
            assertThat(updatedSession.getStatus()).isEqualTo(TutorialGroupSessionStatus.ACTIVE);
            assertThat(updatedSession.getTutorialGroupFreePeriod()).isNull();
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void updateSession_asTutorOfGroupWithOverlappingFreePeriod_shouldReturnOk() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            tutorialGroupUtilService.addTutorialGroupFreePeriod(exampleConfigurationId, FIRST_SEPTEMBER_MONDAY_10_00, FIRST_SEPTEMBER_MONDAY_12_00, "Holiday");
            CreateOrUpdateTutorialGroupSessionRequestDTO tutorialGroupSessionDTO = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                    SESSION_END_12_00, SESSION_LOCATION, null);
            TutorialGroupSessionDTO sessionDTO = request.putWithResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    tutorialGroupSessionDTO, TutorialGroupSessionDTO.class, HttpStatus.OK);

            assertThat(sessionDTO.id()).isEqualTo(session.getId());
            assertThat(sessionDTO.start()).isEqualTo(ZonedDateTime.of(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00, ZoneId.of(exampleTimeZone)));
            assertThat(sessionDTO.end()).isEqualTo(ZonedDateTime.of(FIRST_SEPTEMBER_MONDAY, SESSION_END_12_00, ZoneId.of(exampleTimeZone)));
            assertThat(sessionDTO.location()).isEqualTo(SESSION_LOCATION);
            assertThat(sessionDTO.isCancelled()).isTrue();
            assertThat(sessionDTO.locationChanged()).isTrue();
            assertThat(sessionDTO.timeChanged()).isTrue();
            assertThat(sessionDTO.dateChanged()).isFalse();
            assertThat(sessionDTO.attendanceCount()).isNull();
        }

        // TODO: create group with sessions generated according to schedule -> assert session no longer follows schedule on update
    }

    @Nested
    class DeleteSessionTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void deleteSession_asTutorOfGroupWithoutExistingGroup_shouldReturnNotFound() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.delete("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/-1/sessions/" + session.getId(), HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR2_LOGIN, roles = "USER")
        void deleteSession_asTutorOfOtherGroup_shouldReturnAccessForbidden() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.delete("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void deleteSession_asEditorOfOtherCourse_shouldReturnAccessForbidden() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.delete("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void deleteSession_asTutorOfGroupWithoutExistingSession_shouldReturnNotFound() throws Exception {
            request.delete("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/-1", HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void deleteSession_asTutorOfGroupWithNonMatchingGroup_shouldReturnForbidden() throws Exception {
            var session = secondCourseTutorialGroup1Sessions.getFirst();
            request.delete("/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void deleteSession_asTutorOfGroupWithNonMatchingCourse_shouldReturnForbidden() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.delete("/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void deleteSession_asTutorOfGroup_shouldReturnNoContent() throws Exception {
            var session = buildAndSaveExampleIndividualTutorialGroupSession(firstCourseTutorialGroup1.getId(), FIRST_SEPTEMBER_MONDAY_00_00);
            request.delete("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId(),
                    HttpStatus.NO_CONTENT);
            assertThat(tutorialGroupSessionRepository.existsById(session.getId())).isFalse();
        }
    }

    @Nested
    class CancelSessionTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void cancelSession_asTutorOfGroupWithoutExistingGroup_shouldReturnNotFound() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.patchWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/-1/sessions/" + session.getId() + "/cancel", null,
                    HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR2_LOGIN, roles = "USER")
        void cancelSession_asTutorOfOtherGroup_shouldReturnAccessForbidden() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.patchWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId() + "/cancel", null,
                    HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void cancelSession_asEditorOfOtherCourse_shouldReturnAccessForbidden() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.patchWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId() + "/cancel", null,
                    HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void cancelSession_asTutorOfGroupWithoutExistingSession_shouldReturnNotFound() throws Exception {
            request.patchWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/-1/cancel",
                    null, HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void cancelSession_asTutorOfGroupWithSessionOverlappingFreePeriod_shouldReturnBadRequest() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.get(1);
            var freePeriod = tutorialGroupUtilService.addTutorialGroupFreePeriod(exampleConfigurationId, FIRST_AUGUST_MONDAY_13_00, FIRST_AUGUST_MONDAY_14_00, "Holiday");
            session.setTutorialGroupFreePeriod(freePeriod);
            tutorialGroupSessionRepository.save(session);
            request.patchWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId() + "/cancel", null,
                    HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_TUTOR1_LOGIN, roles = "USER")
        void cancelSession_asTutorOfGroupWithNonMatchingGroup_shouldReturnBadRequest() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.patchWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + secondCourseTutorialGroup1.getId() + "/sessions/" + session.getId() + "/cancel", null,
                    HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void cancelSession_asTutorOfGroupWithNonMatchingCourse_shouldReturnForbidden() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.patchWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId() + "/cancel", null,
                    HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void cancelSession_asTutorOfGroup_shouldReturnNoContent() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            session.setStatus(TutorialGroupSessionStatus.ACTIVE);
            tutorialGroupSessionRepository.save(session);
            request.patchWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId() + "/cancel", null,
                    HttpStatus.NO_CONTENT);
            TutorialGroupSession updatedSession = tutorialGroupSessionRepository.findByIdElseThrow(session.getId());
            assertThat(updatedSession.getStatus()).isEqualTo(TutorialGroupSessionStatus.CANCELLED);
            assertThat(notificationsOf(FIRST_COURSE_STUDENT1_LOGIN)).as("the session is already over").isEmpty();
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void cancelSession_inTheFuture_shouldNotifyAllRegisteredStudents() throws Exception {
            User selfRegisteredStudent = userRepository.findOneByLogin("firstcoursestudent2").orElseThrow();
            tutorialGroupRegistrationTestRepository
                    .save(new TutorialGroupRegistration(selfRegisteredStudent, firstCourseTutorialGroup1, TutorialGroupRegistrationType.SELF_REGISTRATION));
            User formerStudent = userUtilService.createAndSaveUser("firstcourseformerstudent");
            tutorialGroupRegistrationTestRepository
                    .save(new TutorialGroupRegistration(formerStudent, firstCourseTutorialGroup1, TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION));
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            session.setStart(ZonedDateTime.of(2099, 1, 15, 10, 0, 0, 0, ZoneId.of(exampleTimeZone)));
            session.setEnd(session.getStart().plusHours(2));
            session.setStatus(TutorialGroupSessionStatus.ACTIVE);
            tutorialGroupSessionRepository.save(session);

            request.patchWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/"
                    + session.getId() + "/cancel?explanation=The%20tutor%20is%20sick", null, HttpStatus.NO_CONTENT);
            // Another user can still have the page open and cancel the session again
            request.patchWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/"
                    + session.getId() + "/cancel?explanation=The%20tutor%20is%20sick", null, HttpStatus.NO_CONTENT);

            for (String login : List.of(FIRST_COURSE_STUDENT1_LOGIN, selfRegisteredStudent.getLogin())) {
                assertThat(notificationsOf(login)).singleElement().satisfies(notification -> {
                    assertThat(notification.relativeWebAppUrl()).isEqualTo("/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId());
                    assertThat(notification.payload()).isInstanceOfSatisfying(TutorialGroupSessionCancelledPayloadDTO.class, payload -> {
                        assertThat(payload.groupTitle()).isEqualTo(firstCourseTutorialGroup1.getTitle());
                        assertThat(payload.sessionDates()).isEqualTo("15.01.2099 10:00 EET");
                        assertThat(payload.notificationText()).isEqualTo("The tutor is sick");
                    });
                });
            }
            assertThat(notificationsOf("firstcoursestudent3")).as("not registered").isEmpty();
            assertThat(notificationsOf(formerStudent.getLogin())).as("still registered in the group, but left the course").isEmpty();
            assertThat(notificationsOf(FIRST_COURSE_TUTOR1_LOGIN)).as("cancelled the session").isEmpty();
        }
    }

    @Nested
    class ActivateSessionTests {

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void activateSession_asTutorOfGroupWithoutExistingGroup_shouldReturnNotFound() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.patchWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/-1/sessions/" + session.getId() + "/activate", null,
                    HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR2_LOGIN, roles = "USER")
        void activateSession_asTutorOfOtherGroup_shouldReturnAccessForbidden() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.patchWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId() + "/activate", null,
                    HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_EDITOR1_LOGIN, roles = "USER")
        void activateSession_asEditorOfOtherCourse_shouldReturnAccessForbidden() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.patchWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId() + "/activate", null,
                    HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void activateSession_asTutorOfGroupWithoutExistingSession_shouldReturnNotFound() throws Exception {
            request.patchWithoutResponseBody("/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/-1/activate",
                    null, HttpStatus.NOT_FOUND);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void activateSession_asTutorOfGroupWithSessionOverlappingFreePeriod_shouldReturnBadRequest() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            var freePeriod = tutorialGroupUtilService.addTutorialGroupFreePeriod(exampleConfigurationId, FIRST_AUGUST_MONDAY_13_00, FIRST_AUGUST_MONDAY_14_00, "Holiday");
            session.setTutorialGroupFreePeriod(freePeriod);
            tutorialGroupSessionRepository.save(session);

            request.patchWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId() + "/activate", null,
                    HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = SECOND_COURSE_TUTOR1_LOGIN, roles = "USER")
        void activateSession_asTutorOfGroupWithNonMatchingGroup_shouldReturnBadRequest() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.patchWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + secondCourseTutorialGroup1.getId() + "/sessions/" + session.getId() + "/activate",
                    null, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void activateSession_asTutorOfGroupWithNonMatchingCourse_shouldReturnForbidden() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.patchWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourse2Id + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId() + "/activate", null,
                    HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void activateSession_asTutorOfGroup_shouldReturnNoContent() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            request.patchWithoutResponseBody(
                    "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId() + "/activate", null,
                    HttpStatus.NO_CONTENT);
            var updatedSession = tutorialGroupSessionRepository.findByIdElseThrow(session.getId());
            assertThat(updatedSession.getStatus()).isEqualTo(TutorialGroupSessionStatus.ACTIVE);
            assertThat(notificationsOf(FIRST_COURSE_STUDENT1_LOGIN)).as("the session is already over").isEmpty();
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR1_LOGIN, roles = "USER")
        void activateSession_cancelledAndInTheFuture_shouldNotifyRegisteredStudentsOnce() throws Exception {
            var session = firstCourseTutorialGroup1Sessions.getFirst();
            session.setStart(ZonedDateTime.of(2099, 1, 15, 10, 0, 0, 0, ZoneId.of(exampleTimeZone)));
            session.setEnd(session.getStart().plusHours(2));
            tutorialGroupSessionRepository.save(session);
            String activatePath = "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions/" + session.getId()
                    + "/activate";

            request.patchWithoutResponseBody(activatePath, null, HttpStatus.NO_CONTENT);
            // The session is active now, so nothing changes for the students
            request.patchWithoutResponseBody(activatePath, null, HttpStatus.NO_CONTENT);

            assertThat(notificationsOf(FIRST_COURSE_STUDENT1_LOGIN)).singleElement().satisfies(notification -> {
                assertThat(notification.relativeWebAppUrl()).isEqualTo("/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId());
                assertThat(notification.payload())
                        .isEqualTo(new TutorialGroupSessionReactivatedPayloadDTO(firstCourseTutorialGroup1.getTitle(), firstCourseTutorialGroup1.getId(), "15.01.2099 10:00 EET"));
            });
            assertThat(notificationsOf(FIRST_COURSE_STUDENT2_LOGIN)).as("not registered").isEmpty();
        }
    }

    /** A group loses its tutor when the account of the tutor is deleted. */
    @Nested
    class GroupWithoutTutorTests {

        private final CreateOrUpdateTutorialGroupSessionRequestDTO sessionRequest = new CreateOrUpdateTutorialGroupSessionRequestDTO(FIRST_SEPTEMBER_MONDAY, SESSION_START_10_00,
                SESSION_END_12_00, SESSION_LOCATION, null);

        private String sessionsPath;

        private TutorialGroupSession upcomingSession;

        @BeforeEach
        void removeTutor() {
            firstCourseTutorialGroup1.setTeachingAssistant(null);
            tutorialGroupTestRepository.save(firstCourseTutorialGroup1);
            sessionsPath = "/api/tutorialgroup/courses/" + exampleCourseId + "/tutorial-groups/" + firstCourseTutorialGroup1.getId() + "/sessions";

            upcomingSession = firstCourseTutorialGroup1Sessions.getFirst();
            upcomingSession.setStart(ZonedDateTime.of(2099, 1, 15, 10, 0, 0, 0, ZoneId.of(exampleTimeZone)));
            upcomingSession.setEnd(upcomingSession.getStart().plusHours(2));
            upcomingSession.setStatus(TutorialGroupSessionStatus.ACTIVE);
            tutorialGroupSessionRepository.save(upcomingSession);
        }

        @ParameterizedTest
        @ValueSource(strings = { FIRST_COURSE_EDITOR1_LOGIN, FIRST_COURSE_INSTRUCTOR1_LOGIN })
        void createSession_asEditorOrInstructor_shouldReturnCreated(String login) throws Exception {
            userUtilService.changeUser(login);

            var createdSession = request.postWithResponseBody(sessionsPath, sessionRequest, TutorialGroupSessionDTO.class, HttpStatus.CREATED);

            assertThat(tutorialGroupSessionRepository.findByIdElseThrow(createdSession.id()).getTutorialGroup().getId()).isEqualTo(firstCourseTutorialGroup1.getId());
        }

        @ParameterizedTest
        @ValueSource(strings = { FIRST_COURSE_EDITOR1_LOGIN, FIRST_COURSE_INSTRUCTOR1_LOGIN })
        void updateSession_asEditorOrInstructor_shouldReturnOk(String login) throws Exception {
            userUtilService.changeUser(login);

            request.putWithResponseBody(sessionsPath + "/" + upcomingSession.getId(), sessionRequest, TutorialGroupSessionDTO.class, HttpStatus.OK);

            assertThat(tutorialGroupSessionRepository.findByIdElseThrow(upcomingSession.getId()).getLocation()).isEqualTo(SESSION_LOCATION);
        }

        @ParameterizedTest
        @ValueSource(strings = { FIRST_COURSE_EDITOR1_LOGIN, FIRST_COURSE_INSTRUCTOR1_LOGIN })
        void deleteSession_asEditorOrInstructor_shouldReturnNoContent(String login) throws Exception {
            userUtilService.changeUser(login);

            request.delete(sessionsPath + "/" + upcomingSession.getId(), HttpStatus.NO_CONTENT);

            assertThat(tutorialGroupSessionRepository.existsById(upcomingSession.getId())).isFalse();
        }

        @ParameterizedTest
        @ValueSource(strings = { FIRST_COURSE_EDITOR1_LOGIN, FIRST_COURSE_INSTRUCTOR1_LOGIN })
        void cancelSession_asEditorOrInstructor_shouldNotifyStudents(String login) throws Exception {
            userUtilService.changeUser(login);

            request.patchWithoutResponseBody(sessionsPath + "/" + upcomingSession.getId() + "/cancel", null, HttpStatus.NO_CONTENT);

            assertThat(tutorialGroupSessionRepository.findByIdElseThrow(upcomingSession.getId()).getStatus()).isEqualTo(TutorialGroupSessionStatus.CANCELLED);
            assertThat(notificationsOf(FIRST_COURSE_STUDENT1_LOGIN)).singleElement()
                    .satisfies(notification -> assertThat(notification.payload()).isInstanceOf(TutorialGroupSessionCancelledPayloadDTO.class));
        }

        @ParameterizedTest
        @ValueSource(strings = { FIRST_COURSE_EDITOR1_LOGIN, FIRST_COURSE_INSTRUCTOR1_LOGIN })
        void activateSession_asEditorOrInstructor_shouldNotifyStudents(String login) throws Exception {
            upcomingSession.setStatus(TutorialGroupSessionStatus.CANCELLED);
            tutorialGroupSessionRepository.save(upcomingSession);
            userUtilService.changeUser(login);

            request.patchWithoutResponseBody(sessionsPath + "/" + upcomingSession.getId() + "/activate", null, HttpStatus.NO_CONTENT);

            assertThat(tutorialGroupSessionRepository.findByIdElseThrow(upcomingSession.getId()).getStatus()).isEqualTo(TutorialGroupSessionStatus.ACTIVE);
            assertThat(notificationsOf(FIRST_COURSE_STUDENT1_LOGIN)).singleElement()
                    .satisfies(notification -> assertThat(notification.payload()).isInstanceOf(TutorialGroupSessionReactivatedPayloadDTO.class));
        }

        @Test
        @WithMockUser(username = FIRST_COURSE_TUTOR2_LOGIN, roles = "USER")
        void changeSessions_asTutorOfOtherGroup_shouldReturnForbidden() throws Exception {
            String sessionPath = sessionsPath + "/" + upcomingSession.getId();

            request.postWithoutResponseBody(sessionsPath, sessionRequest, HttpStatus.FORBIDDEN);
            request.putWithoutResponseBody(sessionPath, sessionRequest, HttpStatus.FORBIDDEN);
            request.patchWithoutResponseBody(sessionPath + "/cancel", null, HttpStatus.FORBIDDEN);
            request.patchWithoutResponseBody(sessionPath + "/activate", null, HttpStatus.FORBIDDEN);
            request.delete(sessionPath, HttpStatus.FORBIDDEN);
        }
    }
}
