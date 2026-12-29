package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Identifies the team of a participation displayed in the assessment queue, without exposing its members.
 *
 * @param participationId the participation id
 * @param id              the team id used for the team details link
 * @param shortName       the team short name; absent when an import stored an empty one
 * @param submission      the submission displayed in the queue
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AssessmentQueueTeamDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long participationId, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id,
        String shortName, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) SubmissionResponseDTO submission) {
}
