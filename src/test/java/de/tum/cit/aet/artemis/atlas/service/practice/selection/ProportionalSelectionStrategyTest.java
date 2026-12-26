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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

class ProportionalSelectionStrategyTest {

    private static final Instant EARLY = Instant.parse("2026-10-01T00:00:00Z");

    private static final Instant LATE = Instant.parse("2026-11-01T00:00:00Z");

    private final ProportionalSelectionStrategy strategy = new ProportionalSelectionStrategy(ProportionalSelectionStrategy.DEFAULT_GAMMA);

    private static List<QuizQuestionPoolCandidateDTO> pool(int questionsPerCompetency, long... competencyIds) {
        List<QuizQuestionPoolCandidateDTO> pool = new ArrayList<>();
        for (long competencyId : competencyIds) {
            pool.addAll(candidates(competencyId, questionsPerCompetency));
        }
        return pool;
    }

    private static List<QuizQuestionPoolCandidateDTO> select(PracticeQuestionSelectionStrategy strategy, List<QuizQuestionPoolCandidateDTO> pool,
            List<PracticeCompetencyState> states) {
        return strategy.select(input(pool, 10, states, 13));
    }

    @Test
    void testDistributesInProportionToWhatIsMissing() {
        List<QuizQuestionPoolCandidateDTO> selected = select(strategy, pool(20, 1, 2, 3), List.of(state(1, 0.4), state(2, 0.8), state(3, 0.9)));

        // Weights 0.6 / 0.2 / 0.1 give shares 6.67 / 2.22 / 1.11, and the leftover question goes to the largest remainder
        assertThat(selected).hasSize(10).doesNotHaveDuplicates();
        assertThat(countByCompetency(selected)).containsOnly(entry(1L, 7), entry(2L, 2), entry(3L, 1));
    }

    @Test
    void testCapsShareAtTheCandidatesAndDistributesTheRestAgain() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(3, 1);
        pool.addAll(pool(20, 2, 3));

        List<QuizQuestionPoolCandidateDTO> selected = select(strategy, pool, List.of(state(1, 0.4), state(2, 0.8), state(3, 0.9)));

        // Competency 1 is fixed at 3; the remaining 7 split 0.2 : 0.1 into 4.67 / 2.33
        assertThat(countByCompetency(selected)).containsOnly(entry(1L, 3), entry(2L, 5), entry(3L, 2));
    }

    @Test
    void testGammaZeroDistributesEvenlyLikeUniform() {
        ProportionalSelectionStrategy equalWeights = new ProportionalSelectionStrategy(0);
        List<QuizQuestionPoolCandidateDTO> pool = pool(20, 1, 2, 3);
        List<PracticeCompetencyState> states = List.of(state(1, 0.1), state(2, 0.5), state(3, 1));

        List<QuizQuestionPoolCandidateDTO> selected = select(equalWeights, pool, states);
        List<QuizQuestionPoolCandidateDTO> uniform = select(new UniformBaselineSelectionStrategy(), pool, states);

        assertThat(countByCompetency(selected).values()).containsExactlyInAnyOrderElementsOf(countByCompetency(uniform).values());
        // The extra question goes to the weakest competency
        assertThat(countByCompetency(selected)).containsOnly(entry(1L, 4), entry(2L, 3), entry(3L, 3));
    }

    @Test
    void testLargeGammaConcentratesOnTheWeakest() {
        List<QuizQuestionPoolCandidateDTO> selected = select(new ProportionalSelectionStrategy(10), pool(20, 1, 2, 3), List.of(state(1, 0.2), state(2, 0.6), state(3, 0.7)));

        assertThat(countByCompetency(selected)).containsOnly(entry(1L, 10));
    }

    @Test
    void testEqualRemaindersFollowTheWeakestFirstRanking() {
        // Equal weights give 3.33 each, so the leftover question goes to the first of the ranking
        assertThat(countByCompetency(select(strategy, pool(20, 1, 2, 3), List.of(state(1, 0.5, LATE), state(2, 0.5, EARLY), state(3, 0.5, null))))).containsOnly(entry(1L, 3),
                entry(2L, 4), entry(3L, 3));
        assertThat(countByCompetency(select(strategy, pool(20, 5, 3, 4), List.of(state(5, 0.5), state(3, 0.5), state(4, 0.5))))).containsOnly(entry(3L, 4), entry(4L, 3),
                entry(5L, 3));
    }

    @Test
    void testMasteredCompetencyGetsNothing() {
        List<QuizQuestionPoolCandidateDTO> selected = select(strategy, pool(20, 1, 2), List.of(state(1, 0.5), state(2, 1)));

        assertThat(countByCompetency(selected)).containsOnly(entry(1L, 10));
    }

    @Test
    void testFallsBackToUniformWhenEverythingIsMastered() {
        PracticeQuestionSelectionInput input = input(pool(20, 1, 2, 3), 10, List.of(state(1, 1), state(2, 1), state(3, 1)), 9);

        assertThat(strategy.select(input)).containsExactlyElementsOf(new UniformBaselineSelectionStrategy().select(input));
    }

    @Test
    void testTooFewQuestionsWithNeedGivesShorterQuiz() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(2, 1, 2);
        pool.addAll(candidates(3, 20));

        List<QuizQuestionPoolCandidateDTO> selected = select(strategy, pool, List.of(state(1, 0.2), state(2, 0.6), state(3, 1)));

        assertThat(selected).hasSize(4);
        assertThat(countByCompetency(selected)).containsOnly(entry(1L, 2), entry(2L, 2));
    }

    @Test
    void testSameSeedGivesSameQuiz() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(20, 1, 2, 3);
        List<PracticeCompetencyState> states = List.of(state(1, 0.3), state(2, 0.5), state(3, 0.7));

        assertThat(strategy.select(input(pool, 10, states, 42))).containsExactlyElementsOf(strategy.select(input(pool, 10, states, 42)));
    }

    @ParameterizedTest
    @ValueSource(doubles = { -0.5, Double.NaN, Double.POSITIVE_INFINITY })
    void testRejectsInvalidGamma(double gamma) {
        assertThatIllegalArgumentException().isThrownBy(() -> new ProportionalSelectionStrategy(gamma));
    }

    @Test
    void testRequiresCompetencySignals() {
        assertThat(strategy.requiredInputs()).containsExactly(SelectionInputType.COMPETENCY_SIGNALS);
    }
}
