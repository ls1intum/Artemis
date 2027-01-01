package de.tum.cit.aet.artemis.exercise.dto;

import java.util.List;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A listed submission with its participation and results.
 *
 * @param submission      the submission
 * @param participation   the participation of the submission
 * @param results         the results the list shows, ordered by id
 * @param submissionCount the number of submissions of the participation, or null if the list does not know it
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionWithResultsRowDTO(SubmissionRowDTO submission, ParticipationRowDTO participation, List<SubmissionResultRowDTO> results, @Nullable Integer submissionCount) {

    /**
     * Keeps only some of the results.
     *
     * @param filter selects the results to keep
     * @return the same submission with the selected results
     */
    public SubmissionWithResultsRowDTO withResults(Predicate<SubmissionResultRowDTO> filter) {
        return new SubmissionWithResultsRowDTO(submission, participation, results.stream().filter(filter).toList(), submissionCount);
    }
}
