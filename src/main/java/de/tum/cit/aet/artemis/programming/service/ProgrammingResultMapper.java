package de.tum.cit.aet.artemis.programming.service;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.assessment.dto.FeedbackDTO;
import de.tum.cit.aet.artemis.programming.dto.ResultDTO.TestCaseDTO;

/** Maps the test case of a feedback item to the shared result test case record. */
public final class ProgrammingResultMapper {

    private ProgrammingResultMapper() {
    }

    public static @Nullable TestCaseDTO testCase(FeedbackDTO.@Nullable TestCaseDTO testCase) {
        if (testCase == null) {
            return null;
        }
        return new TestCaseDTO(testCase.testName(), testCase.id());
    }
}
