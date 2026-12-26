package de.tum.cit.aet.artemis.hyperion.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO describing the filter's accept/reject decision for one generated quiz question together with the verdicts it was derived from.
 * <p>
 * The filter accepts, repairs or rejects a question; a repaired question is accepted and stored in its repaired form. The aggregate score is
 * one for an accepted question and zero for a rejected one. Decisions of the earlier filter, which scored every mode, keep their scores and
 * carry no repair flag.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "The filter's decision for one generated quiz question and the per-mode verdicts behind it")
public record QuizQuestionFilterDecisionDTO(@Schema(description = "Whether the question passed the filter") boolean accepted,
        @Schema(description = "From 0 to 1, higher is better: 1 when the filter accepted or repaired the question, 0 when it rejected it") double aggregateScore,
        @NotEmpty @Schema(description = "One verdict per failure mode") List<@Valid QuizQuestionFilterVerdictDTO> verdicts,
        @Schema(description = "The filter's overall rationale") String rationale,
        @Schema(description = "Whether the filter repaired the question; the stored question is the repaired one") @Nullable Boolean repaired) {
}
