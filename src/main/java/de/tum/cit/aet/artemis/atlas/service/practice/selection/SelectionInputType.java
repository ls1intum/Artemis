package de.tum.cit.aet.artemis.atlas.service.practice.selection;

/**
 * Optional inputs a {@link PracticeQuestionSelectionStrategy} can request through {@link PracticeQuestionSelectionStrategy#requiredInputs()}.
 * <p>
 * The service loads an optional input only if the strategy requests it. Otherwise the input holds neutral values.
 */
public enum SelectionInputType {

    /**
     * The signal of each competency in {@link PracticeCompetencyState#signal()}, which is 0 unless requested.
     */
    COMPETENCY_SIGNALS,

    /**
     * The last exercise activity of the student in each competency in {@link PracticeCompetencyState#lastActivity()}, which is {@code null} unless requested.
     */
    LAST_ACTIVITY
}
