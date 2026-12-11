package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.util.Comparator;

/**
 * The orders in which the adaptive strategies rank competencies.
 * <p>
 * Both orders compare the signal rounded to whole percent, so that tiny differences in the signal do not decide, then the release date
 * (earliest first, unknown last), then the ID. They differ only in the direction of the signal.
 */
final class CompetencyRanking {

    /**
     * Lowest signal first, used by {@link WeakestFirstSelectionStrategy} and to break ties in {@link ProportionalSelectionStrategy}.
     */
    static final Comparator<PracticeCompetencyState> WEAKEST_FIRST = bySignal(Comparator.naturalOrder());

    /**
     * Highest signal first, used by {@link NearMasterySelectionStrategy} on the competencies below the threshold.
     */
    static final Comparator<PracticeCompetencyState> STRONGEST_FIRST = bySignal(Comparator.reverseOrder());

    private CompetencyRanking() {
    }

    private static Comparator<PracticeCompetencyState> bySignal(Comparator<Long> signalOrder) {
        return Comparator.comparing((PracticeCompetencyState state) -> Math.round(state.signal() * 100), signalOrder)
                .thenComparing(PracticeCompetencyState::releaseDate, Comparator.nullsLast(Comparator.naturalOrder())).thenComparingLong(PracticeCompetencyState::competencyId);
    }
}
