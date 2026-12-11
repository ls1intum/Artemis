package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.candidates;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.countByCompetency;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.input;
import static de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionTestData.state;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

class PracticeSelectionStrategyTypeTest {

    private static final Duration HALF_LIFE = Duration.ofDays(14);

    private static PracticeSelectionSettings settings(SignalSource signalSource) {
        return new PracticeSelectionSettings(signalSource, 2, 0.9, 2, 1.0, HALF_LIFE);
    }

    private static List<QuizQuestionPoolCandidateDTO> pool(long... competencyIds) {
        List<QuizQuestionPoolCandidateDTO> pool = new ArrayList<>();
        for (long competencyId : competencyIds) {
            pool.addAll(candidates(competencyId, 20));
        }
        return pool;
    }

    @ParameterizedTest
    @EnumSource(PracticeSelectionStrategyType.class)
    void testCreatesEveryStrategyType(PracticeSelectionStrategyType type) {
        PracticeQuestionSelectionStrategy strategy = type.createStrategy(settings(SignalSource.MASTERY));

        List<QuizQuestionPoolCandidateDTO> selected = strategy.select(input(pool(1, 2, 3), 10, List.of(state(1, 0.2), state(2, 0.5), state(3, 0.8)), 1));

        assertThat(selected).hasSize(10).doesNotHaveDuplicates();
        assertThat(strategy.requiredInputs().contains(SelectionInputType.COMPETENCY_SIGNALS)).isEqualTo(type != PracticeSelectionStrategyType.UNIFORM);
    }

    @Test
    void testCreatesTheMatchingStrategyClasses() {
        PracticeSelectionSettings settings = settings(SignalSource.MASTERY);

        assertThat(PracticeSelectionStrategyType.UNIFORM.createStrategy(settings)).isInstanceOf(UniformBaselineSelectionStrategy.class);
        assertThat(PracticeSelectionStrategyType.WEAKEST_FIRST.createStrategy(settings)).isInstanceOf(WeakestFirstSelectionStrategy.class);
        assertThat(PracticeSelectionStrategyType.THRESHOLD.createStrategy(settings)).isInstanceOf(ThresholdSelectionStrategy.class);
        assertThat(PracticeSelectionStrategyType.NEAR_MASTERY.createStrategy(settings)).isInstanceOf(NearMasterySelectionStrategy.class);
        assertThat(PracticeSelectionStrategyType.PROPORTIONAL.createStrategy(settings)).isInstanceOf(ProportionalSelectionStrategy.class);
        assertThat(PracticeSelectionStrategyType.DECAY_AWARE.createStrategy(settings)).isInstanceOf(DecayAwareSelectionStrategy.class);
    }

    @Test
    void testDecayAwareWrapsProportional() {
        PracticeQuestionSelectionStrategy decayAware = PracticeSelectionStrategyType.DECAY_AWARE.createStrategy(settings(SignalSource.MASTERY));
        // Without a last activity, nothing decays, so the result is that of Proportional with the same gamma
        PracticeQuestionSelectionInput input = input(pool(1, 2, 3), 10, List.of(state(1, 0.4), state(2, 0.8), state(3, 0.9)), 4);

        assertThat(decayAware.select(input)).containsExactlyElementsOf(new ProportionalSelectionStrategy(1.0).select(input));
        assertThat(decayAware.requiredInputs()).containsExactlyInAnyOrder(SelectionInputType.COMPETENCY_SIGNALS, SelectionInputType.LAST_ACTIVITY);
    }

    @Test
    void testThresholdIsOneForMasteryAndTheGlobalThresholdOtherwise() {
        assertThat(settings(SignalSource.MASTERY).threshold()).isEqualTo(1.0);
        assertThat(settings(SignalSource.PROGRESS).threshold()).isEqualTo(0.9);
        assertThat(settings(SignalSource.RECENT_SCORE).threshold()).isEqualTo(0.9);
    }

    @Test
    void testThresholdStrategyUsesTheThresholdOfTheSignalSource() {
        PracticeQuestionSelectionInput input = input(pool(1, 2), 10, List.of(state(1, 0.95), state(2, 0.85)), 2);

        Map<Long, Integer> withMastery = countByCompetency(PracticeSelectionStrategyType.THRESHOLD.createStrategy(settings(SignalSource.MASTERY)).select(input));
        Map<Long, Integer> withProgress = countByCompetency(PracticeSelectionStrategyType.THRESHOLD.createStrategy(settings(SignalSource.PROGRESS)).select(input));

        assertThat(withMastery).containsOnlyKeys(1L, 2L);
        assertThat(withProgress).containsOnlyKeys(2L);
    }

    @Test
    void testRejectsInvalidSettings() {
        assertThatIllegalArgumentException().isThrownBy(() -> new PracticeSelectionSettings(SignalSource.MASTERY, 0, 0.9, 2, 1.0, HALF_LIFE));
        assertThatIllegalArgumentException().isThrownBy(() -> new PracticeSelectionSettings(SignalSource.MASTERY, 2, 0, 2, 1.0, HALF_LIFE));
        assertThatIllegalArgumentException().isThrownBy(() -> new PracticeSelectionSettings(SignalSource.MASTERY, 2, 1.1, 2, 1.0, HALF_LIFE));
        assertThatIllegalArgumentException().isThrownBy(() -> new PracticeSelectionSettings(SignalSource.MASTERY, 2, 0.9, 0, 1.0, HALF_LIFE));
        assertThatIllegalArgumentException().isThrownBy(() -> new PracticeSelectionSettings(SignalSource.MASTERY, 2, 0.9, 2, -0.1, HALF_LIFE));
        assertThatIllegalArgumentException().isThrownBy(() -> new PracticeSelectionSettings(SignalSource.MASTERY, 2, 0.9, 2, 1.0, Duration.ZERO));
        assertThatNullPointerException().isThrownBy(() -> new PracticeSelectionSettings(null, 2, 0.9, 2, 1.0, HALF_LIFE));
        assertThatNullPointerException().isThrownBy(() -> new PracticeSelectionSettings(SignalSource.MASTERY, 2, 0.9, 2, 1.0, null));
    }
}
