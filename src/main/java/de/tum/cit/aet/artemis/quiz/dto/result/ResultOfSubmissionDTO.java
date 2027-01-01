package de.tum.cit.aet.artemis.quiz.dto.result;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ResultOfSubmissionDTO(long submissionId, ResultAfterEvaluationDTO result) {
}
