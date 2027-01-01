package de.tum.cit.aet.artemis.text.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;

import org.hibernate.Hibernate;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.dto.ResultDTO;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithFeedbackDTO;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/**
 * Read DTO for a {@link TextSubmission} as exposed in the tutor assessment views (for-assessment, without-assessment, text-editor).
 * <p>
 * The {@code results} use the assessment {@link ResultDTO} so the assessor is carried to the client. The caller is expected to
 * have already locked / filtered / hidden details on the entity before invoking the factory.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TextSubmissionAssessmentDTO(Long id, Boolean submitted, ZonedDateTime submissionDate, String text, Language language, List<TextBlockDTO> blocks,
        List<ResultDTO> results) implements Serializable {

    /**
     * Converts a {@link TextSubmission} into a {@link TextSubmissionAssessmentDTO}.
     *
     * @param submission to convert
     * @return the converted DTO, or {@code null} if the submission is {@code null}
     */
    public static TextSubmissionAssessmentDTO of(TextSubmission submission) {
        if (submission == null) {
            return null;
        }

        List<TextBlockDTO> blocks = null;
        if (Hibernate.isInitialized(submission.getBlocks()) && submission.getBlocks() != null) {
            blocks = submission.getBlocks().stream().filter(Objects::nonNull).map(TextBlockDTO::of).toList();
        }

        List<ResultDTO> results = null;
        if (Hibernate.isInitialized(submission.getResults()) && submission.getResults() != null) {
            results = submission.getResults().stream().filter(Objects::nonNull).map(ResultDTO::of).toList();
        }

        return new TextSubmissionAssessmentDTO(submission.getId(), submission.isSubmitted(), submission.getSubmissionDate(), submission.getText(), submission.getLanguage(), blocks,
                results);
    }

    /**
     * Maps a submission of the text editor.
     *
     * @param submission    the submission with the results the viewer may see
     * @param participation the participation nested in the results
     * @param blocks        the text blocks that the feedback refers to
     * @return the submission
     */
    public static TextSubmissionAssessmentDTO of(SubmissionWithFeedbackDTO submission, ParticipationDTO participation, List<TextBlockDTO> blocks) {
        SubmissionRowDTO row = submission.submission();
        return new TextSubmissionAssessmentDTO(row.id(), row.submitted(), row.submissionDate(), row.text(), row.language(), blocks, submission.toResultDTOs(participation));
    }

    /**
     * @return the submission shown before the first one is saved
     */
    public static TextSubmissionAssessmentDTO empty() {
        return new TextSubmissionAssessmentDTO(null, false, null, null, null, null, null);
    }
}
