package de.tum.cit.aet.artemis.fileupload.dto;

import static java.util.Objects.requireNonNullElse;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismDetectionConfig;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;

/**
 * DTO for plagiarism-detection settings of a file upload exercise.
 *
 * @param continuousPlagiarismControlEnabled                             whether continuous plagiarism control is enabled
 * @param continuousPlagiarismControlPostDueDateChecksEnabled            whether checks continue after the due date
 * @param continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod the student response period in days
 * @param similarityThreshold                                            the minimum similarity percentage
 * @param minimumScore                                                   the minimum submission score
 * @param minimumSize                                                    the minimum submission size
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FileUploadPlagiarismDetectionConfigDTO(@Nullable Boolean continuousPlagiarismControlEnabled, @Nullable Boolean continuousPlagiarismControlPostDueDateChecksEnabled,
        @Nullable Integer continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod, @Nullable Integer similarityThreshold, @Nullable Integer minimumScore,
        @Nullable Integer minimumSize) {

    /**
     * Creates a response DTO from a plagiarism-detection configuration.
     *
     * @param config the configuration to map
     * @return the mapped configuration
     */
    public static FileUploadPlagiarismDetectionConfigDTO of(PlagiarismDetectionConfigDTO config) {
        return new FileUploadPlagiarismDetectionConfigDTO(config.continuousPlagiarismControlEnabled(), config.continuousPlagiarismControlPostDueDateChecksEnabled(),
                config.continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(), config.similarityThreshold(), config.minimumScore(), config.minimumSize());
    }

    /**
     * Returns the settings of a create or import request; a value that the request leaves out gets the current default.
     *
     * @return the requested plagiarism-detection settings
     */
    public PlagiarismDetectionConfigDTO toPlagiarismDetectionConfigDTO() {
        PlagiarismDetectionConfig defaults = PlagiarismDetectionConfig.createDefault();
        return new PlagiarismDetectionConfigDTO(null, requireNonNullElse(continuousPlagiarismControlEnabled, defaults.isContinuousPlagiarismControlEnabled()),
                requireNonNullElse(continuousPlagiarismControlPostDueDateChecksEnabled, defaults.isContinuousPlagiarismControlPostDueDateChecksEnabled()),
                requireNonNullElse(continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod, defaults.getContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod()),
                requireNonNullElse(similarityThreshold, defaults.getSimilarityThreshold()), requireNonNullElse(minimumScore, defaults.getMinimumScore()),
                requireNonNullElse(minimumSize, defaults.getMinimumSize()));
    }
}
