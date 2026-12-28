package de.tum.cit.aet.artemis.plagiarism.domain;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.plagiarism.service.ContinuousPlagiarismControlService;

/**
 * Validates settings of permanent plagiarism detection configurations and of manually started plagiarism checks.
 *
 * @see ContinuousPlagiarismControlService
 * @see PlagiarismDetectionConfig
 */
public final class PlagiarismDetectionConfigHelper {

    private PlagiarismDetectionConfigHelper() {
    }

    /**
     * Validates the plagiarism detection config that a request carries. Throws a BadRequestAlertException if invalid.
     *
     * Rules:
     * - similarityThreshold must be between 0 and 100
     * - minimumScore must be between 0 and 100
     * - minimumSize must be >= 0
     * - continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod must be between 7 and 31
     *
     * @param config     the requested config, or null if the request carries none, which is always valid: the stored one or the defaults apply
     * @param entityName entity name for error construction
     */
    public static void validatePlagiarismDetectionConfigOrThrow(@Nullable PlagiarismDetectionConfigDTO config, String entityName) {
        if (config == null) {
            return;
        }
        validateDetectionParametersOrThrow(config.similarityThreshold(), config.minimumScore(), config.minimumSize(), entityName);
        int responsePeriod = config.continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod();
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
