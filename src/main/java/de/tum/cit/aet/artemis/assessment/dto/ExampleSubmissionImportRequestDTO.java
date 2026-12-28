package de.tum.cit.aet.artemis.assessment.dto;

import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * How a student submission is used after it became an example for the assessment training.
 *
 * @param title           the title tutors see, null for none
 * @param usedForTutorial true if tutors assess the example themselves, false if they read the assessment and confirm it
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExampleSubmissionImportRequestDTO(@Nullable @Size(max = 255) String title, boolean usedForTutorial) {
}
