package de.tum.cit.aet.artemis.exam.dto.examevent;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.event.ExamAttendanceCheckEvent;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.SchemaProperty;

/**
 * A DTO for the {@link de.tum.cit.aet.artemis.exam.domain.event.ExamAttendanceCheckEvent} entity.
 */
@Schema(requiredProperties = { "eventType" })
@SchemaProperty(name = "eventType", schema = @Schema(type = "string", allowableValues = { "examAttendanceCheck" }))
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamAttendanceCheckEventDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdDate,
        String text) implements ExamLiveEventBaseDTO {

    public static ExamAttendanceCheckEventDTO of(ExamAttendanceCheckEvent examAttendanceCheckEvent) {
        return new ExamAttendanceCheckEventDTO(examAttendanceCheckEvent.getId(), examAttendanceCheckEvent.getCreatedDate(), examAttendanceCheckEvent.getTextContent());
    }
}
