package de.tum.cit.aet.artemis.exercise.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.AssessmentNoteRowDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;

/**
 * A result with its stored feedback.
 *
 * @param result         the result with its assessor
 * @param feedbacks      the feedback, ordered by id
 * @param assessmentNote the internal note, null if there is none or the view does not show it
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ResultWithFeedbackDTO(SubmissionResultRowDTO result, List<FeedbackItemDTO> feedbacks, @Nullable AssessmentNoteRowDTO assessmentNote) {

    /**
     * Leaves out what {@link Result#filterSensitiveInformation()} removes: the assessor, the internal note and the private part of the grading instructions.
     *
     * @return the result for students
     */
    public ResultWithFeedbackDTO withoutSensitiveInformation() {
        return new ResultWithFeedbackDTO(result.withoutAssessor(), feedbacks.stream().map(FeedbackItemDTO::withoutGradingInstructionDetails).toList(), null);
    }

    public ResultWithFeedbackDTO withoutAssessor() {
        return new ResultWithFeedbackDTO(result.withoutAssessor(), feedbacks, assessmentNote);
    }

    public ResultWithFeedbackDTO withoutFeedback() {
        return new ResultWithFeedbackDTO(result, List.of(), assessmentNote);
    }
}
