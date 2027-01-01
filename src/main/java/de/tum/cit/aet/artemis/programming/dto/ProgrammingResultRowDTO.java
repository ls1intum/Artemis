package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;

/**
 * The stored fields of a result of a programming submission that the responses show, without its assessor and its feedback.
 *
 * @param submissionId the submission the result belongs to
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ProgrammingResultRowDTO(long submissionId, long id, @Nullable ZonedDateTime completionDate, @Nullable Boolean successful, @Nullable Double score,
        @Nullable Boolean rated, @Nullable AssessmentType assessmentType, @Nullable Integer correctionRound, @Nullable Boolean hasComplaint, @Nullable Integer testCaseCount,
        @Nullable Integer passedTestCaseCount, @Nullable Integer codeIssueCount) {

    /**
     * @return whether the build of an automatic result is still running, so that the result holds only part of its feedback
     */
    public boolean buildInProgress() {
        return assessmentType == AssessmentType.AUTOMATIC && completionDate == null;
    }

    /**
     * @param newTestCaseCount       the number of tests to report instead of the stored one
     * @param newPassedTestCaseCount the number of passed tests to report instead of the stored one
     * @return a copy with these numbers
     */
    public ProgrammingResultRowDTO withTestCounts(int newTestCaseCount, int newPassedTestCaseCount) {
        return new ProgrammingResultRowDTO(submissionId, id, completionDate, successful, score, rated, assessmentType, correctionRound, hasComplaint, newTestCaseCount,
                newPassedTestCaseCount, codeIssueCount);
    }

    /**
     * @param feedback the feedback items that the receiver may see, null if they are not loaded
     * @return the result as it is nested in its submission
     */
    public ResultResponseDTO toDto(@Nullable List<FeedbackItemDTO> feedback) {
        return new ResultResponseDTO(id, completionDate, successful, score, Boolean.TRUE.equals(rated), null, null,
                feedback == null ? null : feedback.stream().map(ResultResponseDTO.FeedbackDTO::of).toList(), assessmentType, correctionRound, hasComplaint, testCaseCount,
                passedTestCaseCount, codeIssueCount);
    }
}
