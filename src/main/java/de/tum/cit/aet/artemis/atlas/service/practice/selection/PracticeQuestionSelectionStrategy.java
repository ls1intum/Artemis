package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.util.List;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

/**
 * Strategy that selects the questions of a practice quiz from the eligible candidates of the quiz question pool.
 * <p>
 * Implementations are pure: they work only on the given input and must not use Spring, repositories or the database.
 * They live in this package, where {@code AtlasPracticeSelectionArchitectureTest} enforces this.
 */
public interface PracticeQuestionSelectionStrategy {

    /**
     * Selects the questions of a practice quiz.
     *
     * @param input the candidates to choose from and the size of the quiz
     * @return the selected candidates in quiz order; only candidates of the input, without duplicates and at most {@link PracticeQuestionSelectionInput#quizSize()} of them
     */
    List<QuizQuestionPoolCandidateDTO> select(PracticeQuestionSelectionInput input);
}
