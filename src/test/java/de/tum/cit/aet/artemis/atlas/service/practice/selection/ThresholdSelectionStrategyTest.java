package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.candidates;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.countByCompetency;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.input;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.state;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.entry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

class ThresholdSelectionStrategyTest {

    private final ThresholdSelectionStrategy strategy = new ThresholdSelectionStrategy(0.9);

    private static List<QuizQuestionPoolCandidateDTO> pool(int questionsPerCompetency, long... competencyIds) {
        List<QuizQuestionPoolCandidateDTO> pool = new ArrayList<>();
        for (long competencyId : competencyIds) {
            pool.addAll(candidates(competencyId, questionsPerCompetency));
        }
        return pool;
    }

    @Test
    void testSelectsOnlyCompetenciesBelowTheThreshold() {
        List<QuizQuestionPoolCandidateDTO> selected = strategy.select(input(pool(20, 1, 2, 3, 4), 10, List.of(state(1, 0.2), state(2, 0.95), state(3, 0.5), state(4, 1)), 1));

        assertThat(selected).hasSize(10).doesNotHaveDuplicates();
        assertThat(countByCompetency(selected)).containsOnlyKeys(1L, 3L).containsValues(5, 5);
    }

    @Test
    void testSignalEqualToTheThresholdCountsAsReached() {
        List<QuizQuestionPoolCandidateDTO> selected = strategy.select(input(pool(20, 1, 2), 10, List.of(state(1, 0.9), state(2, 0.89)), 1));

        assertThat(countByCompetency(selected)).containsOnly(entry(2L, 10));
    }

    @Test
    void testSplitsEvenlyOverCompetenciesBelowTheThreshold() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(20, 1, 2, 3, 4);
        for (long seed = 0; seed < 20; seed++) {
            List<QuizQuestionPoolCandidateDTO> selected = strategy.select(input(pool, 10, List.of(state(1, 0.1), state(2, 0.5), state(3, 0.8), state(4, 0.9)), seed));

            assertThat(countByCompetency(selected)).containsOnlyKeys(1L, 2L, 3L);
            assertThat(countByCompetency(selected).values()).containsExactlyInAnyOrder(4, 3, 3);
        }
    }

    @Test
    void testMoreCompetenciesBelowThanQuestionsGivesOneEachToRandomCompetencies() {
        int competencies = 15;
        long[] ids = new long[competencies];
        List<PracticeCompetencyState> states = new ArrayList<>();
        for (int i = 0; i < competencies; i++) {
            ids[i] = i + 1;
            states.add(state(i + 1, 0.3));
        }
        states.add(state(99, 0.95));
        List<QuizQuestionPoolCandidateDTO> pool = pool(5, ids);
        pool.addAll(candidates(99, 5));

        Map<Long, Integer> timesChosen = new TreeMap<>();
        int seeds = 200;
        for (long seed = 0; seed < seeds; seed++) {
            Map<Long, Integer> counts = countByCompetency(strategy.select(input(pool, 10, states, seed)));

            assertThat(counts).hasSize(10).doesNotContainKey(99L);
            assertThat(counts.values()).containsOnly(1);
            counts.keySet().forEach(competencyId -> timesChosen.merge(competencyId, 1, Integer::sum));
        }
        // Each competency is expected 200 * 10 / 15 ≈ 133 times
        assertThat(timesChosen).hasSize(competencies);
        assertThat(timesChosen.values()).allSatisfy(times -> assertThat(times).isBetween(100, 166));
    }

    @Test
    void testFallsBackToUniformWhenNothingIsBelowTheThreshold() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(20, 1, 2, 3);
        PracticeQuestionSelectionInput input = input(pool, 10, List.of(state(1, 0.9), state(2, 0.95), state(3, 1)), 7);

        assertThat(strategy.select(input)).containsExactlyElementsOf(new UniformBaselineSelectionStrategy().select(input));
    }

    @Test
    void testFallsBackToUniformWhenCompetenciesBelowTheThresholdHaveNoCandidates() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(20, 1, 2);
        PracticeQuestionSelectionInput input = input(pool, 10, List.of(state(1, 0.9), state(2, 0.95), state(3, 0.1)), 7);

        assertThat(strategy.select(input)).containsExactlyElementsOf(new UniformBaselineSelectionStrategy().select(input));
    }

    @Test
    void testTooFewQuestionsBelowTheThresholdGivesShorterQuiz() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(2, 1, 2);
        pool.addAll(candidates(3, 20));

        List<QuizQuestionPoolCandidateDTO> selected = strategy.select(input(pool, 10, List.of(state(1, 0.1), state(2, 0.2), state(3, 0.95)), 1));

        assertThat(selected).hasSize(4);
        assertThat(countByCompetency(selected)).containsOnly(entry(1L, 2), entry(2L, 2));
    }

    @Test
    void testMasteryThresholdOfOneIncludesEverythingBelowFullMastery() {
        ThresholdSelectionStrategy masteryStrategy = new ThresholdSelectionStrategy(1.0);

        List<QuizQuestionPoolCandidateDTO> selected = masteryStrategy.select(input(pool(20, 1, 2), 10, List.of(state(1, 1), state(2, 0.99)), 1));

        assertThat(countByCompetency(selected)).containsOnly(entry(2L, 10));
    }

    @Test
    void testSameSeedGivesSameQuiz() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(20, 1, 2, 3);
        List<PracticeCompetencyState> states = List.of(state(1, 0.1), state(2, 0.5), state(3, 0.95));

        assertThat(strategy.select(input(pool, 10, states, 42))).containsExactlyElementsOf(strategy.select(input(pool, 10, states, 42)));
    }

    @ParameterizedTest
    @ValueSource(doubles = { 0, -0.1, 1.01, Double.NaN })
    void testRejectsThresholdOutsideZeroToOne(double threshold) {
        assertThatIllegalArgumentException().isThrownBy(() -> new ThresholdSelectionStrategy(threshold));
    }

    @Test
    void testRequiresCompetencySignals() {
        assertThat(strategy.requiredInputs()).containsExactly(SelectionInputType.COMPETENCY_SIGNALS);
    }
}
