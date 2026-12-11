package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

/**
 * Everything a {@link PracticeQuestionSelectionStrategy} receives to select the questions of a practice quiz.
 *
 * @param candidates   the candidates eligible for practice in the course, copied into an unmodifiable list
 * @param quizSize     the maximum number of questions to select, never negative
 * @param competencies the state of every competency of the course, copied into an unmodifiable list, each competency at most once
 * @param seed         the seed for all random decisions of the strategy, so that the same input always gives the same quiz
 * @param now          the time of the selection; strategies use it instead of the clock, so that the same input always gives the same quiz
 */
public record PracticeQuestionSelectionInput(List<QuizQuestionPoolCandidateDTO> candidates, int quizSize, List<PracticeCompetencyState> competencies, long seed, Instant now) {

    /**
     * Copies the lists so that a strategy cannot change the caller's lists, and rejects a negative quiz size, a competency listed twice and a missing time.
     */
    public PracticeQuestionSelectionInput {
        Objects.requireNonNull(now, "The time of the selection is required");
        candidates = List.copyOf(candidates);
        competencies = List.copyOf(competencies);
        if (quizSize < 0) {
            throw new IllegalArgumentException("The quiz size must not be negative, but was " + quizSize);
        }
        Set<Long> competencyIds = new HashSet<>();
        for (PracticeCompetencyState competency : competencies) {
            if (!competencyIds.add(competency.competencyId())) {
                throw new IllegalArgumentException("The competency " + competency.competencyId() + " is listed twice");
            }
        }
    }
}
