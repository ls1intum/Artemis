package de.tum.cit.aet.artemis.course;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.course.domain.CourseConfiguration;
import de.tum.cit.aet.artemis.course.dto.CourseUpdateDTO;

class CourseUpdateDTOTest {

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void omittedPresentationFlagPreservesExistingValue(boolean enabled) throws Exception {
        CourseConfiguration configuration = new CourseConfiguration();
        configuration.setPresentationAssessmentsEnabled(enabled);
        CourseUpdateDTO dto = JsonObjectMapper.get().readValue("{}", CourseUpdateDTO.class);

        dto.applyConfigurationTo(configuration);

        assertThat(dto.presentationAssessmentsEnabled()).isNull();
        assertThat(configuration.isPresentationAssessmentsEnabled()).isEqualTo(enabled);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void explicitPresentationFlagUpdatesExistingValue(boolean enabled) throws Exception {
        CourseConfiguration configuration = new CourseConfiguration();
        configuration.setPresentationAssessmentsEnabled(!enabled);
        CourseUpdateDTO dto = JsonObjectMapper.get().readValue("{\"presentationAssessmentsEnabled\":" + enabled + "}", CourseUpdateDTO.class);

        dto.applyConfigurationTo(configuration);

        assertThat(configuration.isPresentationAssessmentsEnabled()).isEqualTo(enabled);
    }
}
