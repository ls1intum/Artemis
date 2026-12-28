package de.tum.cit.aet.artemis.programming.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.TestCaseFeedback;
import de.tum.cit.aet.artemis.localci.domain.BuildJob;
import de.tum.cit.aet.artemis.localci.test_repository.BuildJobTestRepository;
import de.tum.cit.aet.artemis.programming.AbstractProgrammingIntegrationIndependentTest;

class ContainerResultPersistenceIntegrationTest extends AbstractProgrammingIntegrationIndependentTest {

    @Autowired
    private BuildJobTestRepository buildJobRepository;

    private Result aggregate;

    @BeforeEach
    void setUp() {
        var course = programmingExerciseUtilService.addCourseWithOneProgrammingExerciseAndTestCases();
        var exercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(course.getExercises().iterator().next().getId());
        var submission = programmingExerciseUtilService.createProgrammingSubmission(exercise.getSolutionParticipation(), false);
        aggregate = new Result().assessmentType(AssessmentType.AUTOMATIC).submission(submission);
        aggregate.setExerciseId(exercise.getId());
        aggregate = resultRepository.save(aggregate);
    }

    @Test
    void failedReplacementRestoresTheEarlierContainersReport() {
        var testCase = testCaseRepository.findByExerciseId(aggregate.getExerciseId()).iterator().next();
        TestCaseFeedback earlier = new TestCaseFeedback();
        earlier.setResult(aggregate);
        earlier.setTestCase(testCase);
        earlier.setPositive(true);
        testCaseFeedbackRepository.save(earlier);

        TestCaseFeedback replacement = new TestCaseFeedback();
        replacement.setResult(aggregate);
        replacement.setPositive(false);
        // Missing the mandatory test case makes the insert fail after the previous row was deleted.
        assertThatThrownBy(() -> testCaseFeedbackRepository.appendContainerFeedback(aggregate.getId(), Set.of(testCase.getId()), List.of(replacement)))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(testCaseFeedbackRepository.findWithTestCaseAndMessageByResultId(aggregate.getId())).containsExactly(earlier);
    }

    @Test
    void failedAggregateDeletionLeavesTheJobLinkedForRetry() {
        Result assessment = new Result().assessmentType(AssessmentType.SEMI_AUTOMATIC).submission(aggregate.getSubmission());
        assessment.setExerciseId(aggregate.getExerciseId());
        resultRepository.save(assessment);
        BuildJob job = new BuildJob();
        job.setResult(aggregate);
        buildJobRepository.save(job);

        var failure = new DataIntegrityViolationException("deletion failed");
        assertThatThrownBy(() -> buildJobRepository.relinkJobsAndDeleteAggregate(aggregate.getId(), assessment, () -> {
            assertThat(buildJobRepository.countByResultId(assessment.getId())).isOne();
            throw failure;
        })).isSameAs(failure);

        assertThat(buildJobRepository.countByResultId(aggregate.getId())).isOne();
    }
}
