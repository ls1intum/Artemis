package de.tum.cit.aet.artemis.course;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.ZonedDateTime;

import jakarta.validation.Validator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.util.CourseRequestUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseCreateDTO;
import de.tum.cit.aet.artemis.course.dto.CourseManagementDTO;
import de.tum.cit.aet.artemis.course.dto.CourseUpdateDTO;
import de.tum.cit.aet.artemis.course.repository.CourseConfigurationRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class CourseHomeTeachingContextIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String PREFIX = "hometeachingcontext";

    @Autowired
    private CourseConfigurationRepository configurations;

    @Autowired
    private Validator validator;

    private Course course;

    private long configurationId;

    private ZonedDateTime warning;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(PREFIX, 0, 0, 0, 1);
        course = courseUtilService.createEnrolledCourse(PREFIX);
        var configuration = configurations.findByCourseId(course.getId()).orElseThrow();
        configuration.setCourse(course);
        configuration.setStudentWelcomeContext("Learn by exploring, reflecting, and trying again.");
        configuration.setGradeRelevant(false);
        configuration.setDataRetentionHold(true);
        warning = ZonedDateTime.now().minusDays(40).withNano(0);
        configuration.setResetWarningSentDate(warning);
        configuration.setAutoOrchestratorEnabled(true);
        configuration.setDebounceWindowSecondsOverride(12);
        configuration.setMaxDailyOrchestrationOverride(4);
        course.setCourseConfiguration(configuration);
        configurations.saveAndFlush(configuration);
        configurationId = configurations.findByCourseId(course.getId()).orElseThrow().getId();
    }

    @Test
    @WithMockUser(username = PREFIX + "instructor1", roles = "USER")
    void contextUpdatePreservesConfigurationAndOmissionPreservesContext() throws Exception {
        JsonMapper mapper = request.getObjectMapper();
        JsonMapper mapperWithEmptyValues = CourseRequestUtilService.withEmptyValues(mapper);

        update(mapper, "Work together and explain your reasoning.", 200);
        assertPreserved("Work together and explain your reasoning.");
        assertThat(mapper.writeValueAsString(CourseRequestUtilService.toCourseUpdateDTO(course, null))).doesNotContain("studentWelcomeContext");
        update(mapper, null, 200);
        assertPreserved("Work together and explain your reasoning.");
        assertThat(mapperWithEmptyValues.writeValueAsString(CourseRequestUtilService.toCourseUpdateDTO(course, null))).contains("\"studentWelcomeContext\":null");
        update(mapperWithEmptyValues, null, 200);
        assertPreserved("Work together and explain your reasoning.");
        update(mapperWithEmptyValues, "", 200);
        assertPreserved(null);
    }

    @Test
    @WithMockUser(username = PREFIX + "instructor1", roles = "USER")
    void rejectsOverlongContextAndAcceptsBoundary() throws Exception {
        update(request.getObjectMapper(), "x".repeat(2001), 400);
        assertPreserved("Learn by exploring, reflecting, and trying again.");
        update(request.getObjectMapper(), "x".repeat(2000), 200);
        assertPreserved("x".repeat(2000));
    }

    @Test
    void createDtoCarriesTeachingContext() {
        course.setShortName(PREFIX + "new");
        var created = courseRepository.saveWithDefaultConfigurations(createRequest("Learn through practice.").toCourse());
        assertThat(configurations.findByCourseId(created.getId()).orElseThrow().getStudentWelcomeContext()).isEqualTo("Learn through practice.");
    }

    @Test
    void createValidationAccepts2000AndRejects2001Characters() {
        assertThat(validator.validate(createRequest("x".repeat(2000)))).isEmpty();
        assertThat(validator.validate(createRequest("x".repeat(2001)))).anyMatch(v -> v.getPropertyPath().toString().equals("studentWelcomeContext"));
    }

    private CourseCreateDTO createRequest(String studentWelcomeContext) {
        course.getCourseConfiguration().setStudentWelcomeContext(studentWelcomeContext);
        return CourseRequestUtilService.toCourseCreateDTO(course);
    }

    private void update(JsonMapper mapper, String studentWelcomeContext, int expected) throws Exception {
        CourseUpdateDTO update = CourseRequestUtilService.toCourseUpdateDTO(course, studentWelcomeContext);
        var part = new MockMultipartFile("course", "", MediaType.APPLICATION_JSON_VALUE, mapper.writeValueAsBytes(update));
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/course/courses/" + course.getId()).file(part);
        request.performMvcRequest(builder).andExpect(status().is(expected));
    }

    private void assertPreserved(String context) throws Exception {
        var configuration = configurations.findByCourseId(course.getId()).orElseThrow();
        var loaded = request.get("/api/course/courses/" + course.getId() + "/for-instructor", HttpStatus.OK, CourseManagementDTO.class);
        assertThat(loaded.courseConfiguration().studentWelcomeContext()).isEqualTo(context);
        assertThat(configuration.getId()).isEqualTo(configurationId);
        assertThat(configuration.getStudentWelcomeContext()).isEqualTo(context);
        assertThat(configuration.isGradeRelevant()).isFalse();
        assertThat(configuration.isDataRetentionHold()).isTrue();
        assertThat(configuration.isAutoOrchestratorEnabled()).isTrue();
        assertThat(configuration.getDebounceWindowSecondsOverride()).isEqualTo(12);
        assertThat(configuration.getMaxDailyOrchestrationOverride()).isEqualTo(4);
        assertThat(configuration.getResetWarningSentDate().toInstant()).isEqualTo(warning.toInstant());
    }
}
