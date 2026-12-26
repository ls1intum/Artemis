package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.NOW;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.candidates;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.countByCompetency;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.input;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.state;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.stateWithActivity;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.within;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

class DecayAwareSelectionStrategyTest {

    private static final Duration HALF_LIFE = DecayAwareSelectionStrategy.DEFAULT_HALF_LIFE;

    private static final Duration VERY_LONG_HALF_LIFE = Duration.ofDays(365L * 10_000);

    private static List<QuizQuestionPoolCandidateDTO> pool(long... competencyIds) {
        List<QuizQuestionPoolCandidateDTO> pool = new ArrayList<>();
        for (long competencyId : competencyIds) {
            pool.addAll(candidates(competencyId, 20));
        }
        return pool;
    }

    private static Instant daysAgo(long days) {
        return NOW.minus(Duration.ofDays(days));
    }

    @Test
    void testDecaysTheSignalByHalfLives() {
        assertThat(DecayAwareSelectionStrategy.decayedSignal(0.8, NOW, NOW, HALF_LIFE)).isEqualTo(0.8);
        assertThat(DecayAwareSelectionStrategy.decayedSignal(0.8, daysAgo(7), NOW, HALF_LIFE)).isCloseTo(0.566, within(0.001));
        assertThat(DecayAwareSelectionStrategy.decayedSignal(0.8, daysAgo(14), NOW, HALF_LIFE)).isCloseTo(0.4, within(1e-12));
        assertThat(DecayAwareSelectionStrategy.decayedSignal(0.8, daysAgo(28), NOW, HALF_LIFE)).isCloseTo(0.2, within(1e-12));
    }

    @Test
    void testKeepsTheSignalWithoutLastActivity() {
        assertThat(DecayAwareSelectionStrategy.decayedSignal(0.8, null, NOW, HALF_LIFE)).isEqualTo(0.8);
    }

    @Test
    void testKeepsTheSignalWithLastActivityInTheFuture() {
        assertThat(DecayAwareSelectionStrategy.decayedSignal(0.8, NOW.plus(Duration.ofDays(3)), NOW, HALF_LIFE)).isEqualTo(0.8);
    }

    @Test
    void testPassesDecayedSignalsAndKeepsTheRestOfTheInput() {
        AtomicReference<PracticeQuestionSelectionInput> received = new AtomicReference<>();
        List<QuizQuestionPoolCandidateDTO> pool = pool(1, 2);
        List<QuizQuestionPoolCandidateDTO> delegateResult = pool.subList(0, 3);
        PracticeQuestionSelectionStrategy delegate = input -> {
            received.set(input);
            return delegateResult;
        };
        Instant release = Instant.parse("2026-09-01T00:00:00Z");
        PracticeQuestionSelectionInput input = input(pool, 7, List.of(new PracticeCompetencyState(1, 0.8, release, daysAgo(14)), state(2, 0.6)), 5);

        List<QuizQuestionPoolCandidateDTO> selected = new DecayAwareSelectionStrategy(delegate, HALF_LIFE).select(input);

        assertThat(selected).isSameAs(delegateResult);
        PracticeQuestionSelectionInput passed = received.get();
        assertThat(passed.candidates()).isEqualTo(input.candidates());
        assertThat(passed.quizSize()).isEqualTo(7);
        assertThat(passed.seed()).isEqualTo(5);
        assertThat(passed.now()).isEqualTo(NOW);
        assertThat(passed.competencies().getFirst().signal()).isCloseTo(0.4, within(1e-12));
        assertThat(passed.competencies().getFirst().releaseDate()).isEqualTo(release);
        assertThat(passed.competencies().getFirst().lastActivity()).isEqualTo(daysAgo(14));
        assertThat(passed.competencies().get(1)).isEqualTo(state(2, 0.6));
    }

    @Test
    void testVeryLongHalfLifeGivesTheResultOfTheDelegate() {
        List<QuizQuestionPoolCandidateDTO> pool = pool(1, 2, 3, 4);
        List<PracticeCompetencyState> states = List.of(stateWithActivity(1, 0.3, daysAgo(3)), stateWithActivity(2, 0.55, daysAgo(40)), stateWithActivity(3, 0.8, daysAgo(10)),
                state(4, 0.7));
        PracticeQuestionSelectionInput input = input(pool, 10, states, 17);

        for (PracticeQuestionSelectionStrategy delegate : List.of(new ProportionalSelectionStrategy(1), new WeakestFirstSelectionStrategy(2))) {
            assertThat(new DecayAwareSelectionStrategy(delegate, VERY_LONG_HALF_LIFE).select(input)).containsExactlyElementsOf(delegate.select(input));
        }
    }

    @Test
    void testLongUntouchedCompetencyGetsMoreQuestionsThanRecentlyActiveOne() {
        PracticeQuestionSelectionInput input = input(pool(1, 2), 10, List.of(stateWithActivity(1, 0.8, daysAgo(1)), stateWithActivity(2, 0.8, daysAgo(42))), 3);

        Map<Long, Integer> counts = countByCompetency(new DecayAwareSelectionStrategy(new ProportionalSelectionStrategy(1), HALF_LIFE).select(input));

        assertThat(counts.get(2L)).isGreaterThan(counts.getOrDefault(1L, 0));
    }

    @Test
    void testRequiresTheInputsOfTheDelegateAndLastActivity() {
        PracticeQuestionSelectionStrategy withoutInputs = _ -> List.of();

        assertThat(new DecayAwareSelectionStrategy(withoutInputs, HALF_LIFE).requiredInputs()).containsExactlyInAnyOrder(SelectionInputType.COMPETENCY_SIGNALS,
                SelectionInputType.LAST_ACTIVITY);
        assertThat(new DecayAwareSelectionStrategy(new ProportionalSelectionStrategy(1), HALF_LIFE).requiredInputs())
                .isEqualTo(Set.of(SelectionInputType.COMPETENCY_SIGNALS, SelectionInputType.LAST_ACTIVITY));
    }

    @Test
    void testRejectsHalfLifeThatIsNotPositive() {
        ProportionalSelectionStrategy delegate = new ProportionalSelectionStrategy(1);

        assertThatIllegalArgumentException().isThrownBy(() -> new DecayAwareSelectionStrategy(delegate, Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> new DecayAwareSelectionStrategy(delegate, Duration.ofDays(-1)));
    }
}
