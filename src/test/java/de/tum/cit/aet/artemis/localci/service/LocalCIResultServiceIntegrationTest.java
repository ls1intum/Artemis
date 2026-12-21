package de.tum.cit.aet.artemis.localci.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.buildagent.dto.BuildResult;
import de.tum.cit.aet.artemis.buildagent.dto.LocalCIJobDTO;
import de.tum.cit.aet.artemis.buildagent.dto.LocalCITestJobDTO;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.localci.exception.LocalCIException;
import de.tum.cit.aet.artemis.programming.AbstractProgrammingIntegrationLocalCILocalVCTestBase;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.service.ProgrammingSubmissionService;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;

class LocalCIResultServiceIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTestBase {

    private static final String TEST_PREFIX = "localciresultservice";

    @Autowired
    private ProgrammingSubmissionService submissionService;

    @Override
    protected String getTestPrefix() {
        return TEST_PREFIX;
    }

    @Test
    void testThrowsExceptionWhenResultIsNotLocalCIBuildResult() {
        var wrongBuildResult = ProgrammingExerciseFactory.generateTestResultDTO("some-name", "some-repository", ZonedDateTime.now().minusSeconds(10),
                programmingExercise.getProgrammingLanguage(), false, List.of(), List.of(), null, null, null);
        assertThatExceptionOfType(LocalCIException.class).isThrownBy(() -> localCIResultService.convertBuildResult(wrongBuildResult))
                .withMessage("The request body is not of type LocalCIBuildResult");
    }

    @Test
    void lateSolutionResultKeepsItsGradeWithoutPublishingSupersededTestsOrTriggeringTheirTemplate() {
        long exerciseId = programmingExercise.getId();
        var earlier = submissionService.createSolutionParticipationSubmissionWithTypeTest(exerciseId, "tests-a");
        var later = submissionService.createSolutionParticipationSubmissionWithTypeTest(exerciseId, "tests-b");

        var current = programmingExerciseGradingService.processNewProgrammingExerciseResult(solutionParticipation, solutionBuild("tests-b", "replacement"));
        assertThat(current.getSubmission().getId()).isEqualTo(later.getId());
        var late = programmingExerciseGradingService.processNewProgrammingExerciseResult(solutionParticipation, solutionBuild("tests-a", "retired"));
        assertThat(late.getSubmission().getId()).isEqualTo(earlier.getId());
        assertThat(resultRepository.existsById(late.getId())).isTrue();
        assertThat(testCaseRepository.findByExerciseId(exerciseId)).filteredOn(ProgrammingExerciseTestCase::isActive).extracting(ProgrammingExerciseTestCase::getTestName)
                .containsExactly("replacement");

        programmingTriggerService.triggerTemplateBuildAndNotifyUser(exerciseId, "tests-a", SubmissionType.TEST);
        assertThat(programmingSubmissionRepository.existsByParticipationIdAndCommitHash(templateParticipation.getId(), "tests-a")).isFalse();
    }

    @Test
    void onlyADifferentRecordedTestsRevisionSupersedesABuild() {
        long exerciseId = programmingExercise.getId();
        submissionService.createSolutionParticipationSubmissionWithTypeTest(exerciseId, "tests-a");
        submissionService.createSolutionParticipationSubmissionWithTypeTest(exerciseId, "tests-b");
        var solutionEdit = new ProgrammingSubmission();
        solutionEdit.setParticipation(solutionParticipation);
        solutionEdit.setType(SubmissionType.INSTRUCTOR);
        solutionEdit.setCommitHash("solution-only");
        solutionEdit.setSubmissionDate(ZonedDateTime.now().plusSeconds(1));
        programmingSubmissionRepository.saveAndFlush(solutionEdit);

        assertThat(programmingSubmissionRepository.isSupersededTestCommit(exerciseId, "tests-b")).isFalse();
        assertThat(programmingSubmissionRepository.isSupersededTestCommit(exerciseId, "untracked")).isFalse();
        assertThat(programmingSubmissionRepository.isSupersededTestCommit(exerciseId, null)).isFalse();

        // Returning to a previous tests commit makes it current again.
        submissionService.createSolutionParticipationSubmissionWithTypeTest(exerciseId, "tests-a");
        assertThat(programmingSubmissionRepository.isSupersededTestCommit(exerciseId, "tests-a")).isFalse();
        assertThat(programmingSubmissionRepository.isSupersededTestCommit(exerciseId, "tests-b")).isTrue();
    }

    private BuildResult solutionBuild(String testsHash, String testName) {
        var job = new LocalCIJobDTO(List.of(), List.of(new LocalCITestJobDTO(testName, List.of())));
        return new BuildResult(defaultBranch, "solution", testsHash, true, ZonedDateTime.now(), List.of(job), List.of(), List.of(), false, 0);
    }
}
