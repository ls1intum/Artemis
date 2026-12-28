package de.tum.cit.aet.artemis.text.dto;

import java.io.Serializable;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Read DTO for an {@link ExampleParticipation} of a text exercise, as exposed on the single text-exercise detail endpoint.
 * Carries the example submission with its (example) results so the management UI can render and manage example submissions.
 *
 * @param id              the example submission id
 * @param title           the title, null if it has none
 * @param usedForTutorial whether this example submission is used for the tutorial
 * @param submission      the example text submission (with its results)
 */
@Schema(name = "TextExampleSubmissionDTO")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExampleSubmissionDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable String title,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean usedForTutorial, TextSubmissionResponseDTO submission) implements Serializable {

    /**
     * Converts an {@link ExampleParticipation} into an {@link ExampleSubmissionDTO}.
     *
     * @param exampleParticipation the example submission to convert (may be {@code null})
     * @return the converted DTO, or {@code null} if the input was {@code null}
     */
    public static ExampleSubmissionDTO of(ExampleParticipation exampleParticipation) {
        if (exampleParticipation == null) {
            return null;
        }
        TextSubmissionResponseDTO submission = exampleParticipation.getSubmission() instanceof TextSubmission textSubmission ? TextSubmissionResponseDTO.of(textSubmission) : null;
        return new ExampleSubmissionDTO(exampleParticipation.getId(), exampleParticipation.getTitle(), exampleParticipation.isUsedForTutorial(), submission);
    }
}
