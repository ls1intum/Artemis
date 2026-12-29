package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismDetectionConfig;

/**
 * Pins the defaults and the value semantics of the plagiarism detection configuration.
 */
class PlagiarismDetectionConfigTest {

    private static PlagiarismDetectionConfig configWithNonDefaultSettings() {
        PlagiarismDetectionConfig config = new PlagiarismDetectionConfig();
        config.setContinuousPlagiarismControlEnabled(true);
        // the two flags differ, so assigning one to the other is noticed
        config.setContinuousPlagiarismControlPostDueDateChecksEnabled(false);
        config.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(14);
        config.setSimilarityThreshold(77);
        config.setMinimumScore(33);
        config.setMinimumSize(55);
        return config;
    }

    private static PlagiarismDetectionConfig storedConfig(long id) {
        PlagiarismDetectionConfig config = PlagiarismDetectionConfig.createDefault();
        config.setId(id);
        return config;
    }

    @Test
    void createDefaultHasTheDocumentedDefaults() {
        PlagiarismDetectionConfig config = PlagiarismDetectionConfig.createDefault();

        assertThat(config.isContinuousPlagiarismControlEnabled()).isFalse();
        assertThat(config.isContinuousPlagiarismControlPostDueDateChecksEnabled()).isFalse();
        assertThat(config.getContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod()).isEqualTo(7);
        assertThat(config.getSimilarityThreshold()).isEqualTo(90);
        assertThat(config.getMinimumScore()).isZero();
        assertThat(config.getMinimumSize()).isEqualTo(50);
    }

    @Test
    void configurationsAreEqualWhenRowAndEverySettingAreEqual() {
        PlagiarismDetectionConfig config = storedConfig(1L);

        assertThat(config).isEqualTo(config);
        assertThat(config).isEqualTo(storedConfig(1L)).hasSameHashCodeAs(storedConfig(1L));
        assertThat(config).isNotEqualTo(null);
        assertThat(config).isNotEqualTo("not a configuration");
        assertThat(config).as("another row").isNotEqualTo(storedConfig(2L));
        assertThat(PlagiarismDetectionConfig.createDefault()).as("a row that is not stored has no identity to compare").isNotEqualTo(PlagiarismDetectionConfig.createDefault());
    }

    @Test
    void configurationsWithTheSameRowDifferWhenAnySettingDiffers() {
        PlagiarismDetectionConfig base = storedConfig(1L);

        PlagiarismDetectionConfig enabled = storedConfig(1L);
        enabled.setContinuousPlagiarismControlEnabled(true);
        PlagiarismDetectionConfig postDueDate = storedConfig(1L);
        postDueDate.setContinuousPlagiarismControlPostDueDateChecksEnabled(true);
        PlagiarismDetectionConfig period = storedConfig(1L);
        period.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(8);
        PlagiarismDetectionConfig threshold = storedConfig(1L);
        threshold.setSimilarityThreshold(91);
        PlagiarismDetectionConfig score = storedConfig(1L);
        score.setMinimumScore(1);
        PlagiarismDetectionConfig size = storedConfig(1L);
        size.setMinimumSize(51);

        assertThat(List.of(enabled, postDueDate, period, threshold, score, size)).allSatisfy(changed -> assertThat(base).isNotEqualTo(changed));
    }

    @Test
    void toStringListsEverySetting() {
        PlagiarismDetectionConfig config = configWithNonDefaultSettings();

        assertThat(config.toString()).contains("continuousPlagiarismControlEnabled=true", "continuousPlagiarismControlPostDueDateChecksEnabled=false",
                "continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod=14", "similarityThreshold=77", "minimumScore=33", "minimumSize=55");
    }
}
