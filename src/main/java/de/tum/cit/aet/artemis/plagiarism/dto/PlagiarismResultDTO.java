package de.tum.cit.aet.artemis.plagiarism.dto;

import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Transfers information about plagiarism checks result and its statistics
 *
 * @param plagiarismResult      the plagiarism result to be transferred
 * @param plagiarismResultStats the statistics regarding the plagiarism result
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PlagiarismResultDTO(PlagiarismResultDetailsDTO plagiarismResult, PlagiarismResultStatsDTO plagiarismResultStats) {

    /**
     * Adds the statistics to a plagiarism result.
     *
     * @param plagiarismResult the result with the submissions of its comparisons
     * @param createdBy        the login of the user who started the detection
     * @return the result and its statistics
     */
    public static PlagiarismResultDTO of(PlagiarismResultDetailsDTO plagiarismResult, @Nullable String createdBy) {
        var comparisons = plagiarismResult.comparisons();
        int numberOfDetectedSubmissions = (int) comparisons.stream()
                .flatMap(comparison -> Stream.of(comparison.submissionA().submissionId(), comparison.submissionB().submissionId())).distinct().count();
        var similarities = comparisons.stream().mapToDouble(PlagiarismComparisonDTO::similarity).summaryStatistics();
        double maximalSimilarity = comparisons.isEmpty() ? 0.0 : similarities.getMax();
        return new PlagiarismResultDTO(plagiarismResult, new PlagiarismResultStatsDTO(numberOfDetectedSubmissions, similarities.getAverage(), maximalSimilarity, createdBy));
    }
}
