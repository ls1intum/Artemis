package de.tum.cit.aet.artemis.plagiarism.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Database projection of a match between the submissions of a plagiarism comparison.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PlagiarismMatchRowDTO(long comparisonId, int startA, int startB, int length) {
}
