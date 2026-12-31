package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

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
        Map<Long, List<QuizQuestionPoolCandidateDTO>> groups = CompetencyAllocation.groupByCompetency(input);
        Random random = new Random(input.seed());
        List<Long> order = new ArrayList<>(groups.keySet());
        Collections.shuffle(order, random);
        Map<Long, Integer> allocation = CompetencyAllocation.roundRobin(order, CompetencyAllocation.capacities(groups), input.quizSize(), Math.max(1, order.size()));
        return CompetencyAllocation.draw(allocation, groups, random);
    }
}
