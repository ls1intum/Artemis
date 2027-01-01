package de.tum.cit.aet.artemis.lecture.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/** Private resume state for one recording. Times refer to media seconds, independent of playback speed. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureUnitProgressDTO(@Schema(requiredMode = REQUIRED) double position, @Schema(requiredMode = REQUIRED) double duration,
        @Schema(requiredMode = REQUIRED) long version, @Schema(requiredMode = REQUIRED) double watchedSeconds, @Schema(requiredMode = REQUIRED) ZonedDateTime updatedAt) {
}
