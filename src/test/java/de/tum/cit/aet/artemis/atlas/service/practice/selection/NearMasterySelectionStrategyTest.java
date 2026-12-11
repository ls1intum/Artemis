package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.candidates;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.countByCompetency;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.input;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.state;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.entry;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

class NearMasterySelectionStrategyTest {

    private static final Instant EARLY = Instant.parse("2026-10-01T00:00:00Z");

    private static final Instant LATE = Instant.parse("2026-11-01T00:00:00Z");

    private final NearMasterySelectionStrategy strategy = new NearMasterySelectionStrategy(0.9, NearMasterySelectionStrategy.DEFAULT_TARGET_COMPETENCIES);

    private static List<QuizQuestionPoolCandidateDTO> pool(int questionsPerCompetency, long... competencyIds) {
        List<QuizQuestionPoolCandidateDTO> pool = new ArrayList<>();
        for (long competencyId : competencyIds) {
            pool.addAll(candidates(competencyId, questionsPerCompetency));
        }
        return pool;
    }

    private static List<QuizQuestionPoolCandidateDTO> select(PracticeQuestionSelectionStrategy strategy, List<QuizQuestionPoolCandidateDTO> pool,
            List<PracticeCompetencyState> states) {
        return strategy.select(input(pool, 10, states, 11));
    }

    @Test
    void testPicksTheClosestBelowTheThreshold() {
        List<QuizQuestionPoolCandidateDTO> selected = select(strategy, pool(20, 1, 2, 3, 4), List.of(state(1, 0.85), state(2, 0.5), state(3, 0.7), state(4, 0.95)));

        assertThat(selected).hasSize(10).doesNotHaveDuplicates();
        assertThat(countByCompetency(selected)).containsOnly(entry(1L, 5), entry(3L, 5));
    }

    @Test
    void testSignalsEqualInWholePercentTieAndTheEarlierReleaseWins() {
        NearMasterySelectionStrategy single = new NearMasterySelectionStrategy(0.9, 1);

        assertThat(countByCompetency(select(single, pool(20, 1, 2), List.of(state(1, 0.801, LATE), state(2, 0.799, EARLY))))).containsOnlyKeys(2L);
        assertThat(countByCompetency(select(single, pool(20, 1, 2), List.of(state(1, 0.8, null), state(2, 0.8, LATE))))).containsOnlyKeys(2L);
        assertThat(countByCompetency(select(single, pool(20, 5, 3), List.of(state(5, 0.8, EARLY), state(3, 0.8, EARLY))))).containsOnlyKeys(3L);
    }

    @Test
    void testMoveUpFillsFromTheNextClosest() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(2, 1);
        pool.addAll(pool(20, 2, 3, 4));

        List<QuizQuestionPoolCandidateDTO> selected = select(strategy, pool, List.of(state(1, 0.85), state(2, 0.8), state(3, 0.6), state(4, 0.2)));

        // Competency 1 runs out after two rounds, then competency 3 joins competency 2
        assertThat(selected).hasSize(10);
        assertThat(countByCompetency(selected)).containsOnly(entry(1L, 2), entry(2L, 5), entry(3L, 3));
    }

    @Test
    void testFallsBackToUniformWhenNothingIsBelowTheThreshold() {
        PracticeQuestionSelectionInput input = input(pool(20, 1, 2, 3), 10, List.of(state(1, 0.9), state(2, 0.95), state(3, 1)), 5);

        assertThat(strategy.select(input)).containsExactlyElementsOf(new UniformBaselineSelectionStrategy().select(input));
    }

    @Test
    void testMirrorsWeakestFirst() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(20, 1, 2, 3, 4);
        List<PracticeCompetencyState> states = List.of(state(1, 0.1), state(2, 0.3), state(3, 0.6), state(4, 0.8));

        assertThat(countByCompetency(select(strategy, pool, states))).containsOnlyKeys(3L, 4L);
        assertThat(countByCompetency(select(new WeakestFirstSelectionStrategy(2), pool, states))).containsOnlyKeys(1L, 2L);
    }

    @Test
    void testRejectsInvalidSettings() {
        assertThatIllegalArgumentException().isThrownBy(() -> new NearMasterySelectionStrategy(0.9, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new NearMasterySelectionStrategy(0, 2));
        assertThatIllegalArgumentException().isThrownBy(() -> new NearMasterySelectionStrategy(1.5, 2));
    }

    @Test
    void testRequiresCompetencySignals() {
        assertThat(strategy.requiredInputs()).containsExactly(SelectionInputType.COMPETENCY_SIGNALS);
    }
}
