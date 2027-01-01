package de.tum.cit.aet.artemis.exercise.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.dto.ResultDTO;

/**
 * A submission with its results and their feedback.
 *
 * @param submission the submission
 * @param results    the results, ordered by id
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionWithFeedbackDTO(SubmissionRowDTO submission, List<ResultWithFeedbackDTO> results) {

    public SubmissionWithFeedbackDTO withResults(List<ResultWithFeedbackDTO> results) {
        return new SubmissionWithFeedbackDTO(submission, results);
    }

    /**
     * Maps the results together with the submission and participation nested in each of them.
     *
     * @param participation the participation of the submission
     * @return the results in their order
     */
    public List<ResultDTO> toResultDTOs(ParticipationDTO participation) {
        SubmissionDTO submissionDTO = submission.toSubmissionDTO(participation);
        return results.stream().map(result -> ResultDTO.of(result, submissionDTO, participation)).toList();
    }
}
