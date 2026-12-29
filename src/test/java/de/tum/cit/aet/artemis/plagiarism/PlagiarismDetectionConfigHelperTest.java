package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismDetectionConfig;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismDetectionConfigHelper;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;

class PlagiarismDetectionConfigHelperTest {

    private static final String ENTITY_NAME = "exercise";

    private static PlagiarismDetectionConfigDTO configWith(int similarityThreshold, int minimumScore, int minimumSize, int responsePeriod) {
        return new PlagiarismDetectionConfigDTO(null, false, false, responsePeriod, similarityThreshold, minimumScore, minimumSize);
    }

    @Test
    void shouldValidateDefaultConfig() {
        var config = PlagiarismDetectionConfigDTO.of(PlagiarismDetectionConfig.createDefault());

        assertThatCode(() -> PlagiarismDetectionConfigHelper.validatePlagiarismDetectionConfigOrThrow(config, ENTITY_NAME)).doesNotThrowAnyException();
    }

    @Test
    void shouldAllowNullConfigWhenCpcDisabled() {
        assertThatCode(() -> PlagiarismDetectionConfigHelper.validatePlagiarismDetectionConfigOrThrow(null, ENTITY_NAME)).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectSimilarityThresholdBelowRange() {
        var config = configWith(-1, 0, 50, 7);

        assertThatThrownBy(() -> PlagiarismDetectionConfigHelper.validatePlagiarismDetectionConfigOrThrow(config, ENTITY_NAME)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Similarity threshold must be between 0 and 100");
    }

    @Test
    void shouldRejectSimilarityThresholdAboveRange() {
        var config = configWith(101, 0, 50, 7);

        assertThatThrownBy(() -> PlagiarismDetectionConfigHelper.validatePlagiarismDetectionConfigOrThrow(config, ENTITY_NAME)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Similarity threshold must be between 0 and 100");
    }

    @Test
    void shouldRejectMinimumScoreOutsideRange() {
        var config = configWith(90, 101, 50, 7);

        assertThatThrownBy(() -> PlagiarismDetectionConfigHelper.validatePlagiarismDetectionConfigOrThrow(config, ENTITY_NAME)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Minimum score must be between 0 and 100");
    }

    @Test
    void shouldRejectNegativeMinimumSize() {
        var config = configWith(90, 0, -1, 7);

        assertThatThrownBy(() -> PlagiarismDetectionConfigHelper.validatePlagiarismDetectionConfigOrThrow(config, ENTITY_NAME)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Minimum size must be >= 0");
    }

    @Test
    void shouldRejectResponsePeriodOutsideRange() {
        var config = configWith(90, 0, 50, 5);

        assertThatThrownBy(() -> PlagiarismDetectionConfigHelper.validatePlagiarismDetectionConfigOrThrow(config, ENTITY_NAME)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Response period must be between 7 and 31 days");
    }

    @Test
    void shouldRejectMinimumScoreBelowRange() {
        var config = configWith(90, -1, 50, 7);

        assertThatThrownBy(() -> PlagiarismDetectionConfigHelper.validatePlagiarismDetectionConfigOrThrow(config, ENTITY_NAME)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Minimum score must be between 0 and 100");
    }

    @Test
    void shouldRejectResponsePeriodAboveRange() {
        var config = configWith(90, 0, 50, 32);

        assertThatThrownBy(() -> PlagiarismDetectionConfigHelper.validatePlagiarismDetectionConfigOrThrow(config, ENTITY_NAME)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("Response period must be between 7 and 31 days");
    }

    @ParameterizedTest
    @CsvSource({ "0, 0, 0, 7", "100, 100, 0, 31" })
    void shouldAcceptTheBoundsOfEveryRange(int similarityThreshold, int minimumScore, int minimumSize, int responsePeriod) {
        var config = configWith(similarityThreshold, minimumScore, minimumSize, responsePeriod);

        assertThatCode(() -> PlagiarismDetectionConfigHelper.validatePlagiarismDetectionConfigOrThrow(config, ENTITY_NAME)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource({ "-1, 0, 0, invalidSimilarityThreshold", "101, 0, 0, invalidSimilarityThreshold", "50, -1, 0, invalidMinimumScore", "50, 101, 0, invalidMinimumScore",
            "50, 0, -1, invalidMinimumSize" })
    void shouldRejectDetectionParametersOutOfRange(int similarityThreshold, int minimumScore, int minimumSize, String errorKey) {
        assertThatThrownBy(() -> PlagiarismDetectionConfigHelper.validateDetectionParametersOrThrow(similarityThreshold, minimumScore, minimumSize, ENTITY_NAME))
                .isInstanceOfSatisfying(BadRequestAlertException.class, exception -> assertThat(exception.getErrorKey()).isEqualTo(errorKey));
    }

    @ParameterizedTest
    @CsvSource({ "0, 0, 0", "100, 100, 0", "50, 0, 2147483647" })
    void shouldAcceptDetectionParametersAtTheLimits(int similarityThreshold, int minimumScore, int minimumSize) {
        assertThatCode(() -> PlagiarismDetectionConfigHelper.validateDetectionParametersOrThrow(similarityThreshold, minimumScore, minimumSize, ENTITY_NAME))
                .doesNotThrowAnyException();
    }
}
