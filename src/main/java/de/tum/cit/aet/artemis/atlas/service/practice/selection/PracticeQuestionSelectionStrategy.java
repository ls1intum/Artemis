package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.util.List;
import java.util.Set;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

/**
 * Strategy that selects the questions of a practice quiz from the eligible candidates of the quiz question pool.
 * <p>
 * Implementations are pure: they work only on the given input and must not use Spring, repositories or the database.
 * They live in this package, where {@code AtlasPracticeSelectionArchitectureTest} enforces this.
 * <p>
 * Optional inputs that a strategy did not request in {@link #requiredInputs()} hold neutral values (a signal of 0, no last activity) and must not be used.
 */
public interface PracticeQuestionSelectionStrategy {

    /**
     * Selects the questions of a practice quiz.
     *
     * @param input the candidates to choose from, the size of the quiz, the competency states and the seed
     * @return the selected candidates in quiz order; only candidates of the input, without duplicates and at most {@link PracticeQuestionSelectionInput#quizSize()} of them
     */
    List<QuizQuestionPoolCandidateDTO> select(PracticeQuestionSelectionInput input);

    /**
     * The optional inputs this strategy uses, so that the service loads only those.
     *
     * @return the optional inputs this strategy uses; empty by default
     */
    default Set<SelectionInputType> requiredInputs() {
        return Set.of();
    }
}
