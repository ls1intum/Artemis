package de.tum.cit.aet.artemis.assessment.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.dto.ParticipationRowDTO;

/**
 * What the export of the exercise scores reads from a result and its participation.
 *
 * @param resultId       the id of the result
 * @param score          the score in percent
 * @param completionDate when the assessment was completed
 * @param submissionId   the id of the submission
 * @param participation  the participation with its participant, without the members of a team
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExportedResultRowDTO(long resultId, @Nullable Double score, @Nullable ZonedDateTime completionDate, long submissionId, ParticipationRowDTO participation) {
}
