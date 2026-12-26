package de.tum.cit.aet.artemis.atlas.service.practice.selection;

/**
 * The data a competency signal is calculated from, chosen with {@code artemis.atlas.practice.signal-source}.
 * <p>
 * The service calculates the signals; strategies only see the result in {@link PracticeCompetencyState#signal()}. The source matters to
 * strategies with a threshold, because a mastery signal is already relative to the mastery threshold of each competency.
 */
public enum SignalSource {

    /**
     * The mastery of the competency progress relative to the mastery threshold of the competency.
     */
    MASTERY,

    /**
     * The progress of the competency progress, without confidence.
     */
    PROGRESS,

    /**
     * A moving average of the latest scores in the exercises linked to the competency, weighted towards newer scores.
     */
    RECENT_SCORE
}
