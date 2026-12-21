package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

/**
 * Baseline strategy that samples the questions uniformly at random from all eligible candidates.
 * Serves as the experimental control for later adaptive strategies.
 */
public final class UniformBaselineSelectionStrategy implements PracticeQuestionSelectionStrategy {

    /**
     * Shuffles the candidates and takes the first {@link PracticeQuestionSelectionInput#quizSize()} of them.
     *
     * @param input the candidates to choose from and the size of the quiz
     * @return the selected candidates in random order
     */
    @Override
    public List<QuizQuestionPoolCandidateDTO> select(PracticeQuestionSelectionInput input) {
        List<QuizQuestionPoolCandidateDTO> shuffled = new ArrayList<>(input.candidates());
        Collections.shuffle(shuffled);
        return shuffled.stream().limit(input.quizSize()).toList();
    }
}
