package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.core.dto.UserNameDTO;

/**
 * The columns of a result and the names of its assessor, without the feedback.
 *
 * @param submissionId        the submission the result belongs to
 * @param id                  the result id
 * @param completionDate      when the assessment was completed
 * @param successful          whether the result is successful
 * @param score               the score in percent
 * @param rated               whether the result counts towards the exercise score
 * @param assessmentType      how the result was produced
 * @param correctionRound     the correction round, null for automatic results
 * @param hasComplaint        whether a complaint exists for the result
 * @param testCaseCount       the number of programming test cases
 * @param passedTestCaseCount the number of passed programming test cases
 * @param codeIssueCount      the number of static code analysis issues
 * @param exerciseId          the exercise the result belongs to
 * @param assessorId          the id of the assessor, null for results without an assessor
 * @param assessorLogin       the login of the assessor
 * @param assessorFirstName   the first name of the assessor
 * @param assessorLastName    the last name of the assessor
 * @param assessorImageUrl    the stored profile picture of the assessor
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionResultRowDTO(long submissionId, long id, @Nullable ZonedDateTime completionDate, @Nullable Boolean successful, @Nullable Double score,
        @Nullable Boolean rated, @Nullable AssessmentType assessmentType, @Nullable Integer correctionRound, @Nullable Boolean hasComplaint, @Nullable Integer testCaseCount,
        @Nullable Integer passedTestCaseCount, @Nullable Integer codeIssueCount, long exerciseId, @Nullable Long assessorId, @Nullable String assessorLogin,
        @Nullable String assessorFirstName, @Nullable String assessorLastName, @Nullable String assessorImageUrl) {

    /** A result without a stored value is not rated. */
    public SubmissionResultRowDTO {
        rated = Boolean.TRUE.equals(rated);
    }

    /**
     * @return whether Athena created the result
     */
    public boolean isAthenaBased() {
        return assessmentType == AssessmentType.AUTOMATIC_ATHENA;
    }

    /**
     * @return whether the result belongs to a correction round, which excludes the results of builds and of Athena
     */
    public boolean isCorrectionRoundResult() {
        return assessmentType != AssessmentType.AUTOMATIC && !isAthenaBased();
    }

    /**
     * @return the assessor as the responses report it, null for results without an assessor
     */
    public @Nullable UserNameDTO assessor() {
        return UserNameDTO.of(assessorId, assessorLogin, assessorFirstName, assessorLastName);
    }

    /**
     * Withholds the assessor.
     *
     * @return the same result without an assessor
     */
    public SubmissionResultRowDTO withoutAssessor() {
        return new SubmissionResultRowDTO(submissionId, id, completionDate, successful, score, rated, assessmentType, correctionRound, hasComplaint, testCaseCount,
                passedTestCaseCount, codeIssueCount, exerciseId, null, null, null, null, null);
    }

    /**
     * @return whether an assessor has finished the result
     */
    public boolean isAssessed() {
        return assessorId != null && completionDate != null;
    }
}
