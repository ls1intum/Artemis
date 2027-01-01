package de.tum.cit.aet.artemis.plagiarism.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;

/**
 * Database projection of a plagiarism comparison without its submissions and matches.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PlagiarismComparisonRowDTO(long id, double similarity, PlagiarismStatus status) {
}
