package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A submission together with the student participation it belongs to.
 *
 * @param submission    the submission
 * @param participation the participation of the submission
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionWithParticipationRowDTO(SubmissionRowDTO submission, ParticipationRowDTO participation) {
}
