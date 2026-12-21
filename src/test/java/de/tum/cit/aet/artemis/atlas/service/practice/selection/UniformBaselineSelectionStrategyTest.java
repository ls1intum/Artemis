package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

class UniformBaselineSelectionStrategyTest {

    private final UniformBaselineSelectionStrategy strategy = new UniformBaselineSelectionStrategy();

    private List<QuizQuestionPoolCandidateDTO> candidates;

    @BeforeEach
    void setUp() {
        candidates = new ArrayList<>();
        for (long i = 1; i <= 10; i++) {
            candidates.add(new QuizQuestionPoolCandidateDTO(i, 100L, QuizQuestionDifficulty.MEDIUM));
        }
    }

    @Test
    void testSelectsQuizSizeFromLargerPool() {
        List<QuizQuestionPoolCandidateDTO> selected = strategy.select(new PracticeQuestionSelectionInput(candidates, 5));

        assertThat(selected).hasSize(5).doesNotHaveDuplicates();
        assertThat(candidates).containsAll(selected);
    }

    @Test
    void testSelectsWholeSmallerPool() {
        List<QuizQuestionPoolCandidateDTO> selected = strategy.select(new PracticeQuestionSelectionInput(candidates, 15));

        assertThat(selected).containsExactlyInAnyOrderElementsOf(candidates);
    }

    @Test
    void testSelectsNothingFromEmptyPool() {
        assertThat(strategy.select(new PracticeQuestionSelectionInput(List.of(), 5))).isEmpty();
    }

    @Test
    void testSelectsNothingForQuizSizeZero() {
        assertThat(strategy.select(new PracticeQuestionSelectionInput(candidates, 0))).isEmpty();
    }

    @Test
    void testNeverSelectsDuplicates() {
        for (int run = 0; run < 50; run++) {
            assertThat(strategy.select(new PracticeQuestionSelectionInput(candidates, candidates.size()))).doesNotHaveDuplicates();
        }
    }
}
