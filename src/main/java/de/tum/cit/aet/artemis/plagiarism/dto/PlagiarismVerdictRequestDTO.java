package de.tum.cit.aet.artemis.plagiarism.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;

/**
 * DTO carrying the non-null verdict, optional verdict message (at most 1000 characters), and optional point deduction (0 to 100 percent) for a plagiarism case.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PlagiarismVerdictRequestDTO(@NotNull PlagiarismVerdict verdict, @Size(max = 1000) String verdictMessage, @Min(0) @Max(100) int verdictPointDeduction) {
}
