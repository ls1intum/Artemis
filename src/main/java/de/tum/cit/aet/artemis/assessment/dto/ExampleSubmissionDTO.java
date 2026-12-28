package de.tum.cit.aet.artemis.assessment.dto;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.exercise.domain.Submission;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExampleSubmissionDTO(long id, @Nullable String title, boolean usedForTutorial, long submissionId, @Nullable String assessmentExplanation) {

    /**
     * Convert an ExampleParticipation entity to a ExampleSubmissionDTO.
     *
     * @param exampleParticipation the ExampleParticipation to convert
     * @return a DTO representation
     * @throws BadRequestAlertException if submission or submission id is missing
     */
    public static ExampleSubmissionDTO of(@NotNull ExampleParticipation exampleParticipation) {
        Long exampleSubmissionId = exampleParticipation.getId();
        if (exampleSubmissionId == null) {
            throw new BadRequestAlertException("No example submission was provided.", "exampleSubmission", "exampleSubmission.isNull");
        }
        Submission submission = exampleParticipation.getSubmission();
        if (submission == null) {
            throw new BadRequestAlertException("This example submission has no solution attached.", "exampleSubmission", "exampleSubmission.submissionIsNull");
        }
        Long submissionId = submission.getId();
        if (submissionId == null) {
            throw new BadRequestAlertException("The submission must be saved before it can be converted.", "exampleSubmission", "exampleSubmission.submissionIdMissing");
        }
        return new ExampleSubmissionDTO(exampleSubmissionId, exampleParticipation.getTitle(), exampleParticipation.isUsedForTutorial(), submissionId,
                exampleParticipation.getAssessmentExplanation());
    }
}
