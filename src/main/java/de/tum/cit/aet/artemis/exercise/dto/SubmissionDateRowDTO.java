package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;
import java.util.Comparator;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.Submission;

/**
 * The columns that decide which submission of a participation is the latest one.
 *
 * @param participationId the participation the submission belongs to
 * @param id              the submission id
 * @param submissionDate  when the submission was made
 * @param submitted       whether the student submitted
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionDateRowDTO(long participationId, long id, @Nullable ZonedDateTime submissionDate, @Nullable Boolean submitted) {

    /** Orders submissions like {@link Submission#compareTo(Submission)}. */
    public static final Comparator<SubmissionDateRowDTO> OLDEST_FIRST = (left, right) -> Submission.compareSubmissionDates(left.submissionDate(), left.id(), right.submissionDate(),
            right.id());
}
