package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.exercise.domain.Submission;

/**
 * A result with its submission, as the grade export needs them to select the official result of a participation.
 *
 * @param participationId the participation the submission belongs to
 * @param submissionId    the submission the result belongs to
 * @param submissionDate  when the submission was made
 * @param submitted       whether the student submitted
 * @param resultId        the result
 * @param assessmentType  how the result was produced
 * @param rated           whether the result counts towards the exercise score
 * @param successful      whether the result is successful
 * @param completionDate  when the assessment was completed
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record GradingResultRowDTO(long participationId, long submissionId, @Nullable ZonedDateTime submissionDate, @Nullable Boolean submitted, long resultId,
        @Nullable AssessmentType assessmentType, @Nullable Boolean rated, @Nullable Boolean successful, @Nullable ZonedDateTime completionDate) {

    /**
     * @return whether a tutor assessed the submission, see {@link Result#isManual()}
     */
    public boolean isManual() {
        return assessmentType == AssessmentType.MANUAL || assessmentType == AssessmentType.SEMI_AUTOMATIC;
    }

    /**
     * Applies the rule of {@link Submission#getLatestGradingResult()}: the result of a running build does not count, and a result of Athena counts only if Athena succeeded
     * and the exercise is not a programming exercise.
     *
     * @param programming whether the result belongs to a programming exercise
     * @return whether the result is relevant for the grade
     */
    public boolean isGradeRelevant(boolean programming) {
        boolean buildInProgress = assessmentType == AssessmentType.AUTOMATIC && completionDate == null;
        return !buildInProgress && (assessmentType != AssessmentType.AUTOMATIC_ATHENA || (!programming && Boolean.TRUE.equals(successful)));
    }
}
