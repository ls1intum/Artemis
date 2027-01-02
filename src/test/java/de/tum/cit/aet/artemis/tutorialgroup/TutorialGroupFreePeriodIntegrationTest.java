package de.tum.cit.aet.artemis.tutorialgroup;

import static de.tum.cit.aet.artemis.tutorialgroup.AbstractTutorialGroupIntegrationTest.RandomTutorialGroupGenerator.generateRandomTitle;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.web.client.HttpClientErrorException;

import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationDTO;
import de.tum.cit.aet.artemis.notification.dto.payload.TutorialGroupSessionCancelledPayloadDTO;
import de.tum.cit.aet.artemis.notification.dto.payload.TutorialGroupSessionReactivatedPayloadDTO;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroup;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupFreePeriod;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupSession;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupSessionStatus;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupFreePeriodDTO;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupFreePeriodRequestDTO;

class TutorialGroupFreePeriodIntegrationTest extends AbstractTutorialGroupIntegrationTest {

    Long exampleTutorialGroupId;

    @BeforeEach
    @Override
    void setupTestScenario() {
        super.setupTestScenario();
        userUtilService.addFurtherUsers(testPrefix, 1, 1, 1, 1);
        userUtilService.enrollPrefixedUsersInCourse(exampleCourse, testPrefix);
        userUtilService.addFurtherUsers(OTHER_PREFIX, 0, 0, 0, 1);
        this.exampleTutorialGroupId = tutorialGroupUtilService.createTutorialGroup(exampleCourseId, generateRandomTitle(), "LoremIpsum1", 10, false, "LoremIpsum1",
                Language.ENGLISH.name(), userRepository.findOneByLogin(testPrefix + "tutor1").orElseThrow(), Set.of()).getId();
    }

    private static final LocalDateTime UPCOMING_FIRST_MONDAY = LocalDateTime.of(2099, 1, 12, 0, 0);

    private static final LocalDateTime UPCOMING_SECOND_MONDAY = LocalDateTime.of(2099, 1, 19, 0, 0);

    private static final LocalDateTime UPCOMING_THIRD_MONDAY = LocalDateTime.of(2099, 1, 26, 0, 0);

    private static final String TEST_PREFIX = "tutorialgroupfreeperiod";

    private static final String OTHER_PREFIX = "other" + TEST_PREFIX;

    @Override
    String getTestPrefix() {
        return TEST_PREFIX;
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor1", roles = "USER")
    void request_asInstructorNotInCourse_shouldReturnForbidden() throws Exception {
        this.testEndpointsAreForbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void request_asTutor_shouldReturnForbidden() throws Exception {
        this.testEndpointsAreForbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void request_asStudent_shouldReturnForbidden() throws Exception {
        this.testEndpointsAreForbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void request_asEditor_shouldManageFreePeriods() throws Exception {
        var dto = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59, "Holiday");
        var freePeriodId = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), dto, TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED).id();
        request.get(getTutorialGroupFreePeriodsPath(freePeriodId), HttpStatus.OK, TutorialGroupFreePeriodDTO.class);
        var updated = request.putWithResponseBody(getTutorialGroupFreePeriodsPath(freePeriodId),
                createTutorialGroupFreePeriodDTO(SECOND_AUGUST_MONDAY_00_00, SECOND_AUGUST_MONDAY_23_59, "Another Holiday"), TutorialGroupFreePeriodDTO.class, HttpStatus.OK);
        assertThat(updated.reason()).isEqualTo("Another Holiday");
        request.delete(getTutorialGroupFreePeriodsPath(freePeriodId), HttpStatus.NO_CONTENT);
        assertThat(tutorialGroupFreePeriodRepository.findById(freePeriodId)).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createAndUpdate_shouldAcceptReasonOnlyUpToTheLengthOfTheColumn() throws Exception {
        String longestReason = "a".repeat(255);
        String tooLongReason = "a".repeat(256);

        request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59, tooLongReason),
                TutorialGroupFreePeriodDTO.class, HttpStatus.BAD_REQUEST);
        long freePeriodId = createHoliday(FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59, longestReason);
        request.putWithResponseBody(getTutorialGroupFreePeriodsPath(freePeriodId),
                createTutorialGroupFreePeriodDTO(SECOND_AUGUST_MONDAY_00_00, SECOND_AUGUST_MONDAY_23_59, tooLongReason), TutorialGroupFreePeriodDTO.class, HttpStatus.BAD_REQUEST);

        assertThat(tutorialGroupFreePeriodRepository.findAllByTutorialGroupsConfigurationCourseId(exampleCourseId)).singleElement().satisfies(freePeriod -> {
            assertThat(freePeriod.getReason()).isEqualTo(longestReason);
            assertThat(freePeriod.getStart().toInstant()).isEqualTo(FIRST_AUGUST_MONDAY_00_00.atZone(ZoneId.of(exampleTimeZone)).toInstant());
        });
    }

    void testEndpointsAreForbidden() throws Exception {
        var freePeriod = tutorialGroupUtilService.addTutorialGroupFreePeriod(exampleConfigurationId, FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59, "Holiday");
        request.get(getTutorialGroupFreePeriodsPath(freePeriod.getId()), HttpStatus.FORBIDDEN, TutorialGroupFreePeriodDTO.class);
        request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59, "Holiday"),
                TutorialGroupFreePeriodDTO.class, HttpStatus.FORBIDDEN);
        request.putWithResponseBody(getTutorialGroupFreePeriodsPath(freePeriod.getId()),
                createTutorialGroupFreePeriodDTO(SECOND_AUGUST_MONDAY_00_00, SECOND_AUGUST_MONDAY_23_59, "Another Holiday"), TutorialGroupFreePeriodDTO.class,
                HttpStatus.FORBIDDEN);
        request.delete(getTutorialGroupFreePeriodsPath(freePeriod.getId()), HttpStatus.FORBIDDEN);

        // cleanup
        tutorialGroupFreePeriodRepository.deleteById(freePeriod.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getOneOfConfiguration_asInstructor_shouldReturnTutorialGroupFreePeriod() throws Exception {
        // given
        var freePeriod = tutorialGroupUtilService.addTutorialGroupFreePeriod(exampleConfigurationId, FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59, "Holiday");
        // when
        var freePeriodFromRequest = request.get(getTutorialGroupFreePeriodsPath(freePeriod.getId()), HttpStatus.OK, TutorialGroupFreePeriodDTO.class);
        // then
        assertTutorialGroupFreePeriodDtoMatchesEntity(freePeriodFromRequest, freePeriod);

        // cleanup
        tutorialGroupFreePeriodRepository.deleteById(freePeriod.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void create_asInstructor_shouldCreateTutorialGroupFreePeriod() throws Exception {
        // given
        var dto = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59, "Holiday");
        // when
        var freePeriodId = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), dto, TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED).id();
        // then
        var persistedFreePeriod = tutorialGroupFreePeriodRepository.findByIdElseThrow(freePeriodId);
        this.assertTutorialGroupFreePeriodCreatedCorrectlyFromDTO(persistedFreePeriod, dto);
        this.assertTutorialGroupFreePeriodProperties(persistedFreePeriod);

        // cleanup
        tutorialGroupFreePeriodRepository.deleteById(persistedFreePeriod.getId());

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void create_overlapsWithExistingScheduledSession_shouldCancelSession() throws Exception {
        // given
        TutorialGroup tutorialGroup = this.setUpTutorialGroupWithSchedule(this.exampleCourseId, "tutor1");
        var persistedSchedule = tutorialGroupScheduleTestRepository.findByTutorialGroupId(tutorialGroup.getId()).orElseThrow();

        var dto = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59, "Holiday");
        // when
        var createdPeriod = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), dto, TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED);
        // then
        var sessions = this.getTutorialGroupSessionsAscending(tutorialGroup.getId());
        var firstMondayOfAugustSession = sessions.getFirst();
        assertScheduledSessionIsCancelledOnDate(firstMondayOfAugustSession, FIRST_AUGUST_MONDAY, tutorialGroup.getId(), persistedSchedule);

        // cleanup
        tutorialGroupSessionRepository.deleteById(firstMondayOfAugustSession.getId());
        tutorialGroupFreePeriodRepository.deleteById(createdPeriod.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void create_startDateIsAfterEndDate_shouldNotCreateFreePeriod() throws Exception {
        // given
        TutorialGroup tutorialGroup = this.setUpTutorialGroupWithSchedule(this.exampleCourseId, "tutor1");
        var persistedSchedule = tutorialGroupScheduleTestRepository.findByTutorialGroupId(tutorialGroup.getId()).orElseThrow();

        var dto = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_23_59, FIRST_AUGUST_MONDAY_00_00, "Holiday");
        // when
        var createdPeriod = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), dto, HttpClientErrorException.BadRequest.class, HttpStatus.BAD_REQUEST);
        // then
        assertThat(createdPeriod).isNull();
        var sessions = this.getTutorialGroupSessionsAscending(tutorialGroup.getId());
        var firstMondayOfAugustSession = sessions.getFirst();
        assertScheduledSessionIsActiveOnDate(firstMondayOfAugustSession, FIRST_AUGUST_MONDAY, tutorialGroup.getId(), persistedSchedule);

        // cleanup
        tutorialGroupSessionRepository.deleteById(firstMondayOfAugustSession.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void create_freePeriodEndTimeMatchesSessionStartTime_shouldNotCancelSession() throws Exception {
        // given
        TutorialGroup tutorialGroup = this.setUpTutorialGroupWithSchedule(this.exampleCourseId, "tutor1");
        var persistedSchedule = tutorialGroupScheduleTestRepository.findByTutorialGroupId(tutorialGroup.getId()).orElseThrow();

        var dto = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_08_00, FIRST_AUGUST_MONDAY_10_00, "Holiday");
        // when
        var createdPeriod = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), dto, TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED);
        // then
        var sessions = this.getTutorialGroupSessionsAscending(tutorialGroup.getId());
        var firstMondayOfAugustSession = sessions.getFirst();
        assertScheduledSessionIsActiveOnDate(firstMondayOfAugustSession, FIRST_AUGUST_MONDAY, tutorialGroup.getId(), persistedSchedule);

        // cleanup
        tutorialGroupSessionRepository.deleteById(firstMondayOfAugustSession.getId());
        tutorialGroupFreePeriodRepository.deleteById(createdPeriod.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void create_freePeriodStartTimeMatchesSessionEndTime_shouldNotCancelSession() throws Exception {
        // given
        TutorialGroup tutorialGroup = this.setUpTutorialGroupWithSchedule(this.exampleCourseId, "tutor1");
        var persistedSchedule = tutorialGroupScheduleTestRepository.findByTutorialGroupId(tutorialGroup.getId()).orElseThrow();

        var dto = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_12_00, FIRST_AUGUST_MONDAY_13_00, "Holiday");
        // when
        var createdPeriod = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), dto, TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED);
        // then
        var sessions = this.getTutorialGroupSessionsAscending(tutorialGroup.getId());
        var firstMondayOfAugustSession = sessions.getFirst();
        assertScheduledSessionIsActiveOnDate(firstMondayOfAugustSession, FIRST_AUGUST_MONDAY, tutorialGroup.getId(), persistedSchedule);

        // cleanup
        tutorialGroupSessionRepository.deleteById(firstMondayOfAugustSession.getId());
        tutorialGroupFreePeriodRepository.deleteById(createdPeriod.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void create_partialOverlapsWithExistingScheduledSession_shouldCancelSession_PeriodWithinDay() throws Exception {
        // given
        TutorialGroup tutorialGroup = this.setUpTutorialGroupWithSchedule(this.exampleCourseId, "tutor1");
        var persistedSchedule = tutorialGroupScheduleTestRepository.findByTutorialGroupId(tutorialGroup.getId()).orElseThrow();

        var dto = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_13_00, "Holiday");
        // when
        var createdPeriod = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), dto, TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED);
        // then
        var sessions = this.getTutorialGroupSessionsAscending(tutorialGroup.getId());
        var firstMondayOfAugustSession = sessions.getFirst();
        assertScheduledSessionIsCancelledOnDate(firstMondayOfAugustSession, FIRST_AUGUST_MONDAY, tutorialGroup.getId(), persistedSchedule);

        // cleanup
        tutorialGroupSessionRepository.deleteById(firstMondayOfAugustSession.getId());
        tutorialGroupFreePeriodRepository.deleteById(createdPeriod.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void create_noOverlapsWithExistingScheduledSessionOnSameDay_shouldNotCancelSession_PeriodWithinDay() throws Exception {
        // given
        TutorialGroup tutorialGroup = this.setUpTutorialGroupWithSchedule(this.exampleCourseId, "tutor1");
        var persistedSchedule = tutorialGroupScheduleTestRepository.findByTutorialGroupId(tutorialGroup.getId()).orElseThrow();

        var dto = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_13_00, FIRST_AUGUST_MONDAY_18_00, "Holiday");
        // when
        var createdPeriod = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), dto, TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED);
        // then
        var sessions = this.getTutorialGroupSessionsAscending(tutorialGroup.getId());
        var firstMondayOfAugustSession = sessions.getFirst();
        assertScheduledSessionIsActiveOnDate(firstMondayOfAugustSession, FIRST_AUGUST_MONDAY, tutorialGroup.getId(), persistedSchedule);

        // cleanup
        tutorialGroupSessionRepository.deleteById(firstMondayOfAugustSession.getId());
        tutorialGroupFreePeriodRepository.deleteById(createdPeriod.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void create_overlapsWithExistingIndividualSession_shouldCancelSession() throws Exception {
        // given
        this.buildAndSaveExampleIndividualTutorialGroupSession(exampleTutorialGroupId, FIRST_AUGUST_MONDAY_00_00);
        var dto = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59, "Holiday");

        // when
        var createdPeriod = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), dto, TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED);

        // then
        var sessions = this.getTutorialGroupSessionsAscending(exampleTutorialGroupId);
        var firstMondayOfAugustSession = sessions.getFirst();
        assertIndividualSessionIsCancelledOnDate(firstMondayOfAugustSession, FIRST_AUGUST_MONDAY_00_00, exampleTutorialGroupId, null);
        assertThat(firstMondayOfAugustSession.getTutorialGroupFreePeriod()).isNotNull();

        // cleanup
        tutorialGroupSessionRepository.deleteById(firstMondayOfAugustSession.getId());
        tutorialGroupFreePeriodRepository.deleteById(createdPeriod.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void create_overlapsWithSessionAlreadyCancelledDueToFreePeriod_shouldNotUpdateTutorialFreePeriod() throws Exception {
        // given
        this.buildAndSaveExampleIndividualTutorialGroupSession(exampleTutorialGroupId, FIRST_AUGUST_MONDAY_00_00);
        TutorialGroupFreePeriodRequestDTO dto = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_11_00, "Holiday");
        TutorialGroupFreePeriodRequestDTO dto2 = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_11_00, FIRST_AUGUST_MONDAY_13_00, "Holiday");

        // when
        TutorialGroupFreePeriodDTO createdPeriod = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), dto, TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED);
        TutorialGroupFreePeriodDTO createdPeriod2 = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), dto2, TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED);

        // then
        List<TutorialGroupSession> sessions = this.getTutorialGroupSessionsAscending(exampleTutorialGroupId);
        TutorialGroupSession firstMondayOfAugustSession = sessions.getFirst();
        assertIndividualSessionIsCancelledOnDate(firstMondayOfAugustSession, FIRST_AUGUST_MONDAY_00_00, exampleTutorialGroupId, null);
        assertThat(firstMondayOfAugustSession.getTutorialGroupFreePeriod().getId()).isEqualTo(createdPeriod.id());
        assertTutorialGroupFreePeriodCreatedCorrectlyFromDTO(firstMondayOfAugustSession.getTutorialGroupFreePeriod(), dto);

        // cleanup
        tutorialGroupSessionRepository.deleteById(firstMondayOfAugustSession.getId());
        tutorialGroupFreePeriodRepository.deleteById(createdPeriod.id());
        tutorialGroupFreePeriodRepository.deleteById(createdPeriod2.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void delete_cancelledSessionStillOverlapsWithAnotherFreePeriod_shouldNotActivateSession() throws Exception {
        // given
        TutorialGroupSession firstMondayOfAugustSession = this.buildAndSaveExampleIndividualTutorialGroupSession(exampleTutorialGroupId, FIRST_AUGUST_MONDAY_00_00);
        TutorialGroupFreePeriodRequestDTO dto = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_10_00.atZone(ZoneId.of(exampleTimeZone)).toLocalDateTime(),
                FIRST_AUGUST_MONDAY_11_00.atZone(ZoneId.of(exampleTimeZone)).toLocalDateTime(), "Holiday");
        TutorialGroupFreePeriodRequestDTO dto2 = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_11_00.atZone(ZoneId.of(exampleTimeZone)).toLocalDateTime(),
                FIRST_AUGUST_MONDAY_13_00.atZone(ZoneId.of(exampleTimeZone)).toLocalDateTime(), "Holiday");

        TutorialGroupFreePeriodDTO createdPeriod = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), dto, TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED);
        TutorialGroupFreePeriodDTO createdPeriod2 = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), dto2, TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED);

        firstMondayOfAugustSession = tutorialGroupSessionRepository.findByIdElseThrow(firstMondayOfAugustSession.getId());
        assertIndividualSessionIsCancelledOnDate(firstMondayOfAugustSession, FIRST_AUGUST_MONDAY_00_00, exampleTutorialGroupId, null);

        // when
        request.delete(getTutorialGroupFreePeriodsPath(createdPeriod.id()), HttpStatus.NO_CONTENT);

        // then
        firstMondayOfAugustSession = tutorialGroupSessionRepository.findByIdElseThrow(firstMondayOfAugustSession.getId());
        assertIndividualSessionIsCancelledOnDate(firstMondayOfAugustSession, FIRST_AUGUST_MONDAY_00_00, exampleTutorialGroupId, null);
        assertThat(firstMondayOfAugustSession.getTutorialGroupFreePeriod().getId()).isEqualTo(createdPeriod2.id());

        // cleanup
        tutorialGroupSessionRepository.deleteById(firstMondayOfAugustSession.getId());
        tutorialGroupFreePeriodRepository.deleteById(createdPeriod2.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void create_overlapsWithExistingFreePeriod_shouldReturnBadRequest() throws Exception {
        // given
        var freeDay = tutorialGroupUtilService.addTutorialGroupFreePeriod(exampleConfigurationId, FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59, "Holiday");
        var dto = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59, "Holiday");
        var numberOfFreePeriods = tutorialGroupFreePeriodRepository.findAllByTutorialGroupsConfigurationCourseId(exampleCourseId).size();
        // when
        request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), dto, TutorialGroupFreePeriodDTO.class, HttpStatus.BAD_REQUEST);
        // then
        assertThat(tutorialGroupFreePeriodRepository.findAllByTutorialGroupsConfigurationCourseId(exampleCourseId)).hasSize(numberOfFreePeriods);

        // cleanup
        tutorialGroupFreePeriodRepository.deleteById(freeDay.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void update_asInstructor_shouldActivatePreviouslyCancelledSessionsAndCancelNowOverlappingSessions() throws Exception {
        // given
        var groupId = tutorialGroupUtilService.createTutorialGroup(exampleCourseId, generateRandomTitle(), "LoremIpsum1", 10, false, "LoremIpsum1", Language.ENGLISH.name(),
                userRepository.findOneByLogin(testPrefix + "tutor1").orElseThrow(), Set.of(userRepository.findOneByLogin(testPrefix + "student1").orElseThrow())).getId();

        // given
        var firstMondayOfAugustSession = this.buildAndSaveExampleIndividualTutorialGroupSession(groupId, FIRST_AUGUST_MONDAY_00_00);
        var secondMondayOfAugustSession = this.buildAndSaveExampleIndividualTutorialGroupSession(groupId, SECOND_AUGUST_MONDAY_00_00);

        var firstOfAugustFreeDayDTO = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59, "Holiday");
        var periodId = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), firstOfAugustFreeDayDTO, TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED).id();

        firstMondayOfAugustSession = this.tutorialGroupSessionRepository.findByIdElseThrow(firstMondayOfAugustSession.getId());
        secondMondayOfAugustSession = this.tutorialGroupSessionRepository.findByIdElseThrow(secondMondayOfAugustSession.getId());
        assertIndividualSessionIsCancelledOnDate(firstMondayOfAugustSession, FIRST_AUGUST_MONDAY_00_00, groupId, null);
        assertIndividualSessionIsActiveOnDate(secondMondayOfAugustSession, SECOND_AUGUST_MONDAY_00_00, groupId);
        assertThat(firstMondayOfAugustSession.getTutorialGroupFreePeriod()).isNotNull();
        assertThat(secondMondayOfAugustSession.getTutorialGroupFreePeriod()).isNull();

        var secondOfAugustFreeDayDTO = createTutorialGroupFreePeriodDTO(SECOND_AUGUST_MONDAY_00_00, SECOND_AUGUST_MONDAY_23_59, "Another Holiday");
        // when
        request.putWithResponseBody(getTutorialGroupFreePeriodsPath(periodId), secondOfAugustFreeDayDTO, TutorialGroupFreePeriodDTO.class, HttpStatus.OK);

        // then
        firstMondayOfAugustSession = tutorialGroupSessionRepository.findByIdElseThrow(firstMondayOfAugustSession.getId());
        secondMondayOfAugustSession = tutorialGroupSessionRepository.findByIdElseThrow(secondMondayOfAugustSession.getId());
        assertThat(firstMondayOfAugustSession.getTutorialGroupFreePeriod()).isNull();
        assertThat(secondMondayOfAugustSession.getTutorialGroupFreePeriod()).isNotNull();
        assertIndividualSessionIsActiveOnDate(firstMondayOfAugustSession, FIRST_AUGUST_MONDAY_00_00, groupId);
        assertIndividualSessionIsCancelledOnDate(secondMondayOfAugustSession, SECOND_AUGUST_MONDAY_00_00, groupId, null);

        // cleanup
        tutorialGroupSessionRepository.deleteById(firstMondayOfAugustSession.getId());
        tutorialGroupSessionRepository.deleteById(secondMondayOfAugustSession.getId());
        tutorialGroupFreePeriodRepository.deleteById(periodId);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void update_overlapsWithExistingFreePeriod_shouldReturnBadRequest() throws Exception {
        // given
        var firstMondayOfAugustFreeDay = tutorialGroupUtilService.addTutorialGroupFreePeriod(exampleConfigurationId, FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59,
                "Holiday");
        var secondMondayOfAugustFreeDay = tutorialGroupUtilService.addTutorialGroupFreePeriod(exampleConfigurationId, SECOND_AUGUST_MONDAY_00_00, SECOND_AUGUST_MONDAY_23_59,
                "Another Holiday");
        var dto = createTutorialGroupFreePeriodDTO(SECOND_AUGUST_MONDAY_00_00, SECOND_AUGUST_MONDAY_23_59, "Holiday");

        var numberOfFreePeriods = tutorialGroupFreePeriodRepository.findAllByTutorialGroupsConfigurationCourseId(exampleCourseId).size();
        // when
        request.putWithResponseBody(getTutorialGroupFreePeriodsPath(firstMondayOfAugustFreeDay.getId()), dto, TutorialGroupFreePeriodDTO.class, HttpStatus.BAD_REQUEST);

        // then
        assertThat(tutorialGroupFreePeriodRepository.findAllByTutorialGroupsConfigurationCourseId(exampleCourseId)).hasSize(numberOfFreePeriods);
        assertThat(tutorialGroupFreePeriodRepository.findAllByTutorialGroupsConfigurationCourseId(exampleCourseId)).contains(firstMondayOfAugustFreeDay,
                secondMondayOfAugustFreeDay);

        // cleanup
        tutorialGroupFreePeriodRepository.deleteById(firstMondayOfAugustFreeDay.getId());
        tutorialGroupFreePeriodRepository.deleteById(secondMondayOfAugustFreeDay.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void update_justReasonChange_shouldUpdateFreePeriodReason() throws Exception {
        // given
        var firstMondayOfAugustFreeDay = tutorialGroupUtilService.addTutorialGroupFreePeriod(exampleConfigurationId, FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59,
                "Holiday");
        var dto = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59, "Another Holiday");
        var numberOfFreePeriods = tutorialGroupFreePeriodRepository.findAllByTutorialGroupsConfigurationCourseId(exampleCourseId).size();

        // when
        request.putWithResponseBody(getTutorialGroupFreePeriodsPath(firstMondayOfAugustFreeDay.getId()), dto, TutorialGroupFreePeriodDTO.class, HttpStatus.OK);

        // then
        assertThat(tutorialGroupFreePeriodRepository.findAllByTutorialGroupsConfigurationCourseId(exampleCourseId)).hasSize(numberOfFreePeriods);
        var updatedFreePeriod = tutorialGroupFreePeriodRepository.findByIdElseThrow(firstMondayOfAugustFreeDay.getId());
        assertTutorialGroupFreePeriodCreatedCorrectlyFromDTO(updatedFreePeriod, dto);

        // cleanup
        tutorialGroupFreePeriodRepository.deleteById(firstMondayOfAugustFreeDay.getId());

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void delete_asInstructor_shouldActivatePreviouslyCancelledSessionsOnThatDate() throws Exception {
        // given
        var firstMondayOfAugustSession = this.buildAndSaveExampleIndividualTutorialGroupSession(exampleTutorialGroupId, FIRST_AUGUST_MONDAY_00_00);

        var firstOfAugustFreeDayDTO = createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_00_00, FIRST_AUGUST_MONDAY_23_59, "Holiday");
        var periodId = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(), firstOfAugustFreeDayDTO, TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED).id();

        firstMondayOfAugustSession = this.tutorialGroupSessionRepository.findByIdElseThrow(firstMondayOfAugustSession.getId());

        assertIndividualSessionIsCancelledOnDate(firstMondayOfAugustSession, FIRST_AUGUST_MONDAY_00_00, exampleTutorialGroupId, null);
        assertThat(firstMondayOfAugustSession.getTutorialGroupFreePeriod()).isNotNull();

        // when
        request.delete(getTutorialGroupFreePeriodsPath(periodId), HttpStatus.NO_CONTENT);

        // then
        firstMondayOfAugustSession = tutorialGroupSessionRepository.findByIdElseThrow(firstMondayOfAugustSession.getId());
        assertIndividualSessionIsActiveOnDate(firstMondayOfAugustSession, FIRST_AUGUST_MONDAY_00_00, exampleTutorialGroupId);
        assertThat(firstMondayOfAugustSession.getTutorialGroupFreePeriod()).isNull();

        // cleanup
        tutorialGroupSessionRepository.deleteById(firstMondayOfAugustSession.getId());

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void delete_sessionOnlyTouchesTheFreePeriod_shouldActivateSession() throws Exception {
        // sessions that only touch a free period were cancelled by it in the past, such rows still exist
        var periodId = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(),
                createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_12_00, FIRST_AUGUST_MONDAY_13_00, "Holiday"), TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED).id();
        var session = this.buildAndSaveExampleIndividualTutorialGroupSession(exampleTutorialGroupId, FIRST_AUGUST_MONDAY_00_00);
        session.setStatus(TutorialGroupSessionStatus.CANCELLED);
        session.setTutorialGroupFreePeriod(tutorialGroupFreePeriodRepository.findByIdElseThrow(periodId));
        session = tutorialGroupSessionRepository.save(session);

        request.delete(getTutorialGroupFreePeriodsPath(periodId), HttpStatus.NO_CONTENT);

        assertThat(tutorialGroupFreePeriodRepository.findById(periodId)).isEmpty();
        session = tutorialGroupSessionRepository.findByIdElseThrow(session.getId());
        assertIndividualSessionIsActiveOnDate(session, FIRST_AUGUST_MONDAY_00_00, exampleTutorialGroupId);
        assertThat(session.getTutorialGroupFreePeriod()).isNull();

        // cleanup
        tutorialGroupSessionRepository.deleteById(session.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void delete_cancelledSessionTouchesTheNextFreePeriod_shouldActivateSession() throws Exception {
        var session = this.buildAndSaveExampleIndividualTutorialGroupSession(exampleTutorialGroupId, FIRST_AUGUST_MONDAY_00_00);
        var periodId = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(),
                createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_12_00, "Holiday"), TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED).id();
        var nextPeriodId = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(),
                createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_12_00, FIRST_AUGUST_MONDAY_13_00, "Holiday"), TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED).id();

        request.delete(getTutorialGroupFreePeriodsPath(periodId), HttpStatus.NO_CONTENT);

        assertThat(tutorialGroupFreePeriodRepository.findById(periodId)).isEmpty();
        session = tutorialGroupSessionRepository.findByIdElseThrow(session.getId());
        assertIndividualSessionIsActiveOnDate(session, FIRST_AUGUST_MONDAY_00_00, exampleTutorialGroupId);
        assertThat(session.getTutorialGroupFreePeriod()).isNull();

        // cleanup
        tutorialGroupSessionRepository.deleteById(session.getId());
        tutorialGroupFreePeriodRepository.deleteById(nextPeriodId);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void delete_sessionWasCancelledManually_shouldStayCancelled() throws Exception {
        var session = this.buildAndSaveExampleIndividualTutorialGroupSession(exampleTutorialGroupId, FIRST_AUGUST_MONDAY_00_00);
        session.setStatus(TutorialGroupSessionStatus.CANCELLED);
        session.setStatusExplanation("The tutor is ill");
        session = tutorialGroupSessionRepository.save(session);
        var periodId = request.postWithResponseBody(getTutorialGroupFreePeriodsPath(),
                createTutorialGroupFreePeriodDTO(FIRST_AUGUST_MONDAY_10_00, FIRST_AUGUST_MONDAY_12_00, "Holiday"), TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED).id();

        request.delete(getTutorialGroupFreePeriodsPath(periodId), HttpStatus.NO_CONTENT);

        session = tutorialGroupSessionRepository.findByIdElseThrow(session.getId());
        assertIndividualSessionIsCancelledOnDate(session, FIRST_AUGUST_MONDAY_00_00, exampleTutorialGroupId, "The tutor is ill");

        // cleanup
        tutorialGroupSessionRepository.deleteById(session.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void create_shouldNotifyEachGroupOnceWithAllUpcomingSessions() throws Exception {
        TutorialGroup group = createTutorialGroupWithStudent();
        TutorialGroup otherGroup = createTutorialGroupWithStudent();
        buildAndSaveExampleIndividualTutorialGroupSession(group.getId(), FIRST_AUGUST_MONDAY_00_00);
        buildAndSaveExampleIndividualTutorialGroupSession(group.getId(), UPCOMING_SECOND_MONDAY);
        buildAndSaveExampleIndividualTutorialGroupSession(group.getId(), UPCOMING_FIRST_MONDAY);
        buildAndSaveExampleIndividualTutorialGroupSession(otherGroup.getId(), UPCOMING_SECOND_MONDAY);
        var sessionCancelledByTutor = buildAndSaveExampleIndividualTutorialGroupSession(otherGroup.getId(), UPCOMING_FIRST_MONDAY);
        sessionCancelledByTutor.setStatus(TutorialGroupSessionStatus.CANCELLED);
        tutorialGroupSessionRepository.save(sessionCancelledByTutor);

        createHoliday(FIRST_AUGUST_MONDAY_00_00, UPCOMING_THIRD_MONDAY, "  Semester break ");

        assertThat(notificationsOf(TEST_PREFIX + "student1")).extracting(CourseNotificationDTO::payload).containsExactlyInAnyOrder(
                new TutorialGroupSessionCancelledPayloadDTO(group.getTitle(), group.getId(), "12.01.2099 10:00 EET, 19.01.2099 10:00 EET", "Semester break"),
                new TutorialGroupSessionCancelledPayloadDTO(otherGroup.getTitle(), otherGroup.getId(), "19.01.2099 10:00 EET", "Semester break"));
        assertThat(notificationsOf(TEST_PREFIX + "tutor1")).as("not a student of the group").isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void update_shorterFreePeriod_shouldNotifyOnlyAboutReleasedSessions() throws Exception {
        TutorialGroup group = createTutorialGroupWithStudent();
        buildAndSaveExampleIndividualTutorialGroupSession(group.getId(), UPCOMING_FIRST_MONDAY);
        buildAndSaveExampleIndividualTutorialGroupSession(group.getId(), UPCOMING_SECOND_MONDAY);
        long periodId = createHoliday(UPCOMING_FIRST_MONDAY, UPCOMING_THIRD_MONDAY, "Holiday");

        request.putWithResponseBody(getTutorialGroupFreePeriodsPath(periodId), createTutorialGroupFreePeriodDTO(UPCOMING_FIRST_MONDAY, UPCOMING_SECOND_MONDAY, "Holiday"),
                TutorialGroupFreePeriodDTO.class, HttpStatus.OK);

        assertThat(notificationsOf(TEST_PREFIX + "student1")).extracting(CourseNotificationDTO::payload).containsExactlyInAnyOrder(
                new TutorialGroupSessionCancelledPayloadDTO(group.getTitle(), group.getId(), "12.01.2099 10:00 EET, 19.01.2099 10:00 EET", "Holiday"),
                new TutorialGroupSessionReactivatedPayloadDTO(group.getTitle(), group.getId(), "19.01.2099 10:00 EET"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void update_movedFreePeriod_shouldNotNotifyAboutSessionsThatStayCancelled() throws Exception {
        TutorialGroup group = createTutorialGroupWithStudent();
        buildAndSaveExampleIndividualTutorialGroupSession(group.getId(), UPCOMING_FIRST_MONDAY);
        buildAndSaveExampleIndividualTutorialGroupSession(group.getId(), UPCOMING_SECOND_MONDAY);
        buildAndSaveExampleIndividualTutorialGroupSession(group.getId(), UPCOMING_THIRD_MONDAY);
        long periodId = createHoliday(UPCOMING_FIRST_MONDAY, UPCOMING_THIRD_MONDAY, "Holiday");

        request.putWithResponseBody(getTutorialGroupFreePeriodsPath(periodId),
                createTutorialGroupFreePeriodDTO(UPCOMING_SECOND_MONDAY, UPCOMING_THIRD_MONDAY.plusDays(1), " Another holiday "), TutorialGroupFreePeriodDTO.class, HttpStatus.OK);

        assertThat(notificationsOf(TEST_PREFIX + "student1")).extracting(CourseNotificationDTO::payload).containsExactlyInAnyOrder(
                new TutorialGroupSessionCancelledPayloadDTO(group.getTitle(), group.getId(), "12.01.2099 10:00 EET, 19.01.2099 10:00 EET", "Holiday"),
                new TutorialGroupSessionReactivatedPayloadDTO(group.getTitle(), group.getId(), "12.01.2099 10:00 EET"),
                new TutorialGroupSessionCancelledPayloadDTO(group.getTitle(), group.getId(), "26.01.2099 10:00 EET", "Another holiday"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateOnlyReasonAndDelete_shouldNotifyOnlyAboutTheDeletion() throws Exception {
        TutorialGroup group = createTutorialGroupWithStudent();
        buildAndSaveExampleIndividualTutorialGroupSession(group.getId(), UPCOMING_FIRST_MONDAY);
        long periodId = createHoliday(UPCOMING_FIRST_MONDAY, UPCOMING_SECOND_MONDAY, "Holiday");
        var cancelledPayload = new TutorialGroupSessionCancelledPayloadDTO(group.getTitle(), group.getId(), "12.01.2099 10:00 EET", "Holiday");

        request.putWithResponseBody(getTutorialGroupFreePeriodsPath(periodId), createTutorialGroupFreePeriodDTO(UPCOMING_FIRST_MONDAY, UPCOMING_SECOND_MONDAY, "Another holiday"),
                TutorialGroupFreePeriodDTO.class, HttpStatus.OK);
        assertThat(notificationsOf(TEST_PREFIX + "student1")).extracting(CourseNotificationDTO::payload).containsExactly(cancelledPayload);

        request.delete(getTutorialGroupFreePeriodsPath(periodId), HttpStatus.NO_CONTENT);
        assertThat(notificationsOf(TEST_PREFIX + "student1")).extracting(CourseNotificationDTO::payload).containsExactlyInAnyOrder(cancelledPayload,
                new TutorialGroupSessionReactivatedPayloadDTO(group.getTitle(), group.getId(), "12.01.2099 10:00 EET"));
    }

    private TutorialGroup createTutorialGroupWithStudent() {
        return tutorialGroupUtilService.createTutorialGroup(exampleCourseId, generateRandomTitle(), "LoremIpsum1", 10, false, "LoremIpsum1", Language.ENGLISH.name(),
                userRepository.findOneByLogin(testPrefix + "tutor1").orElseThrow(), Set.of(userRepository.findOneByLogin(testPrefix + "student1").orElseThrow()));
    }

    private long createHoliday(LocalDateTime start, LocalDateTime end, String reason) throws Exception {
        return request
                .postWithResponseBody(getTutorialGroupFreePeriodsPath(), createTutorialGroupFreePeriodDTO(start, end, reason), TutorialGroupFreePeriodDTO.class, HttpStatus.CREATED)
                .id();
    }

    private TutorialGroupFreePeriodRequestDTO createTutorialGroupFreePeriodDTO(LocalDateTime startDate, LocalDateTime endDate, String reason) {
        return new TutorialGroupFreePeriodRequestDTO(startDate, endDate, reason);
    }

    private void assertTutorialGroupFreePeriodProperties(TutorialGroupFreePeriod tutorialGroupFreePeriod) {
        assertThat(tutorialGroupFreePeriod.getTutorialGroupsConfiguration().getId()).isEqualTo(exampleConfigurationId);
    }

    private void assertTutorialGroupFreePeriodCreatedCorrectlyFromDTO(TutorialGroupFreePeriod freePeriod, TutorialGroupFreePeriodRequestDTO dto) {
        assertThat(freePeriod.getStart()).isEqualTo(ZonedDateTime.of(dto.startDate().toLocalDate(), dto.startDate().toLocalTime(), ZoneId.of(exampleTimeZone)));
        assertThat(freePeriod.getEnd()).isEqualTo(ZonedDateTime.of(dto.endDate().toLocalDate(), dto.endDate().toLocalTime(), ZoneId.of(exampleTimeZone)));
        assertThat(freePeriod.getReason()).isEqualTo(dto.reason());
    }

    private void assertTutorialGroupFreePeriodDtoMatchesEntity(TutorialGroupFreePeriodDTO dto, TutorialGroupFreePeriod entity) {
        assertThat(dto.id()).isEqualTo(entity.getId());
        assertThat(dto.start().toInstant()).isEqualTo(entity.getStart().toInstant());
        assertThat(dto.end().toInstant()).isEqualTo(entity.getEnd().toInstant());
        assertThat(dto.reason()).isEqualTo(entity.getReason());
    }

}
