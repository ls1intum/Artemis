package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

/**
 * Adaptive strategy that distributes the quiz over the competencies according to how much is missing.
 * <p>
 * Each competency with candidates has the weight {@code (1 − signal)^gamma} and receives a share of the quiz proportional to it. A
 * share that exceeds the candidates of its competency is capped, and the rest is distributed again over the others. The shares are
 * rounded with the largest remainder method; equal remainders follow the ranking of {@link WeakestFirstSelectionStrategy}. Competencies
 * with weight 0 never get questions, so the quiz is shorter when the others run out of candidates. If every weight is 0, the strategy
 * distributes over all competencies as {@link UniformBaselineSelectionStrategy} does.
 */
public final class ProportionalSelectionStrategy implements PracticeQuestionSelectionStrategy {

    /**
     * How strongly the weights favour the weakest competencies; 0 weighs all competencies equally. A placeholder until the simulation
     * benchmark determines a value.
     */
    public static final double DEFAULT_GAMMA = 1.0;

    private final double gamma;

    /**
     * Creates the strategy.
     *
     * @param gamma the exponent of the weights, at least 0
     */
    public ProportionalSelectionStrategy(double gamma) {
        this.gamma = requireValidGamma(gamma);
    }

    /**
     * Rejects a negative, infinite or NaN exponent.
     *
     * @param gamma the exponent of the weights
     * @return the exponent
     */
    static double requireValidGamma(double gamma) {
        if (!(gamma >= 0) || Double.isInfinite(gamma)) {
            throw new IllegalArgumentException("Gamma must be a finite number of at least 0, but was " + gamma);
        }
        return gamma;
    }

    /**
     * Selects questions in proportion to how much is missing in each competency.
     *
     * @param input the candidates to choose from, the size of the quiz, the competency states and the seed
     * @return the selected candidates in random order
     */
    @Override
    public List<QuizQuestionPoolCandidateDTO> select(PracticeQuestionSelectionInput input) {
        Map<Long, List<QuizQuestionPoolCandidateDTO>> groups = CompetencyAllocation.groupByCompetency(input);
        Map<Long, PracticeCompetencyState> states = CompetencyAllocation.statesById(input);
        Map<Long, Integer> capacities = CompetencyAllocation.capacities(groups);
        // In ranking order, so that equal remainders and the order of the allocation are deterministic
        Map<Long, Double> weights = new LinkedHashMap<>();
        groups.keySet().stream().map(states::get).sorted(CompetencyRanking.WEAKEST_FIRST).forEach(state -> {
            double weight = Math.pow(1 - state.signal(), gamma);
            if (weight > 0) {
                weights.put(state.competencyId(), weight);
            }
        });
        if (weights.isEmpty()) {
            return new UniformBaselineSelectionStrategy().select(input);
        }
        Map<Long, Integer> allocation = allocate(weights, capacities, input.quizSize());
        return CompetencyAllocation.draw(allocation, groups, new Random(input.seed()));
    }

    /**
     * Distributes the questions in proportion to the weights, capped by the capacities, and rounds with the largest remainder method.
     * <p>
     * Shares that exceed their capacity are fixed at the capacity, and the remaining questions are distributed again over the others,
     * until no share exceeds its capacity ("water-filling").
     *
     * @param weights    the positive weight of each competency, in ranking order, which breaks ties between equal remainders
     * @param capacities the number of candidates of each competency
     * @param quizSize   the number of questions to allocate
     * @return the number of questions of each competency that gets at least one, in ranking order
     */
    static Map<Long, Integer> allocate(Map<Long, Double> weights, Map<Long, Integer> capacities, int quizSize) {
        int totalCapacity = weights.keySet().stream().mapToInt(capacities::get).sum();
        int remaining = Math.min(quizSize, totalCapacity);
        Map<Long, Integer> fixed = new LinkedHashMap<>();
        List<Long> open = new ArrayList<>(weights.keySet());
        Map<Long, Double> shares = new LinkedHashMap<>();
        boolean capped = true;
        while (capped && !open.isEmpty()) {
            capped = false;
            shares.clear();
            double totalWeight = open.stream().mapToDouble(weights::get).sum();
            for (Long competencyId : open) {
                shares.put(competencyId, remaining * weights.get(competencyId) / totalWeight);
            }
            for (Long competencyId : List.copyOf(open)) {
                int capacity = capacities.get(competencyId);
                if (shares.get(competencyId) > capacity) {
                    fixed.put(competencyId, capacity);
                    open.remove(competencyId);
                    capped = true;
                }
            }
            if (capped) {
                remaining = Math.min(quizSize, totalCapacity) - fixed.values().stream().mapToInt(Integer::intValue).sum();
            }
        }

        Map<Long, Integer> counts = new LinkedHashMap<>(fixed);
        int leftover = remaining;
        for (Long competencyId : open) {
            int floor = (int) Math.floor(shares.get(competencyId));
            counts.put(competencyId, floor);
            leftover -= floor;
        }
        // Stable sort, so that equal remainders keep the ranking order
        List<Long> byRemainder = new ArrayList<>(open);
        byRemainder.sort(Comparator.comparingDouble((Long competencyId) -> shares.get(competencyId) - Math.floor(shares.get(competencyId))).reversed());
        for (int i = 0; i < leftover && i < byRemainder.size(); i++) {
            counts.merge(byRemainder.get(i), 1, Integer::sum);
        }

        Map<Long, Integer> allocation = new LinkedHashMap<>();
        for (Long competencyId : weights.keySet()) {
            int count = counts.getOrDefault(competencyId, 0);
            if (count > 0) {
                allocation.put(competencyId, count);
            }
        }
        return allocation;
    }

    @Override
    public Set<SelectionInputType> requiredInputs() {
        return Set.of(SelectionInputType.COMPETENCY_SIGNALS);
    }
}
