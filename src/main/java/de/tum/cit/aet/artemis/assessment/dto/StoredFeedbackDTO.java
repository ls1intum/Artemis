package de.tum.cit.aet.artemis.assessment.dto;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.FeedbackSeverity;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;

/**
 * A row of the feedback table with the result it belongs to.
 *
 * @param resultId           the id of the result
 * @param gradingCriterionId the id of the criterion whose grading instruction was applied, null without a grading instruction
 * @param item               the feedback, without its long text
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StoredFeedbackDTO(long resultId, @Nullable Long gradingCriterionId, FeedbackItemDTO item) {

    /**
     * Used by queries. The values of the grading instruction are null without a grading instruction.
     */
    public StoredFeedbackDTO(long resultId, Long gradingCriterionId, Long id, String text, String detailText, boolean hasLongFeedbackText, String reference, Double credits,
            Boolean positive, FeedbackType type, Visibility visibility, FeedbackSeverity severity, Long instructionId, Double instructionCredits, String gradingScale,
            String instructionDescription, String instructionFeedback, Integer usageCount) {
        this(resultId, gradingCriterionId, new FeedbackItemDTO(id, text, detailText, hasLongFeedbackText, null, reference, credits, positive, type, visibility, severity,
                instructionId == null ? null : new GradingInstructionDTO(instructionId, instructionCredits, gradingScale, instructionDescription, instructionFeedback, usageCount),
                null));
    }

    /**
     * @param feedback the rows by the id of their result
     * @return the items of the rows by the id of their result
     */
    public static Map<Long, List<FeedbackItemDTO>> itemsByResultId(Map<Long, List<StoredFeedbackDTO>> feedback) {
        return feedback.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().stream().map(StoredFeedbackDTO::item).toList()));
    }
}
