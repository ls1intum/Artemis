package de.tum.cit.aet.artemis.programming.domain;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;

class ProgrammingExerciseFeatureBonusValidationTest {

    private static ProgrammingExercise exercise(Double featureBonusPoints, double bonusPoints) {
        var exercise = new ProgrammingExercise();
        exercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_COMPLETELY);
        exercise.setMaxPoints(10.0);
        exercise.setBonusPoints(bonusPoints);
        exercise.setFeatureBonusPoints(featureBonusPoints);
        return exercise;
    }

    private static void assertRejected(ProgrammingExercise exercise) {
        assertThatThrownBy(exercise::validateGeneralSettings).isInstanceOf(BadRequestAlertException.class)
                .extracting(exception -> ((BadRequestAlertException) exception).getErrorKey()).isEqualTo("invalidFeatureBonusPoints");
    }

    @ParameterizedTest
    @ValueSource(doubles = { 0, 5, 9999 })
    void acceptsALimitBetweenZeroAnd9999WithoutRegularBonusPoints(double limit) {
        assertThatCode(() -> exercise(limit, 0).validateGeneralSettings()).doesNotThrowAnyException();
    }

    @Test
    void acceptsRegularBonusPointsInCountInMode() {
        assertThatCode(() -> exercise(null, 5).validateGeneralSettings()).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(doubles = { -1, 10000, Double.NaN, Double.POSITIVE_INFINITY })
    void rejectsALimitOutsideZeroTo9999(double limit) {
        assertRejected(exercise(limit, 0));
    }

    @Test
    void rejectsALimitTogetherWithRegularBonusPoints() {
        assertRejected(exercise(5.0, 2));
    }

    @Test
    void rejectsALimitForAnExamExercise() {
        var exercise = exercise(5.0, 0);
        exercise.setExerciseGroup(new ExerciseGroup());
        assertRejected(exercise);
    }
}
