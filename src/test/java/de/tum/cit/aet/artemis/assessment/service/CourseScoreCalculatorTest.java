package de.tum.cit.aet.artemis.assessment.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.dto.CourseScoreContextDTO;
import de.tum.cit.aet.artemis.assessment.dto.CourseScoreSettingsDTO;
import de.tum.cit.aet.artemis.assessment.dto.ExerciseCourseScoreDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradedPresentationConfigDTO;
import de.tum.cit.aet.artemis.assessment.dto.StudentCourseScoreInputDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.StudentScoresDTO;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO;
import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismCaseScoreDTO;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;

class CourseScoreCalculatorTest {

    private static final long STUDENT_ID = 42L;

    private static final long COURSE_ID = 7L;

    private static final ZonedDateTime CALCULATION_TIME = ZonedDateTime.of(2026, 8, 8, 12, 0, 0, 0, ZoneOffset.UTC);

    private static final CourseScoreSettingsDTO SETTINGS = new CourseScoreSettingsDTO(1, null);

    @Test
    void shouldCalculateIncludedBonusAndRatedScoresFromProjectedInputs() {
        ExerciseCourseScoreDTO completelyIncluded = exercise(1L, IncludedInOverallScore.INCLUDED_COMPLETELY, 10.0, null, null);
        ExerciseCourseScoreDTO bonus = exercise(2L, IncludedInOverallScore.INCLUDED_AS_BONUS, 5.0, null, null);
        ExerciseCourseScoreDTO notIncluded = exercise(3L, IncludedInOverallScore.NOT_INCLUDED, 20.0, null, null);
        ExerciseCourseScoreDTO future = new ExerciseCourseScoreDTO(4L, ExerciseType.TEXT, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.MANUAL,
                CALCULATION_TIME.plusDays(1), CALCULATION_TIME.plusDays(2), null, 30.0, 0.0, COURSE_ID, null, null);
        ExerciseCourseScoreDTO unrated = exercise(5L, IncludedInOverallScore.INCLUDED_COMPLETELY, 2.0, null, null);
        CourseScoreContextDTO context = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(completelyIncluded, bonus, notIncluded, future, unrated), CALCULATION_TIME);

        StudentCourseScoreInputDTO input = input(List.of(grade(1L, 80.0, true), grade(2L, 100.0, true), grade(3L, 100.0, true), grade(4L, 100.0, true),
                new CourseGradeScoreDTO(5L, STUDENT_ID, 5L, 100.0, false, null, ExerciseType.TEXT)), List.of(), 0.0, 0);
        StudentScoresDTO scores = CourseScoreCalculator.calculateCourseScoreForStudent(context, input);

        assertThat(context.maxAndReachablePoints().maxPoints()).isEqualTo(42.0);
        assertThat(context.maxAndReachablePoints().reachablePoints()).isEqualTo(12.0);
        assertThat(scores.absoluteScore()).isEqualTo(13.0);
        assertThat(scores.relativeScore()).isEqualTo(31.0);
        assertThat(scores.currentRelativeScore()).isEqualTo(108.3);
    }

    @Test
    void shouldCreditSingleRatedParticipationForExercise() {
        ExerciseCourseScoreDTO exercise = exercise(1L, IncludedInOverallScore.INCLUDED_COMPLETELY, 10.0, null, null);
        CourseScoreContextDTO context = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(exercise), CALCULATION_TIME);

        StudentScoresDTO scores = CourseScoreCalculator.calculateCourseScoreForStudent(context, input(List.of(grade(101L, 1L, 50.0, true)), List.of(), 0.0, 0));

        assertThat(scores.absoluteScore()).isEqualTo(5.0);
        assertThat(scores.relativeScore()).isEqualTo(50.0);
    }

    @Test
    void shouldCreditTheBestRatedParticipationOncePerExercise() {
        ExerciseCourseScoreDTO exercise = exercise(1L, IncludedInOverallScore.INCLUDED_COMPLETELY, 10.0, null, null);
        CourseScoreContextDTO context = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(exercise), CALCULATION_TIME);

        var input = input(List.of(grade(101L, 1L, 50.0, true), grade(102L, 1L, 60.0, true), grade(103L, 1L, 100.0, false)), List.of(), 0.0, 0);
        StudentScoresDTO scores = CourseScoreCalculator.calculateCourseScoreForStudent(context, input);
        var best = CourseScoreCalculator.bestRatedScoreByExercise(input.gradeScores());
        assertThat(CourseScoreCalculator.calculateCourseScoreForStudent(context, input, best)).isEqualTo(scores);
        assertThat(CourseScoreCalculator.calculateCourseScoreForStudent(context, input.forExerciseType(0), best)).isEqualTo(scores);

        assertThat(scores.absoluteScore()).isEqualTo(6.0);
        assertThat(scores.absoluteScoreTotal()).isEqualTo(6.0);
        assertThat(scores.relativeScore()).isEqualTo(60.0);
    }

    @Test
    void shouldCreditOnlyOneRatedResultPerParticipation() {
        ExerciseCourseScoreDTO exercise = exercise(1L, IncludedInOverallScore.INCLUDED_COMPLETELY, 10.0, null, null);
        CourseScoreContextDTO context = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(exercise), CALCULATION_TIME);

        StudentScoresDTO scores = CourseScoreCalculator.calculateCourseScoreForStudent(context,
                input(List.of(grade(101L, 1L, 60.0, true), grade(101L, 1L, 50.0, true), grade(101L, 1L, 100.0, false)), List.of(), 0.0, 0));

        assertThat(scores.absoluteScore()).isEqualTo(6.0);
    }

    @Test
    void shouldCapVariantPointsAfterApplyingPointDeduction() {
        ExerciseCourseScoreDTO firstVariant = exercise(1L, IncludedInOverallScore.INCLUDED_COMPLETELY, 5.0, 11L, 5.0);
        ExerciseCourseScoreDTO secondVariant = exercise(2L, IncludedInOverallScore.INCLUDED_COMPLETELY, 5.0, 11L, 5.0);
        CourseScoreContextDTO context = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(firstVariant, secondVariant), CALCULATION_TIME);
        PlagiarismCaseScoreDTO deduction = new PlagiarismCaseScoreDTO(STUDENT_ID, 1L, PlagiarismVerdict.POINT_DEDUCTION, 50);
        StudentCourseScoreInputDTO input = input(List.of(grade(1L, 100.0, true), grade(2L, 100.0, true)), List.of(deduction), 0.0, 0);

        StudentScoresDTO scores = CourseScoreCalculator.calculateCourseScoreForStudent(context, input);

        assertThat(scores.absoluteScore()).isEqualTo(5.0);
        assertThat(scores.absoluteScoreTotal()).isEqualTo(7.5);
        assertThat(CourseScoreCalculator.calculateAchievedPointsPerVariantGroup(context, input)).containsExactlyEntriesOf(java.util.Map.of(11L, 5.0));
    }

    @ParameterizedTest
    @EnumSource(value = PlagiarismVerdict.class, names = { "WARNING", "NO_PLAGIARISM" })
    void shouldIgnoreThePercentageStoredWithAnotherVerdict(PlagiarismVerdict verdict) {
        CourseScoreContextDTO context = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(exercise(1L, IncludedInOverallScore.INCLUDED_COMPLETELY, 10.0, null, null)),
                CALCULATION_TIME);
        // Earlier versions kept the percentage of a point deduction when the verdict changed to another one
        PlagiarismCaseScoreDTO earlierDeduction = new PlagiarismCaseScoreDTO(STUDENT_ID, 1L, verdict, 50);
        StudentCourseScoreInputDTO input = input(List.of(grade(1L, 100.0, true)), List.of(earlierDeduction), 0.0, 0);

        assertThat(earlierDeduction.pointDeduction()).isZero();
        assertThat(CourseScoreCalculator.calculateCourseScoreForStudent(context, input).absoluteScore()).isEqualTo(10.0);
    }

    @Test
    void shouldZeroEveryScoreForPlagiarismVerdict() {
        CourseScoreContextDTO context = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(exercise(1L, IncludedInOverallScore.INCLUDED_COMPLETELY, 10.0, 11L, 10.0)),
                CALCULATION_TIME);
        StudentCourseScoreInputDTO input = input(List.of(grade(1L, 100.0, true)), List.of(new PlagiarismCaseScoreDTO(STUDENT_ID, 1L, PlagiarismVerdict.PLAGIARISM, 0)), 0.0, 0);

        assertThat(CourseScoreCalculator.calculateCourseScoreForStudent(context, input)).isEqualTo(new StudentScoresDTO(0.0, 0.0, 0.0, 0.0, 0.0));
        assertThat(CourseScoreCalculator.calculateAchievedPointsPerVariantGroup(context, input)).isEmpty();
    }

    @Test
    void shouldCalculateGradedAndBasicPresentationsFromExplicitInputs() {
        ExerciseCourseScoreDTO exercise = exercise(1L, IncludedInOverallScore.INCLUDED_COMPLETELY, 5.0, null, null);
        CourseScoreContextDTO gradedContext = CourseScoreCalculator.createContext(SETTINGS, new GradedPresentationConfigDTO(2, 37.5), Set.of(exercise), CALCULATION_TIME);
        StudentCourseScoreInputDTO gradedInput = input(List.of(), List.of(), 150.0, 0);

        StudentScoresDTO gradedScores = CourseScoreCalculator.calculateCourseScoreForStudent(gradedContext, gradedInput);

        assertThat(gradedContext.maxAndReachablePoints().maxPoints()).isEqualTo(8.0);
        assertThat(gradedContext.maxAndReachablePoints().reachablePoints()).isEqualTo(8.0);
        assertThat(gradedContext.maxAndReachablePoints().reachablePresentationPoints()).isEqualTo(3.0);
        assertThat(gradedScores.presentationScore()).isEqualTo(2.3);
        assertThat(gradedScores.absoluteScore()).isEqualTo(2.3);

        CourseScoreContextDTO basicContext = CourseScoreCalculator.createContext(new CourseScoreSettingsDTO(1, 2), null, Set.of(exercise), CALCULATION_TIME);
        StudentScoresDTO basicScores = CourseScoreCalculator.calculateCourseScoreForStudent(basicContext, input(List.of(), List.of(), 0.0, 1));

        assertThat(basicScores.presentationScore()).isEqualTo(1.0);
        assertThat(basicScores.absoluteScore()).isZero();
    }

    @Test
    void shouldBaseMaximumPresentationPointsOnMaximumExercisePointsWhenAssessmentIsPending() {
        ExerciseCourseScoreDTO assessmentDone = exercise(1L, IncludedInOverallScore.INCLUDED_COMPLETELY, 10.0, null, null);
        ExerciseCourseScoreDTO assessmentPending = scoreExercise(2L, ExerciseType.TEXT, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.MANUAL,
                CALCULATION_TIME.plusDays(1), CALCULATION_TIME.plusDays(2), null, 10.0, null, null);

        CourseScoreContextDTO context = CourseScoreCalculator.createContext(SETTINGS, new GradedPresentationConfigDTO(2, 25.0), Set.of(assessmentDone, assessmentPending),
                CALCULATION_TIME);

        assertThat(context.maxAndReachablePoints().maxPoints()).isEqualTo(26.7);
        assertThat(context.maxAndReachablePoints().reachablePoints()).isEqualTo(13.3);
        assertThat(context.maxAndReachablePoints().reachablePresentationPoints()).isEqualTo(3.3);
    }

    @Test
    void shouldUseTheProvidedCalculationTimeForAutomaticAssessmentReachability() {
        ExerciseCourseScoreDTO exercise = new ExerciseCourseScoreDTO(1L, ExerciseType.PROGRAMMING, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.AUTOMATIC,
                CALCULATION_TIME.minusDays(1), CALCULATION_TIME.minusHours(1), CALCULATION_TIME.plusMinutes(1), 10.0, 0.0, COURSE_ID, null, null);

        CourseScoreContextDTO beforeFinalBuild = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(exercise), CALCULATION_TIME);
        CourseScoreContextDTO afterFinalBuild = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(exercise), CALCULATION_TIME.plusMinutes(2));

        assertThat(beforeFinalBuild.maxAndReachablePoints().maxPoints()).isEqualTo(10.0);
        assertThat(beforeFinalBuild.maxAndReachablePoints().reachablePoints()).isZero();
        assertThat(afterFinalBuild.maxAndReachablePoints().maxPoints()).isEqualTo(10.0);
        assertThat(afterFinalBuild.maxAndReachablePoints().reachablePoints()).isEqualTo(10.0);
    }

    @ParameterizedTest
    @EnumSource(ExerciseType.class)
    void shouldIncludeFutureExercisesInMaximumButOnlyReachAutomaticallyAssessedProgramming(ExerciseType type) {
        AssessmentType assessmentType = type == ExerciseType.PROGRAMMING ? AssessmentType.AUTOMATIC : AssessmentType.MANUAL;
        ExerciseCourseScoreDTO exercise = scoreExercise(1L, type, IncludedInOverallScore.INCLUDED_COMPLETELY, assessmentType, CALCULATION_TIME.plusDays(1), null, null, 10.0, null,
                null);

        CourseScoreContextDTO context = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(exercise), CALCULATION_TIME);

        assertThat(context.maxAndReachablePoints().maxPoints()).as("max points for %s are included regardless of the future due date", type).isEqualTo(10.0);
        double expectedReachablePoints = type == ExerciseType.PROGRAMMING ? 10.0 : 0.0;
        assertThat(context.maxAndReachablePoints().reachablePoints()).as("reachable points for %s respect its scoring window", type).isEqualTo(expectedReachablePoints);
    }

    @Test
    void shouldCountReachableAndAchievedQuizPointsOnlyAfterTheDueDate() {
        ZonedDateTime quizDueDate = CALCULATION_TIME.plusDays(1);
        ExerciseCourseScoreDTO quiz = scoreExercise(1L, ExerciseType.QUIZ, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.AUTOMATIC, quizDueDate, null, null, 10.0,
                null, null);

        CourseScoreContextDTO beforeQuizEnds = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(quiz), CALCULATION_TIME);
        CourseScoreContextDTO atQuizEnd = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(quiz), quizDueDate);
        CourseScoreContextDTO afterQuizEnds = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(quiz), quizDueDate.plusNanos(1));

        assertThat(beforeQuizEnds.maxAndReachablePoints().maxPoints()).isEqualTo(10.0);
        assertThat(beforeQuizEnds.maxAndReachablePoints().reachablePoints()).isZero();
        assertThat(atQuizEnd.maxAndReachablePoints().reachablePoints()).isZero();
        assertThat(afterQuizEnds.maxAndReachablePoints().maxPoints()).isEqualTo(10.0);
        assertThat(afterQuizEnds.maxAndReachablePoints().reachablePoints()).isEqualTo(10.0);

        StudentCourseScoreInputDTO input = input(List.of(grade(1L, 50.0, true)), List.of(), 0.0, 0);
        StudentScoresDTO beforeQuizScores = CourseScoreCalculator.calculateCourseScoreForStudent(beforeQuizEnds, input);
        StudentScoresDTO afterQuizScores = CourseScoreCalculator.calculateCourseScoreForStudent(afterQuizEnds, input);
        assertThat(beforeQuizScores.relativeScore()).isZero();
        assertThat(beforeQuizScores.currentRelativeScore()).isZero();
        assertThat(afterQuizScores.relativeScore()).isEqualTo(50.0);
        assertThat(afterQuizScores.currentRelativeScore()).isEqualTo(50.0);
    }

    @Test
    void shouldPreserveReachabilityForQuizWithoutDueDate() {
        ExerciseCourseScoreDTO quizWithoutDueDate = scoreExercise(1L, ExerciseType.QUIZ, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.AUTOMATIC, null, null, null,
                10.0, null, null);

        CourseScoreContextDTO context = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(quizWithoutDueDate), CALCULATION_TIME);

        assertThat(context.maxAndReachablePoints().maxPoints()).isEqualTo(10.0);
        assertThat(context.maxAndReachablePoints().reachablePoints()).isEqualTo(10.0);
    }

    @Test
    void shouldReturnZeroScoresForAnEmptyProjectedInput() {
        CourseScoreContextDTO context = CourseScoreCalculator.createContext(SETTINGS, new GradedPresentationConfigDTO(2, 25.0), Set.of(), CALCULATION_TIME);

        StudentScoresDTO scores = CourseScoreCalculator.calculateCourseScoreForStudent(context, input(List.of(), List.of(), 100.0, 3));

        assertThat(context.exercises()).isEmpty();
        assertThat(context.maxAndReachablePoints()).isEqualTo(new de.tum.cit.aet.artemis.assessment.dto.MaxAndReachablePointsDTO(0.0, 0.0, 0.0));
        assertThat(context.usesGradedPresentations()).isFalse();
        assertThat(scores).isEqualTo(new StudentScoresDTO(0.0, 0.0, 0.0, 0.0, 0.0));
        assertThat(CourseScoreCalculator.calculateAchievedPointsPerVariantGroup(context, input(List.of(), List.of(), 100.0, 3))).isEmpty();
    }

    @Test
    void shouldIncludeExercisesOnlyWhenTheirScoringWindowHasOpened() {
        ExerciseCourseScoreDTO manualFuture = scoreExercise(1L, ExerciseType.TEXT, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.MANUAL,
                CALCULATION_TIME.plusMinutes(1), null, null, 10.0, null, null);
        ExerciseCourseScoreDTO manualAtBoundary = scoreExercise(2L, ExerciseType.TEXT, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.MANUAL, CALCULATION_TIME, null,
                null, 10.0, null, null);
        ExerciseCourseScoreDTO manualPast = scoreExercise(3L, ExerciseType.TEXT, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.MANUAL,
                CALCULATION_TIME.minusMinutes(1), null, null, 10.0, null, null);
        ExerciseCourseScoreDTO manualWithoutDueDate = scoreExercise(4L, ExerciseType.TEXT, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.MANUAL, null, null, null,
                10.0, null, null);
        ExerciseCourseScoreDTO excluded = scoreExercise(5L, ExerciseType.TEXT, IncludedInOverallScore.NOT_INCLUDED, AssessmentType.MANUAL, null, null, null, 10.0, null, null);
        ExerciseCourseScoreDTO automaticFutureBuild = scoreExercise(6L, ExerciseType.PROGRAMMING, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.AUTOMATIC,
                CALCULATION_TIME.minusDays(1), null, CALCULATION_TIME.plusMinutes(1), 10.0, null, null);
        ExerciseCourseScoreDTO automaticAtBuildBoundary = scoreExercise(7L, ExerciseType.PROGRAMMING, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.AUTOMATIC,
                CALCULATION_TIME.minusDays(1), null, CALCULATION_TIME, 10.0, null, null);
        ExerciseCourseScoreDTO automaticPastBuild = scoreExercise(8L, ExerciseType.PROGRAMMING, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.AUTOMATIC,
                CALCULATION_TIME.plusDays(1), null, CALCULATION_TIME.minusMinutes(1), 10.0, null, null);
        ExerciseCourseScoreDTO automaticWithoutFinalBuild = scoreExercise(9L, ExerciseType.PROGRAMMING, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.AUTOMATIC,
                CALCULATION_TIME.plusDays(1), null, null, 10.0, null, null);

        assertThat(CourseScoreCalculator.includeIntoScoreCalculation(manualFuture, CALCULATION_TIME)).isFalse();
        assertThat(CourseScoreCalculator.includeIntoScoreCalculation(manualAtBoundary, CALCULATION_TIME)).isFalse();
        assertThat(CourseScoreCalculator.includeIntoScoreCalculation(manualPast, CALCULATION_TIME)).isTrue();
        assertThat(CourseScoreCalculator.includeIntoScoreCalculation(manualWithoutDueDate, CALCULATION_TIME)).isTrue();
        assertThat(CourseScoreCalculator.includeIntoScoreCalculation(excluded, CALCULATION_TIME)).isFalse();
        assertThat(CourseScoreCalculator.includeIntoScoreCalculation(automaticFutureBuild, CALCULATION_TIME)).isFalse();
        assertThat(CourseScoreCalculator.includeIntoScoreCalculation(automaticAtBuildBoundary, CALCULATION_TIME)).isFalse();
        assertThat(CourseScoreCalculator.includeIntoScoreCalculation(automaticPastBuild, CALCULATION_TIME)).isTrue();
        assertThat(CourseScoreCalculator.includeIntoScoreCalculation(automaticWithoutFinalBuild, CALCULATION_TIME)).isTrue();
    }

    @Test
    void shouldKeepMaximumAndReachablePointsSeparateUntilAssessmentIsDone() {
        ExerciseCourseScoreDTO assessmentPending = scoreExercise(1L, ExerciseType.TEXT, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.MANUAL,
                CALCULATION_TIME.minusDays(2), CALCULATION_TIME.plusDays(1), null, 10.0, null, null);
        ExerciseCourseScoreDTO assessmentDone = scoreExercise(2L, ExerciseType.TEXT, IncludedInOverallScore.INCLUDED_COMPLETELY, AssessmentType.MANUAL,
                CALCULATION_TIME.minusDays(2), CALCULATION_TIME.minusDays(1), null, 10.0, null, null);
        CourseScoreContextDTO context = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(assessmentPending, assessmentDone), CALCULATION_TIME);

        StudentScoresDTO scores = CourseScoreCalculator.calculateCourseScoreForStudent(context, input(List.of(grade(1L, 50.0, true), grade(2L, 50.0, true)), List.of(), 0.0, 0));

        assertThat(context.maxAndReachablePoints().maxPoints()).isEqualTo(20.0);
        assertThat(context.maxAndReachablePoints().reachablePoints()).isEqualTo(10.0);
        assertThat(scores.absoluteScore()).isEqualTo(10.0);
        assertThat(scores.absoluteScoreTotal()).isEqualTo(10.0);
        assertThat(scores.relativeScore()).isEqualTo(50.0);
        assertThat(scores.currentRelativeScore()).isEqualTo(100.0);
    }

    @Test
    void shouldRoundEachExerciseBeforeSummingAndIgnoreUnratedResults() {
        CourseScoreSettingsDTO oneDecimal = new CourseScoreSettingsDTO(1, null);
        Set<ExerciseCourseScoreDTO> exercises = Set.of(exercise(1L, IncludedInOverallScore.INCLUDED_COMPLETELY, 1.0, null, null),
                exercise(2L, IncludedInOverallScore.INCLUDED_COMPLETELY, 1.0, null, null), exercise(3L, IncludedInOverallScore.INCLUDED_COMPLETELY, 1.0, null, null));
        CourseScoreContextDTO context = CourseScoreCalculator.createContext(oneDecimal, null, exercises, CALCULATION_TIME);
        StudentCourseScoreInputDTO input = input(List.of(grade(1L, 105.0, true), grade(2L, 105.0, true), grade(3L, 100.0, false)), List.of(), 0.0, 0);

        StudentScoresDTO scores = CourseScoreCalculator.calculateCourseScoreForStudent(context, input);

        assertThat(scores.absoluteScore()).as("1.05 points are rounded to 1.1 before the two exercises are summed").isEqualTo(2.2);
        assertThat(scores.absoluteScoreTotal()).isEqualTo(2.2);
        assertThat(scores.relativeScore()).isEqualTo(73.3);
        assertThat(scores.currentRelativeScore()).isEqualTo(73.3);
        assertThat(scores.presentationScore()).isZero();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void shouldIgnoreOtherStudentsPlagiarismAndUseTheMoreSevereCaseForAnExercise(boolean moreSevereCaseFirst) {
        ExerciseCourseScoreDTO exercise = exercise(1L, IncludedInOverallScore.INCLUDED_COMPLETELY, 10.0, null, null);
        CourseScoreContextDTO context = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(exercise), CALCULATION_TIME);
        PlagiarismCaseScoreDTO lowerDeduction = new PlagiarismCaseScoreDTO(STUDENT_ID, 1L, PlagiarismVerdict.POINT_DEDUCTION, 20);
        PlagiarismCaseScoreDTO higherDeduction = new PlagiarismCaseScoreDTO(STUDENT_ID, 1L, PlagiarismVerdict.POINT_DEDUCTION, 50);
        PlagiarismCaseScoreDTO warning = new PlagiarismCaseScoreDTO(STUDENT_ID, 1L, PlagiarismVerdict.WARNING, 0);
        PlagiarismCaseScoreDTO otherStudentsCase = new PlagiarismCaseScoreDTO(99L, 1L, PlagiarismVerdict.PLAGIARISM, 0);
        // the order of the projection rows must not decide which case counts
        List<PlagiarismCaseScoreDTO> cases = moreSevereCaseFirst ? List.of(otherStudentsCase, higherDeduction, warning, lowerDeduction)
                : List.of(otherStudentsCase, lowerDeduction, warning, higherDeduction);

        StudentScoresDTO scores = CourseScoreCalculator.calculateCourseScoreForStudent(context, input(List.of(grade(1L, 100.0, true)), cases, 0.0, 0));

        assertThat(scores.absoluteScore()).isEqualTo(5.0);
        assertThat(scores.absoluteScoreTotal()).isEqualTo(5.0);
        assertThat(scores.relativeScore()).isEqualTo(50.0);
        assertThat(scores.currentRelativeScore()).isEqualTo(50.0);
    }

    @Test
    void shouldReportUncappedPointsForVariantGroupsWithoutAMaximum() {
        ExerciseCourseScoreDTO firstVariant = exercise(1L, IncludedInOverallScore.INCLUDED_COMPLETELY, 4.0, 11L, null);
        ExerciseCourseScoreDTO secondVariant = exercise(2L, IncludedInOverallScore.INCLUDED_COMPLETELY, 6.0, 11L, null);
        CourseScoreContextDTO context = CourseScoreCalculator.createContext(SETTINGS, null, Set.of(firstVariant, secondVariant), CALCULATION_TIME);
        StudentCourseScoreInputDTO input = input(List.of(grade(1L, 100.0, true), grade(2L, 100.0, true)), List.of(), 0.0, 0);

        StudentScoresDTO scores = CourseScoreCalculator.calculateCourseScoreForStudent(context, input);

        assertThat(context.maxAndReachablePoints().maxPoints()).isEqualTo(10.0);
        assertThat(context.maxAndReachablePoints().reachablePoints()).isEqualTo(10.0);
        assertThat(scores.absoluteScore()).isEqualTo(10.0);
        assertThat(scores.absoluteScoreTotal()).isEqualTo(10.0);
        assertThat(CourseScoreCalculator.calculateAchievedPointsPerVariantGroup(context, input)).containsExactlyEntriesOf(Map.of(11L, 10.0));
    }

    @Test
    void shouldHandlePresentationCalculationBoundariesWithoutImplicitInputs() {
        GradedPresentationConfigDTO configured = new GradedPresentationConfigDTO(2, 25.0);

        assertThat(CourseScoreCalculator.calculatePresentationPoints(configured, 4.0, 100.0, 1)).isEqualTo(2.0);
        assertThat(CourseScoreCalculator.calculatePresentationPoints(null, 4.0, 100.0, 1)).isZero();
        assertThat(CourseScoreCalculator.calculatePresentationPoints(new GradedPresentationConfigDTO(0, 25.0), 4.0, 100.0, 1)).isZero();
        assertThat(CourseScoreCalculator.calculatePresentationPoints(configured, 4.0, 0.0, 1)).isZero();

        assertThat(CourseScoreCalculator.calculateReachablePresentationPoints(configured, 9.0, 1)).isEqualTo(3.0);
        assertThat(CourseScoreCalculator.calculateReachablePresentationPoints(null, 9.0, 1)).isZero();
        assertThat(CourseScoreCalculator.calculateReachablePresentationPoints(new GradedPresentationConfigDTO(2, 0.0), 9.0, 1)).isZero();
        assertThat(CourseScoreCalculator.calculateReachablePresentationPoints(configured, 0.0, 1)).isZero();
    }

    @Test
    void shouldCreateAnExerciseTypeInputWithoutCourseWideGradedPresentations() {
        CourseGradeScoreDTO grade = grade(1L, 75.0, true);
        PlagiarismCaseScoreDTO plagiarismCase = new PlagiarismCaseScoreDTO(STUDENT_ID, 1L, PlagiarismVerdict.POINT_DEDUCTION, 10);
        StudentCourseScoreInputDTO courseInput = input(List.of(grade), List.of(plagiarismCase), 175.0, 5);

        StudentCourseScoreInputDTO typeInput = courseInput.forExerciseType(2);

        assertThat(typeInput.studentId()).isEqualTo(STUDENT_ID);
        assertThat(typeInput.gradeScores()).containsExactly(grade);
        assertThat(typeInput.plagiarismCases()).containsExactly(plagiarismCase);
        assertThat(typeInput.gradedPresentationScoreSum()).isZero();
        assertThat(typeInput.basicPresentationScoreCount()).isEqualTo(2);
    }

    private static ExerciseCourseScoreDTO exercise(long id, IncludedInOverallScore includedInOverallScore, double maxPoints, Long variantGroupId, Double variantGroupMaxPoints) {
        return scoreExercise(id, ExerciseType.TEXT, includedInOverallScore, AssessmentType.MANUAL, CALCULATION_TIME.minusDays(2), CALCULATION_TIME.minusDays(1), null, maxPoints,
                variantGroupId, variantGroupMaxPoints);
    }

    private static ExerciseCourseScoreDTO scoreExercise(long id, ExerciseType type, IncludedInOverallScore includedInOverallScore, AssessmentType assessmentType,
            ZonedDateTime dueDate, ZonedDateTime assessmentDueDate, ZonedDateTime finalBuildDate, double maxPoints, Long variantGroupId, Double variantGroupMaxPoints) {
        return new ExerciseCourseScoreDTO(id, type, includedInOverallScore, assessmentType, dueDate, assessmentDueDate, finalBuildDate, maxPoints, 0.0, COURSE_ID, variantGroupId,
                variantGroupMaxPoints);
    }

    private static CourseGradeScoreDTO grade(long exerciseId, double score, boolean rated) {
        return grade(exerciseId, exerciseId, score, rated);
    }

    private static CourseGradeScoreDTO grade(long participationId, long exerciseId, double score, boolean rated) {
        return new CourseGradeScoreDTO(participationId, STUDENT_ID, exerciseId, score, rated, null, ExerciseType.TEXT);
    }

    private static StudentCourseScoreInputDTO input(List<CourseGradeScoreDTO> grades, List<PlagiarismCaseScoreDTO> plagiarismCases, double presentationScoreSum,
            long basicPresentationScoreCount) {
        return new StudentCourseScoreInputDTO(STUDENT_ID, grades, plagiarismCases, presentationScoreSum, basicPresentationScoreCount);
    }
}
