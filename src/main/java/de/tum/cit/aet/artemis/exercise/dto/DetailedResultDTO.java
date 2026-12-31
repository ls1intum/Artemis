package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A result nested in a submission of the exercise details or the participation submissions.
 * <p>
 * It repeats every scalar the {@code Result} entity serialized there. Neither route fetches the feedbacks or the
 * assessment note, so the entity left both off the wire and this record does not carry them. The assessor is present
 * where the route fetched it and did not filter it out.
 *
 * @param id                  the id of the result
 * @param completionDate      when the assessment was completed
 * @param successful          whether the result is successful
 * @param score               the score in percent
 * @param rated               whether the result is rated
 * @param assessor            the assessor, where loaded and not filtered out
 * @param assessmentType      the assessment type
 * @param correctionRound     the correction round
 * @param hasComplaint        whether a complaint was filed
 * @param testCaseCount       the number of test cases, for programming exercises
 * @param passedTestCaseCount the number of passed test cases, for programming exercises
 * @param codeIssueCount      the number of code issues, for programming exercises
 * @param exerciseId          the id of the exercise the result belongs to
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record DetailedResultDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable ZonedDateTime completionDate, @Nullable Boolean successful,
        @Nullable Double score, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean rated, @Nullable ParticipantUserDTO assessor, @Nullable AssessmentType assessmentType,
        @Nullable Integer correctionRound, @Nullable Boolean hasComplaint, @Nullable Integer testCaseCount, @Nullable Integer passedTestCaseCount, @Nullable Integer codeIssueCount,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long exerciseId) {

    /**
     * Maps a selected result.
     *
     * @param result   the selected result
     * @param assessor the assessor, or null if the result has none
     * @return the result as the participation details report it
     */
    public static DetailedResultDTO of(SubmissionResultRowDTO result, @Nullable ParticipantUserDTO assessor) {
        return new DetailedResultDTO(result.id(), result.completionDate(), result.successful(), result.score(), Boolean.TRUE.equals(result.rated()), assessor,
                result.assessmentType(), result.correctionRound(), result.hasComplaint(), result.testCaseCount(), result.passedTestCaseCount(), result.codeIssueCount(),
                result.exerciseId());
    }
}
