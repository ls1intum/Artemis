package de.tum.cit.aet.artemis.atlas.service.practice;

/**
 * The data a competency signal is calculated from, chosen with {@code artemis.atlas.practice.signal-source}.
 *
 * @see PracticeSignalCalculator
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
