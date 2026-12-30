package de.tum.cit.aet.artemis.sandbox.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.TestCaseFeedback;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.repository.TestCaseFeedbackRepository;
import de.tum.cit.aet.artemis.localvc.service.BareGitRepositoryService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.build.BuildLogLine;
import de.tum.cit.aet.artemis.programming.exception.GitException;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingSubmissionRepository;
import de.tum.cit.aet.artemis.programming.service.BuildLogEntryService;
import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionBuild;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.BuildOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.TooLargeFiles;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxStatus;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;

/**
 * Tests what {@link SandboxPolicySuggestionInputService} reads if a part of the exercise is missing or cannot be read: a suggestion is then made from the rest,
 * so none of these cases may fail. The integration test of the resource covers an exercise that has everything.
 */
class SandboxPolicySuggestionInputServiceTest {

    private static final String BRANCH = "main";

    private static final long PARTICIPATION_ID = 5;

    private static final long SUBMISSION_ID = 41;

    private static final long RESULT_ID = 7;

    @TempDir
    Path tempDir;

    private BareGitRepositoryService bareGitRepositoryService;

    private ResultRepository resultRepository;

    private ProgrammingSubmissionRepository programmingSubmissionRepository;

    private BuildLogEntryService buildLogEntryService;

    private TestCaseFeedbackRepository testCaseFeedbackRepository;

    private SandboxPolicySuggestionInputService service;

    private ProgrammingExercise exercise;

    @BeforeEach
    void setUp() {
        bareGitRepositoryService = mock(BareGitRepositoryService.class);
        resultRepository = mock(ResultRepository.class);
        programmingSubmissionRepository = mock(ProgrammingSubmissionRepository.class);
        buildLogEntryService = mock(BuildLogEntryService.class);
        testCaseFeedbackRepository = mock(TestCaseFeedbackRepository.class);
        SandboxConfigurationService configurationService = mock(SandboxConfigurationService.class);
        when(configurationService.repositoryBranch(any())).thenReturn(BRANCH);
        service = new SandboxPolicySuggestionInputService(bareGitRepositoryService, configurationService, resultRepository, programmingSubmissionRepository,
                testCaseFeedbackRepository, buildLogEntryService, mock(ProgrammingExerciseRepository.class));
        exercise = mock(ProgrammingExercise.class);
        when(exercise.getProblemStatement()).thenReturn("Sort the numbers.");
    }

    private static SandboxPolicyService.Snapshot snapshot(BuildFiles buildFiles) {
        return new SandboxPolicyService.Snapshot(SandboxStatus.CONFIGURED, null, null, Map.of("test/SortingTest.java", "class SortingTest {}"), buildFiles, Set.of(), Set.of());
    }

    /** @return a bare repository without a commit, as a repository is right after its creation */
    private Repository emptyRepository() throws Exception {
        Path directory = tempDir.resolve("empty.git");
        Git.init().setBare(true).setDirectory(directory.toFile()).setInitialBranch(BRANCH).call().close();
        return new Repository(new FileRepositoryBuilder().setGitDir(directory.toFile()).setBare().setup(), directory, mock(LocalVCRepositoryUri.class));
    }

    private void theSolutionHasAFailedBuild() {
        SolutionProgrammingExerciseParticipation participation = mock(SolutionProgrammingExerciseParticipation.class);
        when(participation.getId()).thenReturn(PARTICIPATION_ID);
        when(exercise.getSolutionParticipation()).thenReturn(participation);
        Result result = new Result();
        result.setId(RESULT_ID);
        result.setCompletionDate(ZonedDateTime.now());
        when(resultRepository.findFirstBySubmissionParticipationIdOrderByCompletionDateDesc(PARTICIPATION_ID)).thenReturn(Optional.of(result));
        ProgrammingSubmission submission = new ProgrammingSubmission();
        submission.setId(SUBMISSION_ID);
        submission.setBuildFailed(true);
        submission.setCommitHash("c".repeat(40));
        when(programmingSubmissionRepository.findByResultId(RESULT_ID)).thenReturn(Optional.of(submission));
    }

    @Test
    void readsNothingOfARepositoryThatTheExerciseLacksOrThatCannotBeRead() {
        LocalVCRepositoryUri solutionUri = mock(LocalVCRepositoryUri.class);
        when(exercise.getVcsTemplateRepositoryUri()).thenReturn(null);
        when(exercise.getVcsSolutionRepositoryUri()).thenReturn(solutionUri);
        when(bareGitRepositoryService.getBareRepository(eq(solutionUri), anyString(), anyBoolean())).thenThrow(new GitException("The repository is gone"));

        PolicySuggestionInput input = service.collect(exercise, snapshot(new BuildFiles(null, "<project/>")), false);

        assertThat(input.problemStatement()).isEqualTo("Sort the numbers.");
        assertThat(input.templateFiles()).isEmpty();
        assertThat(input.solutionFiles()).isEmpty();
        // The tests repository comes from the commit the suggestion is made for, with the build file of its build tool first.
        assertThat(input.testFiles().keySet()).containsExactly("pom.xml", "test/SortingTest.java");
        // Without a participation, there is no build to read.
        assertThat(input.builds()).containsExactly(BuildOutcome.none(PolicySuggestionBuild.TEMPLATE), BuildOutcome.none(PolicySuggestionBuild.SOLUTION));
    }

    @Test
    void readsNothingOfARepositoryWithoutACommit() throws Exception {
        LocalVCRepositoryUri solutionUri = mock(LocalVCRepositoryUri.class);
        when(exercise.getVcsSolutionRepositoryUri()).thenReturn(solutionUri);
        when(bareGitRepositoryService.getBareRepository(eq(solutionUri), anyString(), anyBoolean())).thenReturn(emptyRepository());

        PolicySuggestionInput input = service.collect(exercise, snapshot(new BuildFiles("plugins { id 'java' }", null)), false);

        assertThat(input.solutionFiles()).isEmpty();
        assertThat(input.testFiles().keySet()).containsExactly("build.gradle", "test/SortingTest.java");
    }

    @Test
    void theTestsRepositoryHasNoHeadCommitIfItIsMissingEmptyOrUnreadable() throws Exception {
        assertThat(service.testsHeadCommit(exercise)).isEmpty();

        LocalVCRepositoryUri testsUri = mock(LocalVCRepositoryUri.class);
        when(exercise.getVcsTestRepositoryUri()).thenReturn(testsUri);
        when(bareGitRepositoryService.getBareRepository(eq(testsUri), anyString(), anyBoolean())).thenReturn(emptyRepository());
        assertThat(service.testsHeadCommit(exercise)).isEmpty();

        when(bareGitRepositoryService.getBareRepository(eq(testsUri), anyString(), anyBoolean())).thenThrow(new GitException("The repository is gone"));
        assertThat(service.testsHeadCommit(exercise)).isEmpty();
    }

    @Test
    void aSuggestionForTheBuildsOfItsCommitReadsTheLatestBuildOfThatCommitNotALaterOneOfAnother() {
        // The latest build of the solution is one of another commit, e.g. of an older commit built again.
        theSolutionHasAFailedBuild();
        String baseCommit = "d".repeat(40);
        Result ofTheBaseCommit = new Result();
        ofTheBaseCommit.setId(RESULT_ID + 1);
        ofTheBaseCommit.setCompletionDate(ZonedDateTime.now().minusMinutes(5));
        when(programmingSubmissionRepository.findLatestResultForParticipationAndCommitHash(PARTICIPATION_ID, baseCommit)).thenReturn(Optional.of(ofTheBaseCommit));
        ProgrammingSubmission submission = new ProgrammingSubmission();
        submission.setId(SUBMISSION_ID + 1);
        submission.setCommitHash(baseCommit);
        when(programmingSubmissionRepository.findByResultId(RESULT_ID + 1)).thenReturn(Optional.of(submission));
        SandboxPolicyService.Snapshot snapshot = new SandboxPolicyService.Snapshot(SandboxStatus.CONFIGURED,
                new SandboxPoliciesDTO(baseCommit, null, "2.2.1", false, List.of(), null), null, Map.of(), new BuildFiles(null, null), Set.of(), Set.of());

        BuildOutcome pinned = service.collect(exercise, snapshot, true).builds().getLast();
        BuildOutcome latest = service.collect(exercise, snapshot, false).builds().getLast();

        assertThat(pinned.commitHash()).isEqualTo(baseCommit);
        assertThat(pinned.buildFailed()).isFalse();
        assertThat(latest.commitHash()).isEqualTo("c".repeat(40));
        // Without a finished build of the commit, there is none to read.
        when(programmingSubmissionRepository.findLatestResultForParticipationAndCommitHash(PARTICIPATION_ID, baseCommit)).thenReturn(Optional.empty());
        assertThat(service.collect(exercise, snapshot, true).builds().getLast()).isEqualTo(BuildOutcome.none(PolicySuggestionBuild.SOLUTION));
    }

    @Test
    void aCleanSolutionBuildOfACommitIsNotHiddenByALaterBuildOfAnotherCommit() {
        // The latest build of the solution is a failed one of another commit, e.g. after a push to the solution repository.
        theSolutionHasAFailedBuild();
        String savedCommit = "d".repeat(40);
        Result ofTheSavedCommit = new Result();
        ofTheSavedCommit.setId(RESULT_ID + 1);
        ofTheSavedCommit.setCompletionDate(ZonedDateTime.now().minusMinutes(5));
        when(programmingSubmissionRepository.findLatestResultForParticipationAndCommitHash(PARTICIPATION_ID, savedCommit)).thenReturn(Optional.of(ofTheSavedCommit));
        ProgrammingSubmission submission = new ProgrammingSubmission();
        submission.setId(SUBMISSION_ID + 1);
        submission.setCommitHash(savedCommit);
        when(programmingSubmissionRepository.findByResultId(RESULT_ID + 1)).thenReturn(Optional.of(submission));
        ProgrammingExerciseTestCase testCase = new ProgrammingExerciseTestCase();
        testCase.setTestClass("SortingTest");
        testCase.setTestName("sortsNumbers");
        TestCaseFeedback passed = new TestCaseFeedback();
        passed.setTestCase(testCase);
        passed.setPositive(true);
        when(testCaseFeedbackRepository.findWithTestCaseAndMessageByResultId(RESULT_ID + 1)).thenReturn(List.of(passed));

        assertThat(service.solutionBlocksNothingAt(exercise, savedCommit)).isTrue();
        // A test case without a verdict did not run, e.g. one that a re-evaluation added, so a result of only such test cases ran no tests.
        TestCaseFeedback notRun = new TestCaseFeedback();
        notRun.setTestCase(testCase);
        when(testCaseFeedbackRepository.findWithTestCaseAndMessageByResultId(RESULT_ID + 1)).thenReturn(List.of(notRun));
        assertThat(service.solutionBlocksNothingAt(exercise, savedCommit)).isFalse();
        // An executed test that failed its assertions still ran.
        TestCaseFeedback failedAssertion = new TestCaseFeedback();
        failedAssertion.setTestCase(testCase);
        failedAssertion.setPositive(false);
        when(testCaseFeedbackRepository.findWithTestCaseAndMessageByResultId(RESULT_ID + 1)).thenReturn(List.of(notRun, failedAssertion));
        assertThat(service.solutionBlocksNothingAt(exercise, savedCommit)).isTrue();
        // The commit of the failed build still needs a suggestion.
        Optional<Result> failed = resultRepository.findFirstBySubmissionParticipationIdOrderByCompletionDateDesc(PARTICIPATION_ID);
        when(programmingSubmissionRepository.findLatestResultForParticipationAndCommitHash(PARTICIPATION_ID, "c".repeat(40))).thenReturn(failed);
        assertThat(service.solutionBlocksNothingAt(exercise, "c".repeat(40))).isFalse();
    }

    @Test
    void waitsUntilTheResultsOfBothBuildsAreCompleted() {
        String commit = "c".repeat(40);
        long templateId = PARTICIPATION_ID + 1;
        TemplateProgrammingExerciseParticipation template = mock(TemplateProgrammingExerciseParticipation.class);
        when(template.getId()).thenReturn(templateId);
        when(exercise.getTemplateParticipation()).thenReturn(template);
        SolutionProgrammingExerciseParticipation solution = mock(SolutionProgrammingExerciseParticipation.class);
        when(solution.getId()).thenReturn(PARTICIPATION_ID);
        when(exercise.getSolutionParticipation()).thenReturn(solution);
        Result completed = new Result();
        completed.setCompletionDate(ZonedDateTime.now());
        when(programmingSubmissionRepository.findLatestResultForParticipationAndCommitHash(PARTICIPATION_ID, commit)).thenReturn(Optional.of(completed));
        // The template build has a result, but some of its containers still run, so the result has no completion date yet.
        when(programmingSubmissionRepository.existsResultForParticipationAndCommitHash(templateId, commit)).thenReturn(true);
        when(programmingSubmissionRepository.findLatestResultForParticipationAndCommitHash(templateId, commit)).thenReturn(Optional.empty());

        assertThat(service.buildsRanFor(exercise, commit)).isFalse();

        when(programmingSubmissionRepository.findLatestResultForParticipationAndCommitHash(templateId, commit)).thenReturn(Optional.of(completed));
        assertThat(service.buildsRanFor(exercise, commit)).isTrue();
    }

    @Test
    void namesTheFilesThatAreTooLargeToRead() throws Exception {
        Path directory = tempDir.resolve("solution");
        try (Git git = Git.init().setDirectory(directory.toFile()).setInitialBranch(BRANCH).call()) {
            FileUtils.writeStringToFile(directory.resolve("src/Small.java").toFile(), "class Small {}", StandardCharsets.UTF_8);
            // Above the limit of a source, which is 1 MiB.
            String filler = "x".repeat(1024 * 1024);
            FileUtils.writeStringToFile(directory.resolve("src/Large.java").toFile(), "/*" + filler + "*/ class Large {}", StandardCharsets.UTF_8);
            FileUtils.writeStringToFile(directory.resolve("pom.xml").toFile(), "<!--" + filler + "--><project/>", StandardCharsets.UTF_8);
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Add the solution").setAuthor("Instructor", "instructor@example.org").call();
        }
        LocalVCRepositoryUri solutionUri = mock(LocalVCRepositoryUri.class);
        when(exercise.getVcsSolutionRepositoryUri()).thenReturn(solutionUri);
        Path gitDirectory = directory.resolve(".git");
        when(bareGitRepositoryService.getBareRepository(eq(solutionUri), anyString(), anyBoolean()))
                .thenReturn(new Repository(new FileRepositoryBuilder().setGitDir(gitDirectory.toFile()).setup(), gitDirectory, solutionUri));
        SandboxPolicyService.Snapshot snapshot = new SandboxPolicyService.Snapshot(SandboxStatus.CONFIGURED, null, null, Map.of(), new BuildFiles(null, null),
                Set.of("build.gradle"), Set.of());

        PolicySuggestionInput input = service.collect(exercise, snapshot, false);

        assertThat(input.solutionFiles().keySet()).containsExactly("src/Small.java");
        assertThat(input.tooLarge()).isEqualTo(new TooLargeFiles(Set.of(), Set.of("pom.xml", "src/Large.java"), Set.of("build.gradle")));
    }

    @Test
    void readsTheBuildAgainIfItsSubmissionWasBuiltAgainMeanwhile() {
        theSolutionHasAFailedBuild();
        // The first read races a rebuild of the submission, whose status and log the submission then keeps.
        when(programmingSubmissionRepository.existsNewerResultForSubmission(SUBMISSION_ID, RESULT_ID)).thenReturn(true, false);

        BuildOutcome solution = service.collect(exercise, snapshot(new BuildFiles(null, null)), false).builds().getLast();

        assertThat(solution.available()).isTrue();
        verify(programmingSubmissionRepository, times(2)).findByResultId(RESULT_ID);
        // A submission that keeps being built again leaves no build whose status and log belong together.
        when(programmingSubmissionRepository.existsNewerResultForSubmission(SUBMISSION_ID, RESULT_ID)).thenReturn(true);
        assertThat(service.collect(exercise, snapshot(new BuildFiles(null, null)), false).builds().getLast()).isEqualTo(BuildOutcome.none(PolicySuggestionBuild.SOLUTION));
    }

    @Test
    void aFailedStatusOfANewerBuildIsNotTakenForTheResultThatRanTests() {
        // Grading marks the submission as failed before it saves the result of the new build, so the latest result still ran its tests.
        theSolutionHasAFailedBuild();
        ProgrammingExerciseTestCase testCase = new ProgrammingExerciseTestCase();
        testCase.setTestClass("SortingTest");
        testCase.setTestName("sortsNumbers");
        TestCaseFeedback passed = new TestCaseFeedback();
        passed.setTestCase(testCase);
        passed.setPositive(true);
        when(testCaseFeedbackRepository.findWithTestCaseAndMessageByResultId(RESULT_ID)).thenReturn(List.of(passed));

        assertThat(service.collect(exercise, snapshot(new BuildFiles(null, null)), false).builds().getLast()).isEqualTo(BuildOutcome.none(PolicySuggestionBuild.SOLUTION));
        // Each of the three reads finds the same mix.
        verify(programmingSubmissionRepository, times(3)).findByResultId(RESULT_ID);
        verify(buildLogEntryService, never()).getBuildLogs(any(), anyLong());
    }

    @Test
    void aFailedResultKeepsItsLogAndFailureWhenTheSubmissionWasMarkedForANewerBuild() {
        // Grading marks the submission as not failed before it saves the result of the new build; the log stored for the result still tells the failure.
        theSolutionHasAFailedBuild();
        ProgrammingSubmission submission = programmingSubmissionRepository.findByResultId(RESULT_ID).orElseThrow();
        submission.setBuildFailed(false);
        when(buildLogEntryService.getBuildLogs(submission, RESULT_ID)).thenReturn(List.of(new BuildLogLine(ZonedDateTime.now(), "error: cannot find symbol")));

        BuildOutcome solution = service.collect(exercise, snapshot(new BuildFiles(null, null)), false).builds().getLast();

        assertThat(solution.buildFailed()).isTrue();
        assertThat(solution.logTail()).isEqualTo("error: cannot find symbol");
    }

    @Test
    void aFailedBuildKeepsTheEndOfItsLog() {
        theSolutionHasAFailedBuild();
        List<BuildLogLine> log = IntStream.rangeClosed(1, 100).mapToObj(line -> new BuildLogLine(ZonedDateTime.now(), "line " + line)).toList();
        when(buildLogEntryService.getBuildLogs(any(), eq(RESULT_ID))).thenReturn(log);

        BuildOutcome solution = service.collect(exercise, snapshot(new BuildFiles(null, null)), false).builds().getLast();

        assertThat(solution.available()).isTrue();
        assertThat(solution.buildFailed()).isTrue();
        assertThat(solution.commitHash()).isEqualTo("c".repeat(40));
        assertThat(solution.tests()).isEmpty();
        // The error that stopped a build stands at the end of its log.
        assertThat(solution.logTail()).startsWith("line 41\nline 42\n").endsWith("\nline 100").hasLineCount(60);
    }

    @Test
    void aFailedBuildWithoutAReadableLogIsStillReportedAsFailed() {
        theSolutionHasAFailedBuild();
        when(buildLogEntryService.getBuildLogs(any(), eq(RESULT_ID))).thenReturn(List.of());

        BuildOutcome withoutLog = service.collect(exercise, snapshot(new BuildFiles(null, null)), false).builds().getLast();

        assertThat(withoutLog.buildFailed()).isTrue();
        assertThat(withoutLog.logTail()).isNull();

        when(buildLogEntryService.getBuildLogs(any(), eq(RESULT_ID))).thenThrow(new IllegalStateException("The build log is gone"));

        BuildOutcome withUnreadableLog = service.collect(exercise, snapshot(new BuildFiles(null, null)), false).builds().getLast();

        assertThat(withUnreadableLog.buildFailed()).isTrue();
        assertThat(withUnreadableLog.logTail()).isNull();
    }
}
