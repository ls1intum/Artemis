package de.tum.cit.aet.artemis.modeling.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;

/** An example of a modeling exercise with its submission, if it has one, and one result of the submission, if there is one. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ModelingExampleSubmissionRowDTO(long exampleId, @Nullable String title, @Nullable Boolean usedForTutorial, @Nullable Boolean testRun,
        @Nullable InitializationState initializationState, @Nullable Long submissionId, @Nullable String model, @Nullable String explanationText, @Nullable Boolean submitted,
        @Nullable SubmissionType submissionType, @Nullable ZonedDateTime submissionDate, @Nullable Long resultId, @Nullable ZonedDateTime completionDate,
        @Nullable Boolean successful, @Nullable Double score, @Nullable Boolean rated, @Nullable AssessmentType assessmentType, @Nullable Integer correctionRound,
        @Nullable Boolean hasComplaint, @Nullable Long resultExerciseId) {
}
