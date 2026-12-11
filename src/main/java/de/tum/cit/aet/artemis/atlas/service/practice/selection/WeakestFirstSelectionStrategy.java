package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

/**
 * Adaptive strategy that focuses the quiz on the competencies with the lowest signal.
 * <p>
 * The competencies with candidates are ranked by signal, rounded to whole percent, then by release date (unknown last), then by ID.
 * The {@code targetCompetencies} weakest share the quiz; when one runs out of candidates, the next in the ranking takes its place.
 */
public final class WeakestFirstSelectionStrategy implements PracticeQuestionSelectionStrategy {

    /**
     * The number of competencies a quiz focuses on. A placeholder until the simulation benchmark determines a value.
     */
    public static final int DEFAULT_TARGET_COMPETENCIES = 2;

    private static final Comparator<PracticeCompetencyState> RANKING = Comparator.<PracticeCompetencyState>comparingLong(state -> Math.round(state.signal() * 100))
            .thenComparing(PracticeCompetencyState::releaseDate, Comparator.nullsLast(Comparator.naturalOrder())).thenComparingLong(PracticeCompetencyState::competencyId);

    private final int targetCompetencies;

    /**
     * Creates the strategy.
     *
     * @param targetCompetencies the number of competencies a quiz focuses on, at least 1
     */
    public WeakestFirstSelectionStrategy(int targetCompetencies) {
        if (targetCompetencies < 1) {
            throw new IllegalArgumentException("A quiz must focus on at least one competency, but targetCompetencies was " + targetCompetencies);
        }
        this.targetCompetencies = targetCompetencies;
    }

    /**
     * Selects questions of the weakest competencies.
     *
     * @param input the candidates to choose from, the size of the quiz, the competency states and the seed
     * @return the selected candidates in random order
     */
    @Override
    public List<QuizQuestionPoolCandidateDTO> select(PracticeQuestionSelectionInput input) {
        Map<Long, List<QuizQuestionPoolCandidateDTO>> groups = CompetencyAllocation.groupByCompetency(input);
        Map<Long, PracticeCompetencyState> states = input.competencies().stream().collect(Collectors.toMap(PracticeCompetencyState::competencyId, Function.identity()));
        List<Long> ranking = groups.keySet().stream().map(states::get).sorted(RANKING).map(PracticeCompetencyState::competencyId).toList();
        Map<Long, Integer> allocation = CompetencyAllocation.roundRobin(ranking, CompetencyAllocation.capacities(groups), input.quizSize(), targetCompetencies);
        return CompetencyAllocation.draw(allocation, groups, new Random(input.seed()));
    }

    @Override
    public Set<SelectionInputType> requiredInputs() {
        return Set.of(SelectionInputType.COMPETENCY_SIGNALS);
    }
}
