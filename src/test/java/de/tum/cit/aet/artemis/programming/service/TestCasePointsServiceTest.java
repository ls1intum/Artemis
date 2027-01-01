package de.tum.cit.aet.artemis.programming.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestCaseTestRepository;

class TestCasePointsServiceTest {

    private final ProgrammingExerciseTestCaseTestRepository testCaseRepository = mock(ProgrammingExerciseTestCaseTestRepository.class);

    private final TestCasePointsService testCasePointsService = new TestCasePointsService(testCaseRepository);

    private final ProgrammingExercise exercise = new ProgrammingExercise();

    @BeforeEach
    void setUp() {
        exercise.setId(1L);
        exercise.setMaxPoints(10D);
    }

    @Test
    void testCasesMarkedAsNeverVisibleGetNoPoints() {
        useTestCases(testCase(1L, Visibility.ALWAYS, 1D), testCase(2L, Visibility.AFTER_DUE_DATE, 3D), testCase(3L, Visibility.NEVER, 4D).bonusPoints(2D));

        assertThat(testCasePointsService.calculateTestCasePoints(exercise, false)).isEqualTo(Map.of(1L, 2.5D, 2L, 7.5D, 3L, 0D));
        assertThat(testCasePointsService.calculateTestCasePoints(exercise, true)).isEqualTo(Map.of(1L, 2.5D, 2L, 7.5D, 3L, 0D));
    }

    @Test
    void allTestCasesOfTheSolutionCountEquallyWithoutWeights() {
        useTestCases(testCase(1L, Visibility.ALWAYS, 0D), testCase(2L, Visibility.NEVER, 1D));

        assertThat(testCasePointsService.calculateTestCasePoints(exercise, true)).isEqualTo(Map.of(1L, 5D, 2L, 5D));
        assertThat(testCasePointsService.calculateTestCasePoints(exercise, false)).isEqualTo(Map.of(1L, 0D, 2L, 0D));
    }

    private void useTestCases(ProgrammingExerciseTestCase... testCases) {
        when(testCaseRepository.findByExerciseIdAndActive(anyLong(), eq(true))).thenReturn(Set.of(testCases));
    }

    private static ProgrammingExerciseTestCase testCase(long id, Visibility visibility, double weight) {
        var testCase = new ProgrammingExerciseTestCase().testName("test" + id).active(true).visibility(visibility).weight(weight).bonusMultiplier(1D).bonusPoints(0D);
        testCase.setId(id);
        return testCase;
    }
}
