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
import java.util.Collections;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

class WeakestFirstSelectionStrategyTest {

    private static final Instant EARLY = Instant.parse("2026-10-01T00:00:00Z");

    private static final Instant LATE = Instant.parse("2026-11-01T00:00:00Z");

    private final WeakestFirstSelectionStrategy strategy = new WeakestFirstSelectionStrategy(WeakestFirstSelectionStrategy.DEFAULT_TARGET_COMPETENCIES);

    private static List<QuizQuestionPoolCandidateDTO> pool(long... competencyIds) {
        List<QuizQuestionPoolCandidateDTO> pool = new ArrayList<>();
        for (long competencyId : competencyIds) {
            pool.addAll(candidates(competencyId, 20));
        }
        return pool;
    }

    private static List<QuizQuestionPoolCandidateDTO> select(PracticeQuestionSelectionStrategy strategy, List<QuizQuestionPoolCandidateDTO> pool,
            List<PracticeCompetencyState> states) {
        return strategy.select(input(pool, 10, states, 11));
    }

    @Test
    void testPicksTheTwoWeakest() {
        List<QuizQuestionPoolCandidateDTO> selected = select(strategy, pool(1, 2, 3, 4), List.of(state(1, 0.9), state(2, 0.2), state(3, 0.5), state(4, 0.1)));

        assertThat(selected).hasSize(10).doesNotHaveDuplicates();
        assertThat(countByCompetency(selected)).containsOnly(entry(2L, 5), entry(4L, 5));
    }

    @Test
    void testRanksBySignalWithThreeTargets() {
        List<QuizQuestionPoolCandidateDTO> selected = select(new WeakestFirstSelectionStrategy(3), pool(1, 2, 3), List.of(state(1, 0.3), state(2, 0.1), state(3, 0.2)));

        // Ranked 2, 3, 1, so the extra question goes to competency 2
        assertThat(countByCompetency(selected)).containsOnly(entry(2L, 4), entry(3L, 3), entry(1L, 3));
    }

    @Test
    void testSignalsEqualInWholePercentTieAndTheEarlierReleaseWins() {
        List<QuizQuestionPoolCandidateDTO> selected = select(new WeakestFirstSelectionStrategy(1), pool(1, 2), List.of(state(1, 0.309, LATE), state(2, 0.312, EARLY)));

        assertThat(countByCompetency(selected)).containsOnly(entry(2L, 10));
    }

    @Test
    void testUnknownReleaseRanksLastAndEqualReleaseFallsBackToId() {
        WeakestFirstSelectionStrategy single = new WeakestFirstSelectionStrategy(1);

        assertThat(countByCompetency(select(single, pool(1, 2), List.of(state(1, 0.5, null), state(2, 0.5, LATE))))).containsOnlyKeys(2L);
        assertThat(countByCompetency(select(single, pool(5, 3), List.of(state(5, 0.5, EARLY), state(3, 0.5, EARLY))))).containsOnlyKeys(3L);
    }

    @Test
    void testSkipsWeakCompetencyWithoutCandidates() {
        List<QuizQuestionPoolCandidateDTO> selected = select(strategy, pool(1, 2, 3), List.of(state(1, 0.5), state(2, 0.6), state(3, 0.9), state(4, 0.0)));

        assertThat(countByCompetency(selected)).containsOnly(entry(1L, 5), entry(2L, 5));
    }

    @Test
    void testIgnoresCompetencyWithoutState() {
        List<QuizQuestionPoolCandidateDTO> selected = select(strategy, pool(1, 2, 3), List.of(state(1, 0.5), state(3, 0.9)));

        assertThat(countByCompetency(selected)).containsOnly(entry(1L, 5), entry(3L, 5));
    }

    @Test
    void testSameSeedWithReorderedInputGivesSameQuiz() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(1, 2, 3);
        List<QuizQuestionPoolCandidateDTO> reordered = new ArrayList<>(pool);
        Collections.shuffle(reordered, new Random(3));

        List<QuizQuestionPoolCandidateDTO> selected = select(strategy, pool, List.of(state(1, 0.4), state(2, 0.4), state(3, 0.1)));
        List<QuizQuestionPoolCandidateDTO> selectedFromReordered = select(strategy, reordered, List.of(state(3, 0.1), state(2, 0.4), state(1, 0.4)));

        assertThat(selectedFromReordered).containsExactlyElementsOf(selected);
    }

    @Test
    void testColdStartRanksByReleaseDate() {
        List<QuizQuestionPoolCandidateDTO> selected = select(strategy, pool(1, 2, 3), List.of(state(1, 0, null), state(2, 0, LATE), state(3, 0, EARLY)));

        assertThat(countByCompetency(selected)).containsOnly(entry(3L, 5), entry(2L, 5));
    }

    @Test
    void testTargetsMoreThanAvailableCompetencies() {
        List<QuizQuestionPoolCandidateDTO> selected = select(new WeakestFirstSelectionStrategy(5), pool(1, 2), List.of(state(1, 0.2), state(2, 0.8)));

        assertThat(countByCompetency(selected)).containsOnly(entry(1L, 5), entry(2L, 5));
    }

    @Test
    void testRejectsNoTargetCompetency() {
        assertThatIllegalArgumentException().isThrownBy(() -> new WeakestFirstSelectionStrategy(0));
    }

    @Test
    void testRequiresCompetencySignals() {
        assertThat(strategy.requiredInputs()).containsExactly(SelectionInputType.COMPETENCY_SIGNALS);
    }
}
