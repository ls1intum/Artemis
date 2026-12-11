package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

/**
 * Adaptive strategy that focuses the quiz on the competencies closest below a threshold, the mirror image of {@link WeakestFirstSelectionStrategy}.
 * <p>
 * The competencies with candidates whose signal is below the threshold are ranked by signal, rounded to whole percent and highest
 * first, then by release date (unknown last), then by ID. The {@code targetCompetencies} first share the quiz; when one runs out of
 * candidates, the next in the ranking takes its place. If no competency with candidates is below the threshold, the strategy
 * distributes over all competencies as {@link UniformBaselineSelectionStrategy} does.
 */
public final class NearMasterySelectionStrategy implements PracticeQuestionSelectionStrategy {

    /**
     * The number of competencies a quiz focuses on. A placeholder until the simulation benchmark determines a value.
     */
    public static final int DEFAULT_TARGET_COMPETENCIES = 2;

    private final double threshold;

    private final int targetCompetencies;

    /**
     * Creates the strategy.
     *
     * @param threshold          the threshold in signal units, in (0, 1]; a competency is below it if its signal is strictly smaller
     * @param targetCompetencies the number of competencies a quiz focuses on, at least 1
     */
    public NearMasterySelectionStrategy(double threshold, int targetCompetencies) {
        this.threshold = ThresholdSelectionStrategy.requireValidThreshold(threshold);
        this.targetCompetencies = WeakestFirstSelectionStrategy.requireValidTargetCompetencies(targetCompetencies);
    }

    /**
     * Selects questions of the competencies closest below the threshold.
     *
     * @param input the candidates to choose from, the size of the quiz, the competency states and the seed
     * @return the selected candidates in random order
     */
    @Override
    public List<QuizQuestionPoolCandidateDTO> select(PracticeQuestionSelectionInput input) {
        Map<Long, List<QuizQuestionPoolCandidateDTO>> groups = CompetencyAllocation.groupByCompetency(input);
        Map<Long, PracticeCompetencyState> states = CompetencyAllocation.statesById(input);
        List<Long> ranking = groups.keySet().stream().map(states::get).filter(state -> state.signal() < threshold).sorted(CompetencyRanking.STRONGEST_FIRST)
                .map(PracticeCompetencyState::competencyId).toList();
        if (ranking.isEmpty()) {
            return new UniformBaselineSelectionStrategy().select(input);
        }
        Map<Long, Integer> allocation = CompetencyAllocation.roundRobin(ranking, CompetencyAllocation.capacities(groups), input.quizSize(), targetCompetencies);
        return CompetencyAllocation.draw(allocation, groups, new Random(input.seed()));
    }

    @Override
    public Set<SelectionInputType> requiredInputs() {
        return Set.of(SelectionInputType.COMPETENCY_SIGNALS);
    }
}
