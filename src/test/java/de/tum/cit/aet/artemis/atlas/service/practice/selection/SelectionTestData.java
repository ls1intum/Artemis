package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

/**
 * Builds the inputs of the selection tests.
 */
final class SelectionTestData {

    /**
     * The time of every selection in the tests.
     */
    static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");

    private SelectionTestData() {
    }

    /**
     * Creates {@code count} candidates of a competency with the IDs {@code competencyId * 1000 + 1} onwards.
     */
    static List<QuizQuestionPoolCandidateDTO> candidates(long competencyId, int count) {
        List<QuizQuestionPoolCandidateDTO> candidates = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            candidates.add(new QuizQuestionPoolCandidateDTO(competencyId * 1000 + i, competencyId, QuizQuestionDifficulty.MEDIUM));
        }
        return candidates;
    }

    static PracticeCompetencyState state(long competencyId) {
        return new PracticeCompetencyState(competencyId, 0, null, null);
    }

    static PracticeCompetencyState state(long competencyId, double signal) {
        return new PracticeCompetencyState(competencyId, signal, null, null);
    }

    static PracticeCompetencyState state(long competencyId, double signal, Instant releaseDate) {
        return new PracticeCompetencyState(competencyId, signal, releaseDate, null);
    }

    static PracticeCompetencyState stateWithActivity(long competencyId, double signal, Instant lastActivity) {
        return new PracticeCompetencyState(competencyId, signal, null, lastActivity);
    }

    /**
     * Creates an input at {@link #NOW}.
     */
    static PracticeQuestionSelectionInput input(List<QuizQuestionPoolCandidateDTO> candidates, int quizSize, List<PracticeCompetencyState> competencies, long seed) {
        return new PracticeQuestionSelectionInput(candidates, quizSize, competencies, seed, NOW);
    }

    /**
     * Counts the selected questions of each competency.
     */
    static Map<Long, Integer> countByCompetency(List<QuizQuestionPoolCandidateDTO> selected) {
        Map<Long, Integer> counts = new TreeMap<>();
        selected.forEach(candidate -> counts.merge(candidate.competencyId(), 1, Integer::sum));
        return counts;
    }
}
