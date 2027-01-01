package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Submission information nested in a participation response.
 *
 * @param id                     the unique identifier of the submission
 * @param submitted              whether the submission was submitted, if known
 * @param submissionDate         the submission time, if available
 * @param submissionExerciseType the exercise-type discriminator of the submission
 * @param commitHash             the programming commit hash, if this is a programming submission
 * @param text                   the submitted text when included for a start response
 * @param language               the submitted text language when included for a start response
 * @param model                  the submitted model when included for a start response
 * @param explanationText        the submitted model explanation when included for a start response
 * @param filePath               the submitted file path when included for a start response
 * @param results                initialized lean results, or absent when results were not loaded
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ParticipationSubmissionDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable Boolean submitted, @Nullable ZonedDateTime submissionDate,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, allowableValues = {
                "programming", "modeling", "quiz", "text", "file-upload" }) String submissionExerciseType,
        @Nullable String commitHash, @Nullable String text, @Nullable Language language, @Nullable String model, @Nullable String explanationText, @Nullable String filePath,
        @Nullable List<ParticipationSubmissionResultDTO> results){

    /**
     * Creates a response DTO from a submission without initializing lazy results.
     *
     * @param submission     the submission to map
     * @param includeContent whether subtype-specific submission content should be included
     * @return the submission response
     */
    public static ParticipationSubmissionDTO of(Submission submission, boolean includeContent) {
        return of(submission, includeContent, null);
    }

    /**
     * Creates a response DTO from a submission, mapping only the results whose id is contained in {@code visibleResultIds}.
     *
     * @param submission       the submission to map
     * @param includeContent   whether subtype-specific submission content should be included
     * @param visibleResultIds the ids of the results that may be mapped, or {@code null} to map every loaded result
     * @return the submission response
     */
    public static ParticipationSubmissionDTO of(Submission submission, boolean includeContent, @Nullable Set<Long> visibleResultIds) {
        List<ParticipationSubmissionResultDTO> resultDTOs = null;
        if (submission.getResults() != null && Hibernate.isInitialized(submission.getResults())) {
            resultDTOs = submission.getResults().stream().filter(Objects::nonNull).filter(result -> visibleResultIds == null || visibleResultIds.contains(result.getId()))
                    .map(ParticipationSubmissionResultDTO::of).toList();
        }
        String commitHash = submission instanceof ProgrammingSubmission programmingSubmission ? programmingSubmission.getCommitHash() : null;
        String text = null;
        Language language = null;
        String model = null;
        String explanationText = null;
        String filePath = null;
        if (includeContent) {
            switch (submission) {
                case TextSubmission textSubmission -> {
                    text = textSubmission.getText();
                    language = textSubmission.getLanguage();
                }
                case ModelingSubmission modelingSubmission -> {
                    model = modelingSubmission.getModel();
                    explanationText = modelingSubmission.getExplanationText();
                }
                case FileUploadSubmission fileUploadSubmission -> filePath = fileUploadSubmission.getFilePath();
                // A quiz submission's submitted answers are deliberately not part of this payload.
                default -> {
                }
            }
        }
        return new ParticipationSubmissionDTO(submission.getId(), submission.isSubmitted(), submission.getSubmissionDate(), submission.getSubmissionExerciseType(), commitHash,
                text, language, model, explanationText, filePath, resultDTOs);
    }
}
