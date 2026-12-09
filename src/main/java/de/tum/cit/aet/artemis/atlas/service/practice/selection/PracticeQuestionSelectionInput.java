package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.util.List;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

/**
 * Everything a {@link PracticeQuestionSelectionStrategy} receives to select the questions of a practice quiz.
 *
 * @param candidates the candidates eligible for practice in the course, copied into an unmodifiable list
 * @param quizSize   the maximum number of questions to select, never negative
 */
public record PracticeQuestionSelectionInput(List<QuizQuestionPoolCandidateDTO> candidates, int quizSize) {

    /**
     * Copies the candidates so that a strategy cannot change the caller's list, and rejects a negative quiz size.
     */
    public PracticeQuestionSelectionInput {
        candidates = List.copyOf(candidates);
        if (quizSize < 0) {
            throw new IllegalArgumentException("The quiz size must not be negative, but was " + quizSize);
        }
    }
}
