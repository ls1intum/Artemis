package de.tum.cit.aet.artemis.modeling.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.dto.ResultDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDataDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseFieldsDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionDTO;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Read DTO for an {@link ExampleParticipation} of a modeling exercise, as exposed on the single modeling-exercise detail
 * endpoint. Carries the example submission with a minimal projection of its (example) submission so the example
 * submission management page can render the diagram size and the "example assessment created" marker.
 * <p>
 * The nested submission projection is intentionally purpose-built and minimal (it does not reference the not-yet-existing
 * {@code ModelingSubmissionResponseDTO}): the management page reads {@code submission.model} (to compute the diagram
 * size) and {@code submission.results} (to flag whether an example assessment exists).
 *
 * @param id              the example submission id
 * @param title           the title, null if it has none
 * @param usedForTutorial whether this example submission is used for the tutorial
 * @param submission      the minimal example modeling-submission projection
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ModelingExampleSubmissionDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable String title,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean usedForTutorial, ExampleModelingSubmissionDTO submission) implements Serializable {

    /**
     * Minimal projection of the example {@link ModelingSubmission} the example-submission management page reads.
     *
     * @param id              the submission id
     * @param model           the UML model (diagram-size computation on the management page)
     * @param explanationText the explanation text of the submission
     * @param submitted       whether the submission was submitted
     * @param results         the results; the page shows whether there is one
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExampleModelingSubmissionDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, String model, String explanationText, Boolean submitted,
            List<ResultDTO> results) implements Serializable {

        /**
         * The example-submission edit page echoes the exercise detail response back into its save PUT, where this
         * projection is deserialized into the abstract {@link de.tum.cit.aet.artemis.exercise.domain.Submission}.
         * That type resolves its subtype from this discriminator, so it must stay on the wire (the entity payload
         * carried it via {@code @JsonTypeInfo}); without it the PUT fails as unreadable.
         *
         * @return the constant submission type discriminator
         */
        @JsonProperty("submissionExerciseType")
        public String submissionExerciseType() {
            return "modeling";
        }
    }

    /**
     * Converts an {@link ExampleParticipation} into a {@link ModelingExampleSubmissionDTO}.
     *
     * @param exampleParticipation the example submission to convert (may be {@code null})
     * @return the converted DTO, or {@code null} if the input was {@code null}
     */
    public static ModelingExampleSubmissionDTO of(ExampleParticipation exampleParticipation) {
        if (exampleParticipation == null) {
            return null;
        }
        ExampleModelingSubmissionDTO submission = null;
        if (exampleParticipation.getSubmission() instanceof ModelingSubmission modelingSubmission) {
            List<ResultDTO> results = Hibernate.isInitialized(modelingSubmission.getResults()) && modelingSubmission.getResults() != null
                    ? modelingSubmission.getResults().stream().map(ResultDTO::of).toList()
                    : null;
            submission = new ExampleModelingSubmissionDTO(modelingSubmission.getId(), modelingSubmission.getModel(), modelingSubmission.getExplanationText(),
                    modelingSubmission.isSubmitted(), results);
        }
        return new ModelingExampleSubmissionDTO(exampleParticipation.getId(), exampleParticipation.getTitle(), exampleParticipation.isUsedForTutorial(), submission);
    }

    /**
     * Maps the example submissions of an exercise. Each result repeats its submission and participation without their content.
     *
     * @param rows     the rows of the examples, ordered by example, submission and result
     * @param exercise the exercise the examples belong to
     * @return the example submissions
     */
    public static Set<ModelingExampleSubmissionDTO> ofRows(List<ModelingExampleSubmissionRowDTO> rows, ExerciseDataDTO exercise) {
        return rows.stream().collect(Collectors.groupingBy(ModelingExampleSubmissionRowDTO::exampleId, LinkedHashMap::new, Collectors.toCollection(ArrayList::new))).values()
                .stream().map(rowsOfExample -> ofExample(rowsOfExample, exercise)).collect(Collectors.toSet());
    }

    private static ModelingExampleSubmissionDTO ofExample(List<ModelingExampleSubmissionRowDTO> rows, ExerciseDataDTO exercise) {
        ModelingExampleSubmissionRowDTO example = rows.getFirst();
        ExampleModelingSubmissionDTO submission = null;
        if (example.submissionId() != null) {
            List<ResultDTO> results = rows.stream().filter(row -> row.resultId() != null && example.submissionId().equals(row.submissionId())).map(row -> result(row, exercise))
                    .toList();
            submission = new ExampleModelingSubmissionDTO(example.submissionId(), example.model(), example.explanationText(), Boolean.TRUE.equals(example.submitted()), results);
        }
        return new ModelingExampleSubmissionDTO(example.exampleId(), example.title(), Boolean.TRUE.equals(example.usedForTutorial()), submission);
    }

    private static ResultDTO result(ModelingExampleSubmissionRowDTO row, ExerciseDataDTO exercise) {
        ExerciseFieldsDTO fields = exercise.fields();
        var participation = new ParticipationDTO(row.exampleId(), Boolean.TRUE.equals(row.testRun()), ExampleParticipation.TYPE, row.initializationState(), null,
                exercise.toParticipationExerciseDTO());
        var submission = new SubmissionDTO(row.submissionId(), Boolean.TRUE.equals(row.submitted()), row.submissionType(), row.submissionDate(), null, null, participation,
                fields.type().getValue(), false, null, null);
        return new ResultDTO(row.resultId(), row.completionDate(), row.successful(), row.score(), Boolean.TRUE.equals(row.rated()), submission, participation, null,
                row.assessmentType(), row.correctionRound(), row.hasComplaint(), null, null, row.resultExerciseId());
    }
}
