package de.tum.cit.aet.artemis.hyperion.dto;

import java.util.List;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO describing what the setup of Smart Quizzes finds in a course: its competencies and the lecture units with material, so that the setup can
 * say why the pool has nothing to generate from, such as when no competency links the units.
 *
 * @param competencyCount   the competencies of the course
 * @param unitsWithMaterial the lecture units of the course with material the pool can read, linked to a competency or not
 * @param unlinkedUnits     the lecture units with material that no competency of the course links, in the order of the course
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "What the setup of Smart Quizzes finds in a course: its competencies and the lecture units with material that no competency links")
public record QuizQuestionPoolSetupMaterialDTO(@Schema(description = "Competencies of the course", requiredMode = Schema.RequiredMode.REQUIRED) int competencyCount,
        @Schema(description = "Lecture units of the course with material the pool can read: the content of a text unit, the stored PDF or the transcript of an attachment video unit, linked to a competency or not", requiredMode = Schema.RequiredMode.REQUIRED) int unitsWithMaterial,
        @NotNull @Schema(description = "The lecture units with material that no competency of the course links, in the order of the course; absent when there are none") List<QuizQuestionPoolUnlinkedUnitDTO> unlinkedUnits) {
}
