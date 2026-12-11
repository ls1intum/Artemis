package de.tum.cit.aet.artemis.programming.service;

import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.dto.ResultDTO.TestCaseDTO;

/** Maps programming test cases to the shared result test case record. */
public final class ProgrammingResultMapper {

    private ProgrammingResultMapper() {
    }

    public static TestCaseDTO testCase(ProgrammingExerciseTestCase testCase) {
        if (testCase == null) {
            return null;
        }
        return new TestCaseDTO(testCase.getTestName(), testCase.getId());
    }
}
