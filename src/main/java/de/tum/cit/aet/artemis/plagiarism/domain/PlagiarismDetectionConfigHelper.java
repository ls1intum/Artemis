package de.tum.cit.aet.artemis.plagiarism.domain;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.plagiarism.service.ContinuousPlagiarismControlService;

/**
 * Applies and validates settings of permanent plagiarism detection configurations.
 *
 * @see ContinuousPlagiarismControlService
 * @see PlagiarismDetectionConfig
 */
public final class PlagiarismDetectionConfigHelper {

    private PlagiarismDetectionConfigHelper() {
    }

    /**
     * Sets given parameters as corresponding values of plagiarism checks config in the given exercise.
     *
     * @param exercise            exercise with existing plagiarism checks config
     * @param similarityThreshold similarityThreshold to set for the given exercise
     * @param minimumScore        similarityThreshold to set for the given exercise
     * @param minimumSize         similarityThreshold to set for the given exercise
     */
    public static void updateWithTemporaryParameters(Exercise exercise, int similarityThreshold, int minimumScore, int minimumSize) {
        var config = new PlagiarismDetectionConfig();
        config.setSimilarityThreshold(similarityThreshold);
        config.setMinimumScore(minimumScore);
        config.setMinimumSize(minimumSize);
        exercise.setPlagiarismDetectionConfig(config);
    }

    /**
     * Applies the submitted plagiarism detection config to the given managed exercise before validation and persistence.
     *
     * Semantics:
     * - a null DTO leaves the existing config untouched (an omitted field preserves the current value);
     * - an existing config is updated in place, preserving its identity and avoiding orphan-removal DELETE/INSERT churn;
     * - a missing config is created from the DTO and attached to the exercise's slot.
     *
     * Nothing is stored here: the configuration holds the key to its exercise and is not part of it, so after saving the
     * exercise the caller applies the slot's configuration with {@code PlagiarismDetectionConfigRepository.applyTo}, which
     * updates the permanent row of that exercise in place.
     *
     * @param exercise  the managed exercise to update
     * @param configDto the submitted plagiarism detection config (or {@code null})
     */
    public static void applyToExercise(Exercise exercise, @Nullable PlagiarismDetectionConfigDTO configDto) {
        if (configDto == null) {
            return;
        }
        PlagiarismDetectionConfig existingConfig = exercise.getPlagiarismDetectionConfig();
        if (existingConfig != null) {
            configDto.applyTo(existingConfig);
        }
        else {
            exercise.setPlagiarismDetectionConfig(configDto.toEntity());
        }
    }

    /**
     * Validates the plagiarism detection config of the given exercise. Throws a BadRequestAlertException if invalid.
     *
     * Rules:
     * - similarityThreshold must be between 0 and 100 if config present
     * - minimumScore must be between 0 and 100 if config present
     * - minimumSize must be >= 0 if config present
     * - continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod must be between 7 and 31 if config present
     * - If continuousPlagiarismControlEnabled is true, config must not be null
     *
     * @param exercise   the exercise whose config should be validated
     * @param entityName entity name for error construction
     */
    public static void validatePlagiarismDetectionConfigOrThrow(Exercise exercise, String entityName) {
        var config = exercise.getPlagiarismDetectionConfig();
        if (config == null) {
            // allowed when CPC disabled
            return;
        }
        validateDetectionParametersOrThrow(config.getSimilarityThreshold(), config.getMinimumScore(), config.getMinimumSize(), entityName);
        int responsePeriod = config.getContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod();
        if (responsePeriod < 7 || responsePeriod > 31) {
            throw new BadRequestAlertException("Response period must be between 7 and 31 days", entityName, "invalidResponsePeriod");
        }
    }

    /**
     * Validates the detection parameters shared by permanent configurations and manually started plagiarism checks.
     * Manual checks call this before any submission is loaded.
     *
     * @param similarityThreshold the similarity threshold in percent, between 0 and 100
     * @param minimumScore        the minimum score in percent, between 0 and 100
     * @param minimumSize         the minimum submission size, at least 0
     * @param entityName          entity name for error construction
     */
    public static void validateDetectionParametersOrThrow(int similarityThreshold, int minimumScore, int minimumSize, String entityName) {
        if (similarityThreshold < 0 || similarityThreshold > 100) {
            throw new BadRequestAlertException("Similarity threshold must be between 0 and 100", entityName, "invalidSimilarityThreshold");
        }
        if (minimumScore < 0 || minimumScore > 100) {
            throw new BadRequestAlertException("Minimum score must be between 0 and 100", entityName, "invalidMinimumScore");
        }
        if (minimumSize < 0) {
            throw new BadRequestAlertException("Minimum size must be >= 0", entityName, "invalidMinimumSize");
        }
    }
}
