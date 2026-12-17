package de.tum.cit.aet.artemis.atlas.service.practice.selection;

/**
 * The strategies a deployment can choose with {@code artemis.atlas.practice.selection-strategy}.
 */
public enum PracticeSelectionStrategyType {

    /**
     * {@link UniformBaselineSelectionStrategy}, the non-adaptive control.
     */
    UNIFORM,

    /**
     * {@link WeakestFirstSelectionStrategy}, which focuses on the weakest competencies.
     */
    WEAKEST_FIRST,

    /**
     * {@link ThresholdSelectionStrategy}, which practises only the competencies below the threshold, evenly.
     */
    THRESHOLD,

    /**
     * {@link NearMasterySelectionStrategy}, which focuses on the competencies closest below the threshold.
     */
    NEAR_MASTERY,

    /**
     * {@link ProportionalSelectionStrategy}, which distributes the quiz according to how much is missing.
     */
    PROPORTIONAL,

    /**
     * {@link DecayAwareSelectionStrategy} around {@link ProportionalSelectionStrategy}, so that competencies the student has not worked on
     * for a while come back.
     */
    DECAY_AWARE;

    /**
     * Creates the strategy of this type.
     *
     * @param settings the settings the strategy is created from; each strategy uses only its own
     * @return the strategy
     */
    public PracticeQuestionSelectionStrategy createStrategy(PracticeSelectionSettings settings) {
        return switch (this) {
            case UNIFORM -> new UniformBaselineSelectionStrategy();
            case WEAKEST_FIRST -> new WeakestFirstSelectionStrategy(settings.weakestFirstTargetCompetencies());
            case THRESHOLD -> new ThresholdSelectionStrategy(settings.threshold());
            case NEAR_MASTERY -> new NearMasterySelectionStrategy(settings.threshold(), settings.nearMasteryTargetCompetencies());
            case PROPORTIONAL -> new ProportionalSelectionStrategy(settings.gamma());
            case DECAY_AWARE -> new DecayAwareSelectionStrategy(new ProportionalSelectionStrategy(settings.gamma()), settings.halfLife());
        };
    }
}
