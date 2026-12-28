package de.tum.cit.aet.artemis.course;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import de.tum.cit.aet.artemis.core.util.CourseRequestUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseAthenaConfig;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigUpdateDTO;
import de.tum.cit.aet.artemis.course.dto.CourseManagementDTO;
import de.tum.cit.aet.artemis.course.dto.CourseUpdateDTO;
import de.tum.cit.aet.artemis.course.repository.CourseAthenaConfigRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

/**
 * Verifies that flipping a course's Athena grading feedback flag ({@link CourseAthenaConfig#isGradingFeedbackEnabled()})
 * republishes Athena due-date scheduling for the course's existing exercises.
 * <p>
 * Without this, {@code AthenaScheduleService} only (re)schedules an exercise when it is individually created/updated or
 * on server startup: enabling the flag for an existing course would leave already-existing exercises unscheduled until
 * the next restart, and disabling it would leave an already-scheduled task running and still sending student
 * submissions to Athena.
 */
class CourseAthenaSchedulingUpdateIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "athenaschedupdate";

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private CourseAthenaConfigRepository courseAthenaConfigRepository;

    private Course course;

    private ProgrammingExercise programmingExercise;

    private TextExercise textExercise;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 0, 0, 0, 1);
        course = courseUtilService.createEnrolledCourse(TEST_PREFIX);

        programmingExercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course);
        textExercise = textExerciseUtilService.createIndividualTextExercise(course, ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(3),
                ZonedDateTime.now().plusDays(5));

        // Exercise creation above may already interact with the spy; isolate assertions to the update call under test.
        reset(instanceMessageSendService);
    }

    private void persistCourseGradingFeedbackEnabled(boolean enabled) {
        Course persisted = courseRepository.findByIdElseThrow(course.getId());
        CourseAthenaConfig athenaConfig = new CourseAthenaConfig();
        athenaConfig.setCourse(persisted);
        athenaConfig.setGradingFeedbackEnabled(enabled);
        persisted.setAthenaConfig(athenaConfig);
        courseUtilService.saveWithConfigurations(persisted);
    }

    private CourseAthenaConfigDTO updateAthenaConfig(CourseAthenaConfigUpdateDTO update) throws Exception {
        return request.patchWithResponseBody("/api/course/courses/" + course.getId() + "/athena-configuration", update, CourseAthenaConfigDTO.class, HttpStatus.OK);
    }

    private CourseManagementDTO updateCourse(CourseUpdateDTO update) throws Exception {
        MvcResult result = updateCourse(update, HttpStatus.OK);
        return request.getObjectMapper().readValue(result.getResponse().getContentAsString(), CourseManagementDTO.class);
    }

    private MvcResult updateCourse(CourseUpdateDTO update, HttpStatus expectedStatus) throws Exception {
        var coursePart = new MockMultipartFile("course", "", MediaType.APPLICATION_JSON_VALUE, request.getObjectMapper().writeValueAsBytes(update));
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/course/courses/" + update.id()).file(coursePart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);
        return request.performMvcRequest(builder).andExpect(status().is(expectedStatus.value())).andReturn();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAthenaConfig_enablingGradingFeedback_reschedulesExistingExercises() throws Exception {
        var updated = updateAthenaConfig(new CourseAthenaConfigUpdateDTO(true, null, null, null));

        assertThat(updated.gradingFeedbackEnabled()).isTrue();
        verify(instanceMessageSendService).sendProgrammingExerciseSchedule(programmingExercise.getId());
        verify(instanceMessageSendService).sendTextExerciseSchedule(textExercise.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAthenaConfig_disablingGradingFeedback_reschedulesExistingExercises() throws Exception {
        persistCourseGradingFeedbackEnabled(true);
        reset(instanceMessageSendService);

        var updated = updateAthenaConfig(new CourseAthenaConfigUpdateDTO(false, null, null, null));

        assertThat(updated.gradingFeedbackEnabled()).isFalse();
        verify(instanceMessageSendService).sendProgrammingExerciseSchedule(programmingExercise.getId());
        verify(instanceMessageSendService).sendTextExerciseSchedule(textExercise.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAthenaConfig_gradingFeedbackResentUnchanged_doesNotRescheduleExercises() throws Exception {
        persistCourseGradingFeedbackEnabled(true);
        reset(instanceMessageSendService);

        // Whether the flag changed is decided by the statement that writes it, so a request restating the value it
        // already has updates no row and must not republish scheduling.
        var updated = updateAthenaConfig(new CourseAthenaConfigUpdateDTO(true, null, null, null));

        assertThat(updated.gradingFeedbackEnabled()).isTrue();
        verify(instanceMessageSendService, never()).sendProgrammingExerciseSchedule(programmingExercise.getId());
        verify(instanceMessageSendService, never()).sendTextExerciseSchedule(textExercise.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateAthenaConfig_onlyFormativeFeedbackChanged_doesNotRescheduleExercises() throws Exception {
        var updated = updateAthenaConfig(new CourseAthenaConfigUpdateDTO(null, true, null, null));

        assertThat(updated.formativeFeedbackEnabled()).isTrue();
        assertThat(updated.gradingFeedbackEnabled()).isFalse();
        verify(instanceMessageSendService, never()).sendProgrammingExerciseSchedule(programmingExercise.getId());
        verify(instanceMessageSendService, never()).sendTextExerciseSchedule(textExercise.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateCourse_doesNotRescheduleExercises() throws Exception {
        // The course update endpoint no longer carries the Athena configuration, so saving the course settings must
        // neither change the flags nor touch Athena scheduling.
        persistCourseGradingFeedbackEnabled(true);
        reset(instanceMessageSendService);

        CourseManagementDTO loaded = request.get("/api/course/courses/" + course.getId(), HttpStatus.OK, CourseManagementDTO.class);
        CourseManagementDTO updated = updateCourse(CourseRequestUtilService.toCourseUpdateDTO(loaded, "Unrelated description change"));

        assertThat(updated.description()).isEqualTo("Unrelated description change");
        // The response must still report the stored flag, so the client does not cache a course that claims Athena is off
        assertThat(updated.athenaGradingFeedbackEnabled()).isTrue();
        assertThat(courseAthenaConfigRepository.findByCourseId(course.getId()).orElseThrow().isGradingFeedbackEnabled()).isTrue();
        verify(instanceMessageSendService, never()).sendProgrammingExerciseSchedule(programmingExercise.getId());
        verify(instanceMessageSendService, never()).sendTextExerciseSchedule(textExercise.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateCourse_preservesDefaultConfigurationAndLaterSwitch() throws Exception {
        var originalConfigId = courseAthenaConfigRepository.findAthenaConfigIdByCourseId(course.getId());
        assertThat(originalConfigId).isPresent();

        CourseManagementDTO loaded = request.get("/api/course/courses/" + course.getId(), HttpStatus.OK, CourseManagementDTO.class);
        CourseUpdateDTO unchanged = CourseRequestUtilService.toCourseUpdateDTO(loaded, loaded.description());
        updateCourse(unchanged);

        var configId = courseAthenaConfigRepository.findAthenaConfigIdByCourseId(course.getId());
        assertThat(configId).isEqualTo(originalConfigId);

        // The switch reuses that configuration, and saving the course again leaves it attached.
        updateAthenaConfig(new CourseAthenaConfigUpdateDTO(true, null, null, null));
        CourseManagementDTO updated = updateCourse(unchanged);

        assertThat(courseAthenaConfigRepository.findAthenaConfigIdByCourseId(course.getId())).isEqualTo(configId);
        assertThat(updated.athenaGradingFeedbackEnabled()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor2", roles = "USER")
    void updateCourse_asInstructorOfAnotherCourse_isForbiddenAndPreservesConfig() throws Exception {
        userUtilService.addInstructor(TEST_PREFIX + "instructor2");
        var originalConfigId = courseAthenaConfigRepository.findAthenaConfigIdByCourseId(course.getId());
        assertThat(originalConfigId).isPresent();

        updateCourse(CourseRequestUtilService.toCourseUpdateDTO(course), HttpStatus.FORBIDDEN);

        assertThat(courseAthenaConfigRepository.findAthenaConfigIdByCourseId(course.getId())).isEqualTo(originalConfigId);
    }
}
