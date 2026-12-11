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
    WEAKEST_FIRST;

    /**
     * Creates the strategy of this type.
     *
     * @param targetCompetencies the number of competencies a Weakest-first quiz focuses on; ignored by the other strategies
     * @return the strategy
     */
    public PracticeQuestionSelectionStrategy createStrategy(int targetCompetencies) {
        return switch (this) {
            case UNIFORM -> new UniformBaselineSelectionStrategy();
            case WEAKEST_FIRST -> new WeakestFirstSelectionStrategy(targetCompetencies);
        };
    }
}
