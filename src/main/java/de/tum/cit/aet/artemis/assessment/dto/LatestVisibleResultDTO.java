package de.tum.cit.aet.artemis.assessment.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;

/**
 * The stored values of a result and its submission, without the assessor, the assessment note and the feedback.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LatestVisibleResultDTO(long id, long exerciseId, @Nullable ZonedDateTime completionDate, @Nullable Boolean successful, @Nullable Double score, boolean rated,
        @Nullable AssessmentType assessmentType, @Nullable Integer correctionRound, @Nullable Boolean hasComplaint, @Nullable Integer testCaseCount,
        @Nullable Integer passedTestCaseCount, @Nullable Integer codeIssueCount, SubmissionOfResultDTO submission) {

    /**
     * The commit hash is null and the build has not failed if the submission does not belong to a programming exercise.
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record SubmissionOfResultDTO(long id, boolean programming, @Nullable ZonedDateTime submissionDate, @Nullable SubmissionType type, boolean submitted,
            @Nullable String commitHash, boolean buildFailed) {
    }
}
