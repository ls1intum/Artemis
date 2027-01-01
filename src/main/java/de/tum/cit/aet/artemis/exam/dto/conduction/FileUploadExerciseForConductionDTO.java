package de.tum.cit.aet.artemis.exam.dto.conduction;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * File-upload-exercise-specific fields carried in the conduction payload (unwrapped into the exercise object). The
 * example solution is already stripped from the entity before this factory runs.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FileUploadExerciseForConductionDTO(String filePattern) {
}
