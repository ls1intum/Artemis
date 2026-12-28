package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.InitializationState;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamParticipationRowDTO(long id, long exerciseId, InitializationState initializationState, ZonedDateTime initializationDate, ZonedDateTime individualDueDate,
        int attempt, Long submissionId, boolean programming, String repositoryUri, String branch, String buildPlanId) {
}
