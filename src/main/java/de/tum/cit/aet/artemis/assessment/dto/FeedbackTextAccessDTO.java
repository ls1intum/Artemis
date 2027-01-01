package de.tum.cit.aet.artemis.assessment.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;

/**
 * The full text of one feedback with the values that decide whether it is already released.
 *
 * @param text            the full text, null if the feedback has none
 * @param visibility      when students may see the feedback
 * @param assessmentType  the assessment type of the result the feedback belongs to
 * @param completionDate  when the assessment of the result was completed
 * @param participationId the id of the participation the result belongs to
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FeedbackTextAccessDTO(@Nullable String text, @Nullable Visibility visibility, @Nullable AssessmentType assessmentType, @Nullable ZonedDateTime completionDate,
        @Nullable Long participationId) {

    public boolean isInvisible() {
        return visibility == Visibility.NEVER;
    }

    public boolean isAfterDueDate() {
        return visibility == Visibility.AFTER_DUE_DATE;
    }
}
