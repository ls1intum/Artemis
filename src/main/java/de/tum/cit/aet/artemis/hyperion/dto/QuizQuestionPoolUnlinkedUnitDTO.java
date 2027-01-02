package de.tum.cit.aet.artemis.hyperion.dto;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO naming a lecture unit with material that no competency of its course links, so that the pool cannot generate from it.
 *
 * @param lectureUnitId the lecture unit
 * @param name          the name of the unit
 * @param lectureTitle  the title of its lecture
 * @param atlasReadable whether the Atlas orchestrator can link the unit to competencies: it reads the content of a text unit and the description
 *                          of an attachment video unit, but neither its PDF nor its transcript
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "A lecture unit with material that no competency of its course links")
public record QuizQuestionPoolUnlinkedUnitDTO(@NotNull @Schema(description = "Id of the lecture unit") Long lectureUnitId,
        @Schema(description = "Name of the lecture unit") @Nullable String name, @Schema(description = "Title of the lecture of the unit") @Nullable String lectureTitle,
        @Schema(description = "Whether the Atlas orchestrator can link the unit to competencies: it reads the content of a text unit and the description of an attachment video unit, but neither its PDF nor its transcript") boolean atlasReadable) {
}
