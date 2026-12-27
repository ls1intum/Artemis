package de.tum.cit.aet.artemis.course;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.SQLException;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseConfiguration;
import de.tum.cit.aet.artemis.course.dto.CourseConfigurationResponseDTO;
import de.tum.cit.aet.artemis.course.dto.CourseManagementDTO;
import de.tum.cit.aet.artemis.course.repository.CourseConfigurationRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

/**
 * Verifies that the data-privacy settings held on a course's {@link CourseConfiguration} survive an ordinary course
 * edit. Both directions matter and both are easy to break by changing a fetch plan:
 * <ul>
 * <li>the read path must return the persisted configuration, otherwise the settings form initializes its controls from
 * the defaults and posts those back;</li>
 * <li>the write path must load the permanent configuration before {@code CourseUpdateDTO.applyTo} can update its
 * settings while preserving its identity and retention bookkeeping.</li>
 * </ul>
 */
class CourseConfigurationUpdateIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "courseconfigupdate";

    @Autowired
    private CourseConfigurationRepository courseConfigurationRepository;

    @Autowired
    private DataSource dataSource;

    private Course course;

    private ZonedDateTime warningSentDate;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 0, 0, 0, 1);
        course = courseUtilService.createEnrolledCourse(TEST_PREFIX);

        // A course an instructor has opted out of grade relevance for, placed under a data-retention hold (e.g. a
        // pending objection) and already warned about the upcoming student-data reset.
        warningSentDate = ZonedDateTime.now().minusDays(40);
        CourseConfiguration configuration = new CourseConfiguration();
        configuration.setCourse(course);
        configuration.setGradeRelevant(false);
        configuration.setDataRetentionHold(true);
        configuration.setResetWarningSentDate(warningSentDate);
        course.setCourseConfiguration(configuration);
        courseUtilService.saveWithConfigurations(course);
    }

    private CourseManagementDTO updateCourse(long courseId, Object courseToUpdate) throws Exception {
        JsonMapper mapper = request.getObjectMapper();
        var coursePart = new MockMultipartFile("course", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsString(courseToUpdate).getBytes());
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/course/courses/" + courseId).file(coursePart).contentType(MediaType.MULTIPART_FORM_DATA_VALUE);
        MvcResult result = request.performMvcRequest(builder).andExpect(status().isOk()).andReturn();
        return mapper.readValue(result.getResponse().getContentAsString(), CourseManagementDTO.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateCoursePersistsPresentationAssessmentsEnabled(boolean enabled) throws Exception {
        var configuration = courseConfigurationRepository.findByCourseId(course.getId()).orElseThrow();
        configuration.setPresentationAssessmentsEnabled(!enabled);
        courseConfigurationRepository.save(configuration);
        CourseManagementDTO loaded = request.get("/api/course/courses/" + course.getId() + "/for-instructor", HttpStatus.OK, CourseManagementDTO.class);
        ObjectNode update = request.getObjectMapper().valueToTree(loaded);
        update.put("presentationAssessmentsEnabled", enabled);

        updateCourse(course.getId(), update);

        assertThat(courseConfigurationRepository.findByCourseId(course.getId()).orElseThrow().isPresentationAssessmentsEnabled()).isEqualTo(enabled);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateCoursePreservesOmittedPresentationAssessmentsEnabled(boolean enabled) throws Exception {
        var configuration = courseConfigurationRepository.findByCourseId(course.getId()).orElseThrow();
        configuration.setPresentationAssessmentsEnabled(enabled);
        courseConfigurationRepository.save(configuration);
        CourseManagementDTO loaded = request.get("/api/course/courses/" + course.getId() + "/for-instructor", HttpStatus.OK, CourseManagementDTO.class);
        ObjectNode update = request.getObjectMapper().valueToTree(loaded);
        update.remove("presentationAssessmentsEnabled");
        update.put("description", "Unrelated change preserving presentation settings");

        updateCourse(course.getId(), update);

        assertThat(courseConfigurationRepository.findByCourseId(course.getId()).orElseThrow().isPresentationAssessmentsEnabled()).isEqualTo(enabled);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getCourse_asInstructor_shouldExposePersistedDataPrivacySettings() throws Exception {
        CourseManagementDTO loaded = request.get("/api/course/courses/" + course.getId() + "/for-instructor", HttpStatus.OK, CourseManagementDTO.class);
        CourseConfigurationResponseDTO configuration = loaded.courseConfiguration();

        // The settings form reads course.courseConfiguration to initialize its controls, so an absent configuration
        // would silently fall back to the defaults (grade-relevant, not held).
        assertThat(configuration).isNotNull();
        assertThat(configuration.gradeRelevant()).isFalse();
        assertThat(configuration.dataRetentionHold()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateCourse_unrelatedChange_shouldPreserveDataPrivacySettingsAndRetentionBookkeeping() throws Exception {
        long configurationId = courseConfigurationRepository.findByCourseId(course.getId()).orElseThrow().getId();

        // Reopen the course the way the settings form does, then save an unrelated field.
        CourseManagementDTO loaded = request.get("/api/course/courses/" + course.getId() + "/for-instructor", HttpStatus.OK, CourseManagementDTO.class);
        CourseConfigurationResponseDTO configuration = loaded.courseConfiguration();
        assertThat(configuration).isNotNull();
        ObjectNode update = request.getObjectMapper().valueToTree(loaded);
        update.put("description", "Unrelated description change");
        copyConfigurationToUpdateRequest(update, configuration);

        CourseManagementDTO updated = updateCourse(course.getId(), update);

        assertThat(updated.description()).isEqualTo("Unrelated description change");
        assertThat(updated.courseConfiguration()).isNotNull();
        assertThat(updated.courseConfiguration().gradeRelevant()).isFalse();
        assertThat(updated.courseConfiguration().dataRetentionHold()).isTrue();

        CourseConfiguration persisted = courseConfigurationRepository.findByCourseId(course.getId()).orElseThrow();
        assertThat(persisted.isGradeRelevant()).isFalse();
        assertThat(persisted.isDataRetentionHold()).isTrue();
        // Updated in place rather than replaced: a new row would have dropped the retention bookkeeping below.
        assertThat(persisted.getId()).isEqualTo(configurationId);
        assertThat(persisted.getResetWarningSentDate()).isNotNull();
        // Compared with a tolerance because the database rounds to millisecond precision.
        assertThat(persisted.getResetWarningSentDate().toInstant()).isCloseTo(warningSentDate.toInstant(), within(1, ChronoUnit.SECONDS));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateCourse_missingConfigurationRow_shouldRepairItInsteadOfFailing() throws Exception {
        // The form is opened while the course is complete, then the row goes missing like after a creation that failed half-way.
        CourseManagementDTO loaded = request.get("/api/course/courses/" + course.getId() + "/for-instructor", HttpStatus.OK, CourseManagementDTO.class);
        assertThat(loaded.courseConfiguration()).isNotNull();
        ObjectNode update = request.getObjectMapper().valueToTree(loaded);
        update.put("description", "Edited after the repair");
        copyConfigurationToUpdateRequest(update, loaded.courseConfiguration());
        deleteConfigurationRow(course.getId());
        assertThat(courseConfigurationRepository.findByCourseId(course.getId())).isEmpty();

        CourseManagementDTO updated = updateCourse(course.getId(), update);

        assertThat(updated.description()).isEqualTo("Edited after the repair");
        CourseConfiguration persisted = courseConfigurationRepository.findByCourseId(course.getId()).orElseThrow();
        assertThat(persisted.isGradeRelevant()).as("the submitted settings are stored on the repaired row").isFalse();
        assertThat(persisted.isDataRetentionHold()).isTrue();
    }

    private void deleteConfigurationRow(long courseId) {
        // The test pool disables auto-commit, so the delete is committed on a connection of its own.
        try (var connection = dataSource.getConnection(); var statement = connection.prepareStatement("DELETE FROM course_configuration WHERE course_id = ?")) {
            connection.setAutoCommit(true);
            statement.setLong(1, courseId);
            statement.executeUpdate();
        }
        catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void copyConfigurationToUpdateRequest(ObjectNode update, CourseConfigurationResponseDTO configuration) {
        update.put("gradeRelevant", configuration.gradeRelevant());
        update.put("dataRetentionHold", configuration.dataRetentionHold());
        update.put("autoOrchestratorEnabled", configuration.autoOrchestratorEnabled());
        update.put("debounceWindowSecondsOverride", configuration.debounceWindowSecondsOverride());
        update.put("maxDailyOrchestrationOverride", configuration.maxDailyOrchestrationOverride());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void changingCourseShortNameIsRejectedWithoutPersistingOtherEdits() throws Exception {
        String originalTitle = course.getTitle();
        String originalShortName = course.getShortName();
        var loaded = request.get("/api/course/courses/" + course.getId() + "/for-instructor", HttpStatus.OK, CourseManagementDTO.class);
        ObjectNode update = request.getObjectMapper().valueToTree(loaded);
        update.put("shortName", originalShortName + "changed");
        update.put("title", "Must not be saved");
        var part = new MockMultipartFile("course", "", MediaType.APPLICATION_JSON_VALUE, request.getObjectMapper().writeValueAsBytes(update));
        request.performMvcRequest(MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/course/courses/" + course.getId()).file(part)).andExpect(status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.errorKey").value("shortNameCannotChange"));
        var persisted = courseRepository.findByIdElseThrow(course.getId());
        assertThat(persisted.getTitle()).isEqualTo(originalTitle);
        assertThat(persisted.getShortName()).isEqualTo(originalShortName);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void removingTheTimeZoneIsRejectedWithBadRequestAndKeepsTheStoredOne(boolean explicitNull) throws Exception {
        course.setTimeZone("Europe/Berlin");
        courseRepository.save(course);
        var loaded = request.get("/api/course/courses/" + course.getId() + "/for-instructor", HttpStatus.OK, CourseManagementDTO.class);
        ObjectNode update = request.getObjectMapper().valueToTree(loaded);
        update.put("title", "Must not be saved");
        if (explicitNull) {
            update.putNull("timeZone");
        }
        else {
            update.remove("timeZone");
        }
        var part = new MockMultipartFile("course", "", MediaType.APPLICATION_JSON_VALUE, request.getObjectMapper().writeValueAsBytes(update));
        request.performMvcRequest(MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/course/courses/" + course.getId()).file(part)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("timeZoneCannotBeRemoved"));
        var persisted = courseRepository.findByIdElseThrow(course.getId());
        assertThat(persisted.getTimeZone()).isEqualTo("Europe/Berlin");
        assertThat(persisted.getTitle()).isNotEqualTo("Must not be saved");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateCourseKeepsTheStoredIconWhenTheRequestNamesAnotherFile() throws Exception {
        course.setCourseIcon("stored-icon.png");
        courseRepository.save(course);
        String storedIcon = courseRepository.findByIdElseThrow(course.getId()).getCourseIcon();
        var loaded = request.get("/api/course/courses/" + course.getId() + "/for-instructor", HttpStatus.OK, CourseManagementDTO.class);
        ObjectNode update = request.getObjectMapper().valueToTree(loaded);
        update.put("courseIcon", "icon-of-another-course.png");
        var part = new MockMultipartFile("course", "", MediaType.APPLICATION_JSON_VALUE, request.getObjectMapper().writeValueAsBytes(update));

        request.performMvcRequest(MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/course/courses/" + course.getId()).file(part)).andExpect(status().isOk());

        assertThat(courseRepository.findByIdElseThrow(course.getId()).getCourseIcon()).isEqualTo(storedIcon).doesNotContain("icon-of-another-course");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void allowedComplaintsReportsRemainingAllowanceAndRejectsTeamWithoutMembership() throws Exception {
        course.setMaxComplaints(3);
        course.setMaxTeamComplaints(null);
        course.setMaxComplaintTimeDays(7);
        courseRepository.save(course);
        String url = "/api/course/courses/" + course.getId() + "/allowed-complaints";
        assertThat(assertThatDb(() -> request.get(url, HttpStatus.OK, Long.class)).hasBeenCalledAtMostTimesExcludingLtiOriginRefresh(3)).isEqualTo(3L);
        request.performMvcRequest(MockMvcRequestBuilders.get(url).param("teamMode", "true")).andExpect(status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.errorKey").value("noAssignedTeamInCourse"));
        course.setMaxComplaintTimeDays(0);
        courseRepository.save(course);
        request.performMvcRequest(MockMvcRequestBuilders.get(url)).andExpect(status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.errorKey").value("complaintsDisabled"));
    }

}
