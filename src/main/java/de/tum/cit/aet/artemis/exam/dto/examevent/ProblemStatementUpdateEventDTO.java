package de.tum.cit.aet.artemis.exam.dto.examevent;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.SchemaProperty;

/**
 * A DTO for the {@link de.tum.cit.aet.artemis.exam.domain.event.ProblemStatementUpdateEvent} entity.
 */
@Schema(requiredProperties = { "eventType" })
@SchemaProperty(name = "eventType", schema = @Schema(type = "string", allowableValues = { "problemStatementUpdate" }))
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ProblemStatementUpdateEventDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdDate,
        String text, String problemStatement, long exerciseId, String exerciseName) implements ExamLiveEventBaseDTO {

}
