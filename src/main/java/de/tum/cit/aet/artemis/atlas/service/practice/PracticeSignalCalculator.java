package de.tum.cit.aet.artemis.atlas.service.practice;

import java.util.Comparator;
import java.util.List;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeExerciseScoreDTO;
import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyProgressService;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.SignalSource;

/**
 * Calculates the signal of a competency for practice question selection from each {@link SignalSource}.
 * Every signal is in [0, 1], and missing data gives 0.
 */
final class PracticeSignalCalculator {

    /**
     * How much of the previous average a newer score keeps in the recent score. Provisional, varied in the simulation benchmark.
     */
    static final double RECENT_SCORE_SMOOTHING = 0.5;

    private PracticeSignalCalculator() {
    }

    /**
     * The mastery relative to the mastery threshold of the competency.
     *
     * @param progress         the progress, from 0 to 100, or {@code null} if the student has none
     * @param confidence       the confidence factor, or {@code null}, which counts as 1
     * @param masteryThreshold the mastery threshold of the competency, from 0 to 100; a threshold of 0 or less counts as reached once the student has progress
     * @return the mastery as a fraction of the threshold, in [0, 1]
     */
    static double mastery(@Nullable Double progress, @Nullable Double confidence, int masteryThreshold) {
        if (progress == null) {
            return 0;
        }
        if (masteryThreshold <= 0) {
            return 1;
        }
        double mastery = CompetencyProgressService.getMastery(progress, confidence != null ? confidence : 1);
        return clamp(mastery / masteryThreshold);
    }

    /**
     * The progress as a fraction.
     *
     * @param progress the progress, from 0 to 100, or {@code null} if the student has none
     * @return the progress in [0, 1]
     */
    static double progress(@Nullable Double progress) {
        return progress == null ? 0 : clamp(progress / 100);
    }

    /**
     * An exponential moving average of the latest exercise scores, oldest first.
     * <p>
     * It starts with the oldest score. Each newer score moves the average towards itself by {@code (1 − α) · weight}, where α is
     * {@link #RECENT_SCORE_SMOOTHING} and the weight is the link weight of the exercise, clamped to [0, 1].
     *
     * @param scores the scores of the exercises linked to one competency
     * @return the average in [0, 1], or 0 if there are no scores
     */
    static double recentScore(List<PracticeExerciseScoreDTO> scores) {
        List<PracticeExerciseScoreDTO> ordered = scores.stream()
                .sorted(Comparator.comparing(PracticeExerciseScoreDTO::lastModifiedDate).thenComparingLong(PracticeExerciseScoreDTO::exerciseId)).toList();
        if (ordered.isEmpty()) {
            return 0;
        }
        double average = normalizedScore(ordered.getFirst());
        for (PracticeExerciseScoreDTO score : ordered.subList(1, ordered.size())) {
            average += (1 - RECENT_SCORE_SMOOTHING) * clamp(score.linkWeight()) * (normalizedScore(score) - average);
        }
        return average;
    }

    private static double normalizedScore(PracticeExerciseScoreDTO score) {
        return clamp(score.lastScore() / 100);
    }

    private static double clamp(double value) {
        return Math.clamp(value, 0.0, 1.0);
    }
}
