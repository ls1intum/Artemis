package de.tum.cit.aet.artemis.sandbox.service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevTree;
import org.eclipse.jgit.revwalk.RevWalk;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.TestCaseFeedback;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.repository.TestCaseFeedbackRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.localvc.service.BareGitRepositoryService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.build.BuildLogEntry;
import de.tum.cit.aet.artemis.programming.dto.GitRepositoryAccessDTO;
import de.tum.cit.aet.artemis.programming.exception.GitException;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingSubmissionRepository;
import de.tum.cit.aet.artemis.programming.service.BuildLogEntryService;
import de.tum.cit.aet.artemis.sandbox.config.SandboxEnabled;
import de.tum.cit.aet.artemis.sandbox.config.SandboxPolicySuggestionEnabled;
import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionBuild;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.BuildOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.TestOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.TooLargeFiles;
import de.tum.cit.aet.artemis.sandbox.util.AresViolationMessages;
import de.tum.cit.aet.artemis.sandbox.util.TestRepositoryCommitFiles;

/**
 * Reads what a policy suggestion is made from: the problem statement, the template, solution and tests repository, and the latest build result of the template
 * and of the solution, with the accesses Ares blocked in them.
 * <p>
 * The repositories are read from their bare repositories on the server, the template and the solution from the head commit of their branch. The build results
 * are the latest ones that exist; they can be older than the repositories, so the suggestion reports the commit and the date of each.
 */
@Conditional({ SandboxEnabled.class, SandboxPolicySuggestionEnabled.class })
@Lazy
@Service
public class SandboxPolicySuggestionInputService {

    private static final Logger log = LoggerFactory.getLogger(SandboxPolicySuggestionInputService.class);

    /** How often the latest build of a repository is read while its submission keeps being built again, see {@link #latestBuild}. */
    private static final int BUILD_READS = 3;

    private static final String GRADLE_BUILD_FILE = "build.gradle";

    private static final String MAVEN_BUILD_FILE = "pom.xml";

    /** The lines kept from the end of the log of a build that failed before the tests ran; the error that stopped a build stands at its end. */
    private static final int MAX_LOG_LINES = 60;

    private final BareGitRepositoryService bareGitRepositoryService;

    private final SandboxConfigurationService configurationService;

    private final ResultRepository resultRepository;

    private final ProgrammingSubmissionRepository programmingSubmissionRepository;

    private final TestCaseFeedbackRepository testCaseFeedbackRepository;

    private final BuildLogEntryService buildLogEntryService;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    public SandboxPolicySuggestionInputService(BareGitRepositoryService bareGitRepositoryService, SandboxConfigurationService configurationService,
            ResultRepository resultRepository, ProgrammingSubmissionRepository programmingSubmissionRepository, TestCaseFeedbackRepository testCaseFeedbackRepository,
            BuildLogEntryService buildLogEntryService, ProgrammingExerciseRepository programmingExerciseRepository) {
        this.bareGitRepositoryService = bareGitRepositoryService;
        this.configurationService = configurationService;
        this.resultRepository = resultRepository;
        this.programmingSubmissionRepository = programmingSubmissionRepository;
        this.testCaseFeedbackRepository = testCaseFeedbackRepository;
        this.buildLogEntryService = buildLogEntryService;
        this.programmingExerciseRepository = programmingExerciseRepository;
    }

    /**
     * Reads the end date of the course of the exercise anew, as stored now, e.g. for an automatic save long after the exercise was read. The course of an exam
     * exercise is the course of its exam.
     *
     * @param exercise the programming exercise
     * @return whether its course has ended, so that its repositories take no more changes; also if the exercise no longer exists
     */
    public boolean courseEnded(ProgrammingExercise exercise) {
        List<GitRepositoryAccessDTO> stored = programmingExerciseRepository.findAccessProjectionByProjectKey(exercise.getProjectKey());
        return stored.size() != 1 || ExerciseDateService.isCourseEnded(stored.getFirst().courseEndDate());
    }

    /**
     * Reads the exercise again, e.g. before a save of an application that waited, during which the end date of its course may have been moved.
     *
     * @param exercise the programming exercise as it was read before
     * @return the exercise as it is stored now, with its template and solution participation
     */
    public ProgrammingExercise current(ProgrammingExercise exercise) {
        return programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(exercise.getId());
    }

    /**
     * Reads the exercise for a suggestion.
     *
     * @param exercise              the programming exercise, with its template and solution participation
     * @param snapshot              the commit of the tests repository the suggestion is made for
     * @param buildsOfTheBaseCommit whether to read the latest builds of that commit, see {@link #latestBuild}, instead of the latest builds of the exercise
     * @return what was read
     */
    public PolicySuggestionInput collect(ProgrammingExercise exercise, SandboxPolicyService.Snapshot snapshot, boolean buildsOfTheBaseCommit) {
        String branch = configurationService.repositoryBranch(exercise);
        Map<String, String> testFiles = withBuildFiles(snapshot.buildFiles(), snapshot.javaSources());
        String testsCommit = buildsOfTheBaseCommit ? snapshot.policies().baseCommitHash() : null;
        List<BuildOutcome> builds = List.of(latestBuild(PolicySuggestionBuild.TEMPLATE, exercise.getTemplateParticipation(), testsCommit),
                latestBuild(PolicySuggestionBuild.SOLUTION, exercise.getSolutionParticipation(), testsCommit));
        RepositoryFiles template = filesOf(exercise.getVcsTemplateRepositoryUri(), branch, exercise);
        RepositoryFiles solution = filesOf(exercise.getVcsSolutionRepositoryUri(), branch, exercise);
        // A Java source of the tests repository that is too large makes the sandbox unsupported, so that no suggestion is made; only a build file can be left out.
        return new PolicySuggestionInput(exercise.getProblemStatement(), template.files(), solution.files(), testFiles,
                new TooLargeFiles(template.tooLarge(), solution.tooLarge(), snapshot.tooLargeBuildFiles()), builds);
    }

    /**
     * Tells whether the template and solution builds of a commit of the tests repository, which a change of the tests starts, have finished. A build that
     * started later, e.g. for a push to the template repository, does not hide them.
     *
     * @param exercise   the programming exercise, with its template and solution participation
     * @param commitHash the commit of the tests repository
     * @return whether both participations have a build result for it
     */
    public boolean buildsRanFor(ProgrammingExercise exercise, String commitHash) {
        return buildRanFor(exercise.getTemplateParticipation(), commitHash) && buildRanFor(exercise.getSolutionParticipation(), commitHash);
    }

    private boolean buildRanFor(@Nullable ProgrammingExerciseParticipation participation, String commitHash) {
        if (participation == null) {
            return false;
        }
        return programmingSubmissionRepository.existsResultForParticipationAndCommitHash(participation.getId(), commitHash);
    }

    /**
     * Tells whether the latest solution build of a commit of the tests repository ran tests without an access that Ares blocked, so that the policies of that
     * commit need no further suggestion. A later build of another commit, e.g. after a push to the solution repository, does not hide it.
     *
     * @param exercise   the programming exercise, with its solution participation
     * @param commitHash the commit of the tests repository
     * @return whether the latest solution build of that commit did not fail, ran tests and has no blocked access
     */
    public boolean solutionBlocksNothingAt(ProgrammingExercise exercise, String commitHash) {
        BuildOutcome solution = latestBuild(PolicySuggestionBuild.SOLUTION, exercise.getSolutionParticipation(), commitHash);
        return solution.available() && !solution.buildFailed() && Objects.equals(commitHash, solution.commitHash()) && !solution.tests().isEmpty()
                && solution.tests().stream().allMatch(test -> test.violations().isEmpty());
    }

    /**
     * @param exercise the programming exercise
     * @return the head commit of the tests repository; empty if the exercise has no tests repository, the repository has no commit or it cannot be read
     */
    public Optional<String> testsHeadCommit(ProgrammingExercise exercise) {
        LocalVCRepositoryUri repositoryUri = exercise.getVcsTestRepositoryUri();
        if (repositoryUri == null) {
            return Optional.empty();
        }
        String branch = configurationService.repositoryBranch(exercise);
        try (Repository repository = bareGitRepositoryService.getBareRepository(repositoryUri, branch, false)) {
            return Optional.ofNullable(repository.resolve(Constants.R_HEADS + branch)).map(ObjectId::name);
        }
        catch (IOException | GitException e) {
            log.warn("Could not read the head commit of the tests repository of exercise {}", exercise.getId(), e);
            return Optional.empty();
        }
    }

    /**
     * The files of the head commit of a repository.
     *
     * @param files    the Java sources and the build files, by their path
     * @param tooLarge the paths of the Java sources and build files that are not read because they are too large
     */
    private record RepositoryFiles(Map<String, String> files, Set<String> tooLarge) {

        private static final RepositoryFiles NONE = new RepositoryFiles(Map.of(), Set.of());
    }

    /**
     * @return the files of the head commit of a repository; none if the repository cannot be read, so that a suggestion can still be made from the rest
     */
    private RepositoryFiles filesOf(@Nullable LocalVCRepositoryUri repositoryUri, String branch, ProgrammingExercise exercise) {
        if (repositoryUri == null) {
            return RepositoryFiles.NONE;
        }
        try (Repository repository = bareGitRepositoryService.getBareRepository(repositoryUri, branch, false); RevWalk revWalk = new RevWalk(repository)) {
            ObjectId head = repository.resolve(Constants.R_HEADS + branch);
            if (head == null) {
                return RepositoryFiles.NONE;
            }
            RevTree tree = revWalk.parseCommit(head).getTree();
            TestRepositoryCommitFiles.JavaSources javaSources = TestRepositoryCommitFiles.readJavaSources(repository, tree);
            Set<String> tooLarge = new TreeSet<>(javaSources.oversized());
            tooLarge.addAll(TestRepositoryCommitFiles.tooLargeBuildFiles(repository, tree));
            return new RepositoryFiles(withBuildFiles(TestRepositoryCommitFiles.buildFiles(repository, tree), javaSources.read()), tooLarge);
        }
        catch (IOException | GitException e) {
            log.warn("Could not read the repository {} of exercise {} for a policy suggestion", repositoryUri, exercise.getId(), e);
            return RepositoryFiles.NONE;
        }
    }

    private static Map<String, String> withBuildFiles(BuildFiles buildFiles, Map<String, String> javaSources) {
        Map<String, String> files = new LinkedHashMap<>();
        if (buildFiles.gradleBuild() != null) {
            files.put(GRADLE_BUILD_FILE, buildFiles.gradleBuild());
        }
        if (buildFiles.mavenPom() != null) {
            files.put(MAVEN_BUILD_FILE, buildFiles.mavenPom());
        }
        files.putAll(javaSources);
        return files;
    }

    /**
     * Reads the latest build result of a repository: its test cases that ran, with the accesses Ares blocked, and the end of the build log if the build
     * failed before the tests ran. If the submission of the result is built again while it is read, it is read again, at most {@link #BUILD_READS} times; after that, there
     * is no build to read, since the status and the log of the submission may be those of the other build.
     *
     * @param testsCommit the commit of the tests repository whose builds count, which a change of the tests starts, so that a later build of another commit
     *                        does not hide them; null for the latest build of any commit
     */
    private BuildOutcome latestBuild(PolicySuggestionBuild build, @Nullable ProgrammingExerciseParticipation participation, @Nullable String testsCommit) {
        if (participation == null) {
            return BuildOutcome.none(build);
        }
        for (int read = 1; read <= BUILD_READS; read++) {
            Optional<Result> latest = testsCommit == null ? resultRepository.findFirstBySubmissionParticipationIdOrderByCompletionDateDesc(participation.getId())
                    : programmingSubmissionRepository.findLatestResultForParticipationAndCommitHash(participation.getId(), testsCommit);
            if (latest.isEmpty()) {
                return BuildOutcome.none(build);
            }
            Optional<BuildOutcome> outcome = outcomeOf(build, latest.get());
            if (outcome.isPresent()) {
                return outcome.get();
            }
        }
        log.info("The submission of the latest {} build of participation {} was built again during each read, so a policy suggestion reads none", build, participation.getId());
        return BuildOutcome.none(build);
    }

    /**
     * @return the outcome of the build that the result belongs to; empty if its submission has a newer result or a newer build is being graded, because the
     *         build status, which the submission keeps, may then be that of the newer build
     */
    private Optional<BuildOutcome> outcomeOf(PolicySuggestionBuild build, Result result) {
        Optional<ProgrammingSubmission> submission = programmingSubmissionRepository.findByResultId(result.getId());
        List<TestOutcome> tests = new ArrayList<>();
        for (TestCaseFeedback feedback : testCaseFeedbackRepository.findWithTestCaseAndMessageByResultId(result.getId())) {
            // A test case without a verdict did not run, e.g. one that a re-evaluation of the result added, so it shows neither a pass nor a blocked access.
            if (feedback.isPositive() == null) {
                continue;
            }
            String message = feedback.getMessageText();
            boolean passed = Boolean.TRUE.equals(feedback.isPositive());
            tests.add(new TestOutcome(feedback.getTestCase().getTestClass(), feedback.getTestCase().getTestName(), passed, message,
                    passed ? List.of() : AresViolationMessages.parse(message)));
        }
        tests.sort(Comparator.comparing((TestOutcome test) -> String.valueOf(test.testClass())).thenComparing(TestOutcome::testName));
        boolean submissionFailed = submission.map(ProgrammingSubmission::isBuildFailed).orElse(false);
        // Grading marks the submission before it saves the new result, so a failed status next to a result with test cases is that of a newer build.
        if (submissionFailed && !tests.isEmpty()) {
            return Optional.empty();
        }
        // The log of this very result, never that of a newer build of the submission; a stored log also tells a failure that the submission no longer shows.
        String logTail = tests.isEmpty() ? submission.map(failed -> logTail(failed, result.getId())).orElse(null) : null;
        boolean buildFailed = tests.isEmpty() && (submissionFailed || logTail != null);
        // Checked after the status and the log were read, so that a build that changed them before has a newer result by now.
        if (submission.isPresent() && hasNewerResult(submission.get(), result)) {
            return Optional.empty();
        }
        return Optional.of(new BuildOutcome(build, submission.map(ProgrammingSubmission::getCommitHash).orElse(null), result.getCompletionDate(), true, buildFailed,
                List.copyOf(tests), logTail));
    }

    /**
     * Whether the submission has a result that completed after the given one, or at the same time with a higher id: the order in which the latest build is
     * selected, see {@link ProgrammingSubmissionRepository#findResultsForParticipationAndCommitHash}. Results may get their ids in another order than they
     * complete, so an order by id alone would reject the selected result on every read.
     */
    private boolean hasNewerResult(ProgrammingSubmission submission, Result result) {
        Comparator<Result> completion = Comparator.comparing(Result::getCompletionDate).thenComparing(Result::getId);
        return result.getCompletionDate() != null && programmingSubmissionRepository.findCompletedResultsOfSubmission(submission.getId()).stream()
                .anyMatch(other -> !other.getId().equals(result.getId()) && completion.compare(other, result) > 0);
    }

    private @Nullable String logTail(ProgrammingSubmission submission, long resultId) {
        try {
            List<BuildLogEntry> entries = buildLogEntryService.getBuildLogs(submission, resultId);
            if (entries.isEmpty()) {
                return null;
            }
            return entries.subList(Math.max(0, entries.size() - MAX_LOG_LINES), entries.size()).stream().map(BuildLogEntry::getLog).collect(Collectors.joining("\n"));
        }
        catch (RuntimeException e) {
            // A build log that is gone or cannot be read is no reason to give up: the test results say more about blocked accesses anyway.
            log.warn("Could not read the build log of submission {} for a policy suggestion", submission.getId(), e);
            return null;
        }
    }
}
