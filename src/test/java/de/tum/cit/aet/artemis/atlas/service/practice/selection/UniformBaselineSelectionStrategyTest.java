package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.candidates;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.countByCompetency;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.state;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

class UniformBaselineSelectionStrategyTest {

    private final UniformBaselineSelectionStrategy strategy = new UniformBaselineSelectionStrategy();

    private static final List<PracticeCompetencyState> THREE_STATES = List.of(state(1), state(2), state(3));

    private static List<QuizQuestionPoolCandidateDTO> pool(int first, int second, int third) {
        List<QuizQuestionPoolCandidateDTO> pool = new ArrayList<>(candidates(1, first));
        pool.addAll(candidates(2, second));
        pool.addAll(candidates(3, third));
        return pool;
    }

    @Test
    void testSplitsEvenlyDespiteUnequalPoolSizes() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(30, 5, 5);
        for (long seed = 0; seed < 20; seed++) {
            List<QuizQuestionPoolCandidateDTO> selected = strategy.select(new PracticeQuestionSelectionInput(pool, 10, THREE_STATES, seed));

            assertThat(selected).hasSize(10).doesNotHaveDuplicates();
            assertThat(pool).containsAll(selected);
            assertThat(countByCompetency(selected).values()).containsExactlyInAnyOrder(4, 3, 3);
        }
    }

    @Test
    void testGivesExtraQuestionToEachCompetencyAboutEquallyOften() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(20, 20, 20);
        Map<Long, Integer> extras = new TreeMap<>();
        int runs = 200;
        for (long seed = 0; seed < runs; seed++) {
            countByCompetency(strategy.select(new PracticeQuestionSelectionInput(pool, 10, THREE_STATES, seed))).forEach((competencyId, count) -> {
                if (count == 4) {
                    extras.merge(competencyId, 1, Integer::sum);
                }
            });
        }

        assertThat(extras.values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(runs);
        // Expected about 67 each; the bounds are far outside what a fair draw produces with these seeds
        assertThat(extras).containsOnlyKeys(1L, 2L, 3L).allSatisfy((_, count) -> assertThat(count).isBetween(40, 95));
    }

    @Test
    void testSameSeedWithReorderedInputGivesSameQuiz() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(8, 6, 4);
        List<QuizQuestionPoolCandidateDTO> reordered = new ArrayList<>(pool);
        Collections.shuffle(reordered, new Random(7));
        List<PracticeCompetencyState> reorderedStates = List.of(state(3), state(1), state(2));

        List<QuizQuestionPoolCandidateDTO> selected = strategy.select(new PracticeQuestionSelectionInput(pool, 10, THREE_STATES, 123));
        List<QuizQuestionPoolCandidateDTO> selectedFromReordered = strategy.select(new PracticeQuestionSelectionInput(reordered, 10, reorderedStates, 123));

        assertThat(selectedFromReordered).containsExactlyElementsOf(selected);
    }

    @Test
    void testOtherCompetenciesRefillWhenOneRunsOut() {
        List<QuizQuestionPoolCandidateDTO> selected = strategy.select(new PracticeQuestionSelectionInput(pool(1, 20, 20), 10, THREE_STATES, 5));

        Map<Long, Integer> counts = countByCompetency(selected);
        assertThat(counts.get(1L)).isEqualTo(1);
        assertThat(counts.get(2L) + counts.get(3L)).isEqualTo(9);
        assertThat(Math.abs(counts.get(2L) - counts.get(3L))).isLessThanOrEqualTo(1);
    }

    @Test
    void testIgnoresCompetenciesWithoutState() {
        List<QuizQuestionPoolCandidateDTO> selected = strategy.select(new PracticeQuestionSelectionInput(pool(10, 10, 10), 10, List.of(state(1), state(2)), 3));

        assertThat(countByCompetency(selected)).containsOnlyKeys(1L, 2L).containsValues(5, 5);
    }

    @Test
    void testSelectsWholeSmallerPool() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(2, 3, 1);

        assertThat(strategy.select(new PracticeQuestionSelectionInput(pool, 10, THREE_STATES, 1))).containsExactlyInAnyOrderElementsOf(pool);
    }

    @Test
    void testSelectsNothingFromEmptyPoolOrForQuizSizeZero() {
        assertThat(strategy.select(new PracticeQuestionSelectionInput(List.of(), 10, THREE_STATES, 1))).isEmpty();
        assertThat(strategy.select(new PracticeQuestionSelectionInput(pool(5, 5, 5), 0, THREE_STATES, 1))).isEmpty();
    }

    @Test
    void testRequiresNoOptionalInputs() {
        assertThat(strategy.requiredInputs()).isEmpty();
    }
}
