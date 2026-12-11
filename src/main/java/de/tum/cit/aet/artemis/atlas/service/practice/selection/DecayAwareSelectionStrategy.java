package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

/**
 * Adaptive strategy that lets competencies the student has not worked on for a while look weaker, so that they come back.
 * <p>
 * It is a wrapper, not an allocation rule of its own: it halves each signal for every half-life since the last exercise activity in the
 * competency and passes the input with these signals to its delegate. A competency without a last activity keeps its signal. Everything
 * else in the input and the result of the delegate stay unchanged.
 */
public final class DecayAwareSelectionStrategy implements PracticeQuestionSelectionStrategy {

    /**
     * The time after which a signal has halved. A placeholder until the simulation benchmark determines a value.
     */
    public static final Duration DEFAULT_HALF_LIFE = Duration.ofDays(14);

    private final PracticeQuestionSelectionStrategy delegate;

    private final Duration halfLife;

    /**
     * Creates the strategy.
     *
     * @param delegate the strategy that selects the questions with the decayed signals
     * @param halfLife the time after which a signal has halved, positive
     */
    public DecayAwareSelectionStrategy(PracticeQuestionSelectionStrategy delegate, Duration halfLife) {
        this.delegate = Objects.requireNonNull(delegate, "The delegate is required");
        this.halfLife = requireValidHalfLife(halfLife);
    }

    /**
     * Rejects a missing half-life and one that is not positive.
     *
     * @param halfLife the time after which a signal has halved
     * @return the half-life
     */
    static Duration requireValidHalfLife(Duration halfLife) {
        Objects.requireNonNull(halfLife, "The half-life is required");
        if (halfLife.isNegative() || halfLife.isZero()) {
            throw new IllegalArgumentException("The half-life must be positive, but was " + halfLife);
        }
        return halfLife;
    }

    /**
     * Selects with the delegate, using the decayed signals.
     *
     * @param input the candidates to choose from, the size of the quiz, the competency states, the seed and the time of the selection
     * @return the selection of the delegate
     */
    @Override
    public List<QuizQuestionPoolCandidateDTO> select(PracticeQuestionSelectionInput input) {
        List<PracticeCompetencyState> decayed = input.competencies().stream().map(state -> new PracticeCompetencyState(state.competencyId(),
                decayedSignal(state.signal(), state.lastActivity(), input.now(), halfLife), state.releaseDate(), state.lastActivity())).toList();
        return delegate.select(new PracticeQuestionSelectionInput(input.candidates(), input.quizSize(), decayed, input.seed(), input.now()));
    }

    /**
     * The signal after exponential decay: {@code signal · 2^(−Δt / halfLife)}, where Δt is the time since the last activity and never negative.
     *
     * @param signal       the signal, in [0, 1]
     * @param lastActivity the last exercise activity in the competency, or {@code null}, which keeps the signal
     * @param now          the time of the selection
     * @param halfLife     the time after which the signal has halved
     * @return the decayed signal, in [0, signal]
     */
    static double decayedSignal(double signal, @Nullable Instant lastActivity, Instant now, Duration halfLife) {
        if (lastActivity == null || !lastActivity.isBefore(now)) {
            return signal;
        }
        return signal * Math.pow(2, -seconds(Duration.between(lastActivity, now)) / seconds(halfLife));
    }

    // In seconds, because a long half-life in nanoseconds would overflow
    private static double seconds(Duration duration) {
        return duration.getSeconds() + duration.getNano() / 1e9;
    }

    @Override
    public Set<SelectionInputType> requiredInputs() {
        Set<SelectionInputType> inputs = EnumSet.of(SelectionInputType.COMPETENCY_SIGNALS, SelectionInputType.LAST_ACTIVITY);
        inputs.addAll(delegate.requiredInputs());
        return Set.copyOf(inputs);
    }
}
