package de.tum.cit.aet.artemis.assessment.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.FeedbackSeverity;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;

/**
 * A stored feedback with the result it belongs to.
 *
 * @param resultId the id of the result
 * @param feedback the feedback
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FeedbackRowDTO(long resultId, FeedbackItemDTO feedback) {

    /** Used by the query. The columns of the grading instruction are null if the feedback has none. */
    public FeedbackRowDTO(long resultId, long id, @Nullable String text, @Nullable String detailText, boolean hasLongFeedbackText, @Nullable String reference,
            @Nullable Double credits, @Nullable Boolean positive, @Nullable FeedbackType type, @Nullable Visibility visibility, @Nullable FeedbackSeverity severity,
            @Nullable Long instructionId, @Nullable Double instructionCredits, @Nullable String gradingScale, @Nullable String instructionDescription,
            @Nullable String instructionFeedback, @Nullable Integer usageCount) {
        this(resultId, new FeedbackItemDTO(id, text, detailText, hasLongFeedbackText, null, reference, credits, positive, type, visibility, severity,
                instructionId == null ? null : new GradingInstructionDTO(instructionId, instructionCredits, gradingScale, instructionDescription, instructionFeedback, usageCount),
                null));
    }
}
