package de.tum.cit.aet.artemis.hyperion.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * @param question       an unresolved teaching decision
 * @param recommendation an editable requirement that can stand on its own in the brief
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseBriefQuestionDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 180) String question,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 300) String recommendation) {
}
