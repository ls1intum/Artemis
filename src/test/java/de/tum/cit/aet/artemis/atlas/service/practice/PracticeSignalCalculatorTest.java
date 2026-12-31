package de.tum.cit.aet.artemis.atlas.service.practice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.util.List;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeExerciseScoreDTO;

class PracticeSignalCalculatorTest {

    private static final Offset<Double> PRECISION = within(1e-9);

    private static final Instant START = Instant.parse("2026-11-01T10:00:00Z");

    private static PracticeExerciseScoreDTO score(long exerciseId, double score, int minutesAfterStart) {
        return score(exerciseId, score, minutesAfterStart, 1);
    }

    private static PracticeExerciseScoreDTO score(long exerciseId, double score, int minutesAfterStart, double linkWeight) {
        return new PracticeExerciseScoreDTO(1L, exerciseId, linkWeight, score, START.plusSeconds(60L * minutesAfterStart));
    }

    @Test
    void testMasteryIsRelativeToThreshold() {
        assertThat(PracticeSignalCalculator.mastery(50.0, 1.0, 80)).isCloseTo(0.625, PRECISION);
    }

    @Test
    void testMasteryAppliesConfidenceAndIsCappedAtOne() {
        assertThat(PracticeSignalCalculator.mastery(40.0, 1.5, 80)).isCloseTo(0.75, PRECISION);
        assertThat(PracticeSignalCalculator.mastery(70.0, 1.5, 80)).isEqualTo(1.0);
    }

    @Test
    void testMasteryWithoutProgressOrConfidence() {
        assertThat(PracticeSignalCalculator.mastery(null, 1.0, 80)).isZero();
        assertThat(PracticeSignalCalculator.mastery(40.0, null, 80)).isCloseTo(PracticeSignalCalculator.mastery(40.0, 1.0, 80), PRECISION);
    }

    @Test
    void testMasteryWithThresholdZeroIsReached() {
        assertThat(PracticeSignalCalculator.mastery(0.0, 1.0, 0)).isEqualTo(1.0);
        // Missing data gives 0 for every threshold
        assertThat(PracticeSignalCalculator.mastery(null, null, 0)).isZero();
    }

    @Test
    void testProgressIsScaledAndClamped() {
        assertThat(PracticeSignalCalculator.progress(42.0)).isCloseTo(0.42, PRECISION);
        assertThat(PracticeSignalCalculator.progress(120.0)).isEqualTo(1.0);
        assertThat(PracticeSignalCalculator.progress(-5.0)).isZero();
        assertThat(PracticeSignalCalculator.progress(null)).isZero();
    }

    @Test
    void testRecentScoreMovesTowardsNewerScores() {
        // 0.4, then 0.4 + 0.5 · (0.6 − 0.4) = 0.5, then 0.5 + 0.5 · (0.9 − 0.5) = 0.7
        assertThat(PracticeSignalCalculator.recentScore(List.of(score(3, 90, 2), score(1, 40, 0), score(2, 60, 1)))).isCloseTo(0.7, PRECISION);
    }

    @Test
    void testRecentScoreOfOneScoreIsThatScore() {
        assertThat(PracticeSignalCalculator.recentScore(List.of(score(1, 35, 0)))).isCloseTo(0.35, PRECISION);
    }

    @Test
    void testRecentScoreLinkWeightScalesTheStep() {
        assertThat(PracticeSignalCalculator.recentScore(List.of(score(1, 40, 0), score(2, 100, 1, 0.5)))).isCloseTo(0.55, PRECISION);
    }

    @Test
    void testRecentScoreClampsBonusAndIsZeroWithoutScores() {
        assertThat(PracticeSignalCalculator.recentScore(List.of(score(1, 130, 0)))).isEqualTo(1.0);
        assertThat(PracticeSignalCalculator.recentScore(List.of())).isZero();
    }

    @Test
    void testRecentScoreOrdersEqualTimestampsByExerciseId() {
        // Exercise 1 comes first: 0.2, then 0.2 + 0.5 · (0.8 − 0.2) = 0.5
        assertThat(PracticeSignalCalculator.recentScore(List.of(score(2, 80, 0), score(1, 20, 0)))).isCloseTo(0.5, PRECISION);
    }
}
