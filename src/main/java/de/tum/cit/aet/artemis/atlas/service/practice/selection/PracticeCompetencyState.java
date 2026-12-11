package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

/**
 * What a {@link PracticeQuestionSelectionStrategy} knows about one competency of the course.
 *
 * @param competencyId the ID of the competency
 * @param signal       how far the student is with the competency, from 0 (nothing) to 1 (done); 0 unless the strategy requested
 *                         {@link SelectionInputType#COMPETENCY_SIGNALS}
 * @param releaseDate  when the material of the competency became or becomes available, or {@code null} if unknown
 * @param lastActivity when the student's score in an exercise linked to the competency last changed, or {@code null} if the student has no such score
 *                         or the strategy did not request {@link SelectionInputType#LAST_ACTIVITY}
 */
public record PracticeCompetencyState(long competencyId, double signal, @Nullable Instant releaseDate, @Nullable Instant lastActivity) {

    /**
     * Rejects a signal outside [0, 1], including NaN.
     */
    public PracticeCompetencyState {
        if (!(signal >= 0 && signal <= 1)) {
            throw new IllegalArgumentException("The signal of competency " + competencyId + " must be in [0, 1], but was " + signal);
        }
    }
}
