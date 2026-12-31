package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;

/**
 * The stored fields of a programming submission that the responses show.
 *
 * @param participationId the participation the submission belongs to
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ProgrammingSubmissionRowDTO(long participationId, long id, @Nullable SubmissionType type, @Nullable Boolean submitted, @Nullable ZonedDateTime submissionDate,
        @Nullable String commitHash, @Nullable Boolean buildFailed) {

    /**
     * @param results the results to nest in the submission, null if they are not loaded
     * @return the submission as the responses show it
     */
    public ProgrammingSubmissionWithResultsDTO toDto(@Nullable List<ResultResponseDTO> results) {
        return new ProgrammingSubmissionWithResultsDTO(id, ProgrammingSubmissionWithResultsDTO.SUBMISSION_EXERCISE_TYPE, type, Boolean.TRUE.equals(submitted), submissionDate,
                commitHash, Boolean.TRUE.equals(buildFailed), results);
    }
}
