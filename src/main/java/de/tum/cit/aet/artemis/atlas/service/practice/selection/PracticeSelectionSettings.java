package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.time.Duration;
import java.util.Objects;

/**
 * The settings under {@code artemis.atlas.practice} that the strategies are created from.
 * <p>
 * All values are validated on creation, whichever strategy is selected, so that a wrong setting is reported even before a deployment
 * switches to the strategy that uses it.
 *
 * @param signalSource                   the data the signals are calculated from
 * @param weakestFirstTargetCompetencies the number of competencies a Weakest-first quiz focuses on, at least 1
 * @param globalThreshold                the threshold of Threshold and Near-mastery for the signal sources {@link SignalSource#PROGRESS} and
 *                                           {@link SignalSource#RECENT_SCORE}, in (0, 1]
 * @param nearMasteryTargetCompetencies  the number of competencies a Near-mastery quiz focuses on, at least 1
 * @param gamma                          the exponent of the weights of Proportional and Decay-aware, at least 0
 * @param halfLife                       the time after which a signal has halved in Decay-aware, positive
 */
public record PracticeSelectionSettings(SignalSource signalSource, int weakestFirstTargetCompetencies, double globalThreshold, int nearMasteryTargetCompetencies, double gamma,
        Duration halfLife) {

    /**
     * Rejects any value that a strategy would reject.
     */
    public PracticeSelectionSettings {
        Objects.requireNonNull(signalSource, "The signal source is required");
        WeakestFirstSelectionStrategy.requireValidTargetCompetencies(weakestFirstTargetCompetencies);
        ThresholdSelectionStrategy.requireValidThreshold(globalThreshold);
        WeakestFirstSelectionStrategy.requireValidTargetCompetencies(nearMasteryTargetCompetencies);
        ProportionalSelectionStrategy.requireValidGamma(gamma);
        DecayAwareSelectionStrategy.requireValidHalfLife(halfLife);
    }

    /**
     * The threshold of Threshold and Near-mastery in signal units.
     * <p>
     * A mastery signal is already relative to the mastery threshold of each competency, so the threshold is then 1. The other signal
     * sources use the configured global threshold.
     *
     * @return the threshold, in (0, 1]
     */
    public double threshold() {
        return signalSource == SignalSource.MASTERY ? 1.0 : globalThreshold;
    }
}
