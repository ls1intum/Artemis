package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

/**
 * Baseline strategy that distributes the questions of a quiz evenly over the competencies with candidates, at random within each competency.
 * <p>
 * It distributes over competencies, not over all candidates, so that a competency with many generated questions does not dominate the quiz.
 * It does not use the competency signals and serves as the experimental control for the adaptive strategies.
 */
public final class UniformBaselineSelectionStrategy implements PracticeQuestionSelectionStrategy {

    /**
     * Gives each competency an equal share of the quiz. The remaining questions go to competencies chosen at random, at most one extra
     * question each. When a competency runs out of candidates, the others fill the quiz.
     *
     * @param input the candidates to choose from, the size of the quiz, the competency states and the seed
     * @return the selected candidates in random order
     */
    @Override
    public List<QuizQuestionPoolCandidateDTO> select(PracticeQuestionSelectionInput input) {
        return distributeEvenly(input, input.competencies().stream().map(PracticeCompetencyState::competencyId).collect(Collectors.toSet()));
    }

    /**
     * Distributes the quiz evenly over the given competencies, as {@link #select} does over all of them. The other strategies use it for
     * their restricted sets and as their fallback.
     * <p>
     * The competencies with candidates are sorted by ID and shuffled once with the seed of the input. Each gets an equal share, and the
     * remaining questions go to the first ones of the shuffled order, at most one extra question each. With more competencies than
     * questions, the first ones of the shuffled order get one question each. When a competency runs out of candidates, the others fill
     * the quiz; competencies outside the given set never do, so the quiz is then shorter.
     *
     * @param input         the candidates to choose from, the size of the quiz, the competency states and the seed
     * @param competencyIds the competencies to distribute over; competencies without a state or candidates are skipped
     * @return the selected candidates in random order
     */
    static List<QuizQuestionPoolCandidateDTO> distributeEvenly(PracticeQuestionSelectionInput input, Set<Long> competencyIds) {
        Map<Long, List<QuizQuestionPoolCandidateDTO>> groups = CompetencyAllocation.groupByCompetency(input);
        groups.keySet().retainAll(competencyIds);
        Random random = new Random(input.seed());
        List<Long> order = new ArrayList<>(groups.keySet());
        Collections.shuffle(order, random);
        Map<Long, Integer> allocation = CompetencyAllocation.roundRobin(order, CompetencyAllocation.capacities(groups), input.quizSize(), Math.max(1, order.size()));
        return CompetencyAllocation.draw(allocation, groups, random);
    }
}
