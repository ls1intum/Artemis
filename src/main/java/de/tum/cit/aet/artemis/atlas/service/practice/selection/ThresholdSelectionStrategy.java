package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

/**
 * Adaptive strategy that practises only the competencies below a threshold, evenly.
 * <p>
 * The competencies whose signal is below the threshold share the quiz as {@link UniformBaselineSelectionStrategy} shares it over all
 * competencies. Competencies at or above the threshold never get questions, so the quiz is shorter when the competencies below it run
 * out of candidates. If no competency with candidates is below the threshold, the strategy distributes over all competencies instead.
 */
public final class ThresholdSelectionStrategy implements PracticeQuestionSelectionStrategy {

    private final double threshold;

    /**
     * Creates the strategy.
     *
     * @param threshold the threshold in signal units, in (0, 1]; a competency is below it if its signal is strictly smaller
     */
    public ThresholdSelectionStrategy(double threshold) {
        this.threshold = requireValidThreshold(threshold);
    }

    /**
     * Rejects a threshold outside (0, 1], including NaN.
     *
     * @param threshold the threshold to check
     * @return the threshold
     */
    static double requireValidThreshold(double threshold) {
        if (!(threshold > 0 && threshold <= 1)) {
            throw new IllegalArgumentException("The threshold must be in (0, 1], but was " + threshold);
        }
        return threshold;
    }

    /**
     * Selects questions of the competencies below the threshold, evenly.
     *
     * @param input the candidates to choose from, the size of the quiz, the competency states and the seed
     * @return the selected candidates in random order
     */
    @Override
    public List<QuizQuestionPoolCandidateDTO> select(PracticeQuestionSelectionInput input) {
        Set<Long> belowThreshold = input.competencies().stream().filter(state -> state.signal() < threshold).map(PracticeCompetencyState::competencyId)
                .collect(Collectors.toCollection(HashSet::new));
        belowThreshold.retainAll(CompetencyAllocation.groupByCompetency(input).keySet());
        if (belowThreshold.isEmpty()) {
            return new UniformBaselineSelectionStrategy().select(input);
        }
        return UniformBaselineSelectionStrategy.distributeEvenly(input, belowThreshold);
    }

    @Override
    public Set<SelectionInputType> requiredInputs() {
        return Set.of(SelectionInputType.COMPETENCY_SIGNALS);
    }
}
