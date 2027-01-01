package de.tum.cit.aet.artemis.exercise.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.InitializationState;

/**
 * A submission of an example participation.
 *
 * @param participationId     the id of the example participation
 * @param initializationState the state of the participation
 * @param submission          the submission
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExampleSubmissionRowDTO(long participationId, @Nullable InitializationState initializationState, SubmissionRowDTO submission) {
}
