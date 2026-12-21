package de.tum.cit.aet.artemis.sandbox.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.Status;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.PushResult;
import org.eclipse.jgit.transport.RefLeaseSpec;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.RemoteRefUpdate;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.util.FS;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.yaml.snakeyaml.Yaml;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorAlertException;
import de.tum.cit.aet.artemis.core.service.ResourceLoaderService;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.localci.repository.BuildJobRepository;
import de.tum.cit.aet.artemis.localci.service.DistributedDataAccessService;
import de.tum.cit.aet.artemis.localci.service.ProgrammingExerciseFeedbackCreationService;
import de.tum.cit.aet.artemis.localvc.service.BareGitRepositoryService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCPushProcessingService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;
import de.tum.cit.aet.artemis.programming.exception.VersionControlException;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingSubmissionTestRepository;
import de.tum.cit.aet.artemis.sandbox.domain.CompatibilityVerdict;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileProblem;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxStatus;
import de.tum.cit.aet.artemis.sandbox.domain.UnsupportedReasonType;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxConfigurationDTO;
import de.tum.cit.aet.artemis.sandbox.util.SecurityPolicySchema;
import de.tum.cit.aet.artemis.sandbox.util.SecurityPolicyTestAnnotations;
import de.tum.cit.aet.artemis.sandbox.util.SecurityPolicyYaml;
import de.tum.cit.aet.artemis.sandbox.util.TestRepositoryCommitFiles;
import de.tum.cit.aet.artemis.sandbox.util.TestRepositoryFiles;

/**
 * Tests {@link SandboxActivationService} against real git repositories: a bare repository stands in for the LocalVC tests repository, laid out like the
 * one of the Java Gradle template. Only the lookups of {@link GitService} and {@link BareGitRepositoryService} are replaced, so checkouts, commits and pushes
 * run for real and the assertions see exactly what an instructor would find in the repository.
 */
class SandboxActivationServiceTest {

    private static final long SOLUTION_PARTICIPATION_ID = 5L;

    private static final Path MAIN_RESOURCES = Path.of("src", "main", "resources");

    private static final String PACKAGE_NAME = "de.example";

    private static final String CUSTOM_POLICY = """
            thisPolicyFileCompliesToThePolicyVersion: 1
            regardingTheSupervisedCode:
              theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ
              theSupervisedCodeUsesTheFollowingPackage: "de.example"
              theFollowingClassesAreTestClasses:
                - "de.example.SortingTest"
              theFollowingResourceAccessesArePermitted:
                regardingFileSystemInteractions: [ ]
                regardingNetworkConnections: [ ]
                regardingCommandExecutions: [ ]
                regardingThreadCreations:
                  - createTheFollowingNumberOfThreads: 1
                    ofThisClass: "java.util.concurrent.ThreadLocalRandom"
                regardingPackageImports: [ ]
                regardingTimeouts: [ ]
            """;

    /** A valid policy except for a test-behaviour category that no listed Ares release accepts yet (Ares #303). */
    private static final String BEHAVIOR_POLICY = CUSTOM_POLICY + """
              theFollowingTestBehaviorIsConfigured:
                regardingStrictTimeouts:
                  theTimeoutIs: 2
            """;

    private static final String UNKNOWN_BEHAVIOR_FIELD = "regardingTheSupervisedCode.theFollowingTestBehaviorIsConfigured.regardingStrictTimeouts";

    /** Valid YAML that Ares 2.2.1 refuses, because the required fields are missing. */
    private static final String PARTIAL_POLICY = "regardingTheSupervisedCode:\n  theFollowingClassesAreTestClasses:\n    - \"de.example.SortingTest\"\n";

    private static final String TEST_CLASS = """
            package de.example;

            import org.junit.jupiter.api.Test;

            // The fully qualified name is required, because the exercise itself contains a class named Policy
            @de.tum.cit.ase.ares.api.jupiter.Public
            @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
            class SortingTest {

                @Test
                void sorts() {
                }
            }
            """;

    @TempDir
    private Path root;

    private Path remote;

    private final AtomicInteger directoryCounter = new AtomicInteger();

    /** Simulates someone else, e.g. the online editor, pushing to the tests repository while a change is being prepared. */
    private boolean pushConcurrentlyAfterCheckout;

    /** Runs once after the next checkout, e.g. another instructor's change that is pushed while this checkout is being prepared. */
    private Runnable afterNextCheckout;

    private GitService gitService;

    private BareGitRepositoryService bareGitRepositoryService;

    private TempFileUtilService tempFileUtilService;

    private ResourceLoaderService resourceLoaderService;

    private LocalVCPushProcessingService localVCPushProcessingService;

    private ProgrammingSubmissionTestRepository programmingSubmissionRepository;

    private BuildJobRepository buildJobRepository;

    /** The commits whose processing queued the builds; see {@link #processingSchedulesTheBuilds()}. */
    private final Set<String> scheduledCommits = ConcurrentHashMap.newKeySet();

    /** The commits whose build job LocalCI saved as QUEUED but never added to the queue. */
    private final Set<String> savedButNotQueuedCommits = ConcurrentHashMap.newKeySet();

    /** The build queue of LocalCI; empty for an instance without LocalCI, e.g. with Jenkins. */
    private Optional<DistributedDataAccessService> distributedDataAccess = Optional.empty();

    private LocalDataProviderService distributedDataProvider;

    private SandboxConfigurationService configurationService;

    private SandboxActivationService activationService;

    private final User user = new User();

    @BeforeEach
    void setUp() throws Exception {
        remote = root.resolve("remote.git");
        initRemote(true);

        gitService = mock(GitService.class);
        when(gitService.getOrCheckoutRepositoryOnBranch(any(LocalVCRepositoryUri.class), any(Path.class), anyString())).thenAnswer(call -> {
            Path localPath = call.getArgument(1, Path.class);
            Git.cloneRepository().setURI(remote.toUri().toString()).setDirectory(localPath.toFile()).setBranch(call.getArgument(2, String.class)).call().close();
            if (pushConcurrentlyAfterCheckout) {
                pushUnrelatedCommit();
            }
            Runnable hook = afterNextCheckout;
            afterNextCheckout = null;
            if (hook != null) {
                hook.run();
            }
            return new Repository(new FileRepositoryBuilder().setGitDir(localPath.resolve(".git").toFile()).setWorkTree(localPath.toFile()).setup(), localPath,
                    mock(LocalVCRepositoryUri.class));
        });
        doAnswer(call -> {
            try (Git git = new Git(call.getArgument(0, Repository.class))) {
                Status status = git.status().call();
                git.add().setUpdate(true).addFilepattern(".").call();
                git.add().addFilepattern(".").call();
                return !status.isClean();
            }
        }).when(gitService).stageAllChanges(any(Repository.class));
        when(gitService.getLocalHeadHash(any(Repository.class))).thenAnswer(call -> call.getArgument(0, Repository.class).resolve("HEAD").name());
        when(gitService.commitStagedChanges(any(Repository.class), anyString(), any())).thenAnswer(call -> {
            try (Git git = new Git(call.getArgument(0, Repository.class))) {
                return GitService.commit(git).setMessage(call.getArgument(1, String.class)).setAuthor("Instructor", "instructor@example.org").call().getName();
            }
        });
        doAnswer(call -> {
            String remoteRef = "refs/heads/" + call.getArgument(2, String.class);
            try (Git git = new Git(call.getArgument(0, Repository.class))) {
                for (PushResult result : git.push().setRefSpecs(new RefSpec(call.getArgument(1, String.class) + ":" + remoteRef))
                        .setRefLeaseSpecs(new RefLeaseSpec(remoteRef, call.getArgument(3, String.class))).call()) {
                    for (RemoteRefUpdate update : result.getRemoteUpdates()) {
                        if (update.getStatus() != RemoteRefUpdate.Status.OK && update.getStatus() != RemoteRefUpdate.Status.UP_TO_DATE) {
                            throw new TransportException("Push rejected: " + update.getStatus());
                        }
                    }
                }
            }
            return null;
        }).when(gitService).pushCommitWithLease(any(Repository.class), anyString(), anyString(), anyString());

        bareGitRepositoryService = mock(BareGitRepositoryService.class);
        when(bareGitRepositoryService.getBareRepository(any(LocalVCRepositoryUri.class), anyString(), anyBoolean()))
                .thenAnswer(_ -> new Repository(new FileRepositoryBuilder().setGitDir(remote.toFile()).setBare().setup(), remote, mock(LocalVCRepositoryUri.class)));
        when(bareGitRepositoryService.getMaxRepositorySizeBytes(any(Repository.class))).thenReturn(Long.MAX_VALUE);

        tempFileUtilService = mock(TempFileUtilService.class);
        when(tempFileUtilService.createTempDirectory(anyString())).thenAnswer(call -> newDirectory(call.getArgument(0, String.class)));

        resourceLoaderService = mock(ResourceLoaderService.class);
        when(resourceLoaderService.getResource(any(Path.class))).thenAnswer(call -> new FileSystemResource(MAIN_RESOURCES.resolve(call.getArgument(0, Path.class))));
        localVCPushProcessingService = mock(LocalVCPushProcessingService.class);
        programmingSubmissionRepository = mock(ProgrammingSubmissionTestRepository.class);
        buildJobRepository = mock(BuildJobRepository.class);
        // The builds of a commit count as scheduled once a processing of it returned, which queues the build of the solution.
        scheduledCommits.clear();
        savedButNotQueuedCommits.clear();
        distributedDataAccess = Optional.empty();
        // A scheduled commit has a build job that an agent took; a commit that was saved but not queued has a QUEUED one.
        when(buildJobRepository.existsByParticipationIdAndCommitHashAndBuildStatusNotIn(eq(SOLUTION_PARTICIPATION_ID), anyString(), anyCollection())).thenAnswer(call -> {
            String commit = call.getArgument(1, String.class);
            Collection<?> leftOut = call.getArgument(2, Collection.class);
            return scheduledCommits.contains(commit) || (savedButNotQueuedCommits.contains(commit) && !leftOut.contains(BuildStatus.QUEUED));
        });
        processingSchedulesTheBuilds();
        distributedDataProvider = new LocalDataProviderService();

        Services services = createService("2.3.0", "2.2.1");
        configurationService = services.configuration();
        activationService = services.activation();
    }

    private Services createService(String... configuredVersions) {
        return createService(Optional.of(localVCPushProcessingService), null, configuredVersions);
    }

    /**
     * @param pushProcessing the push processing of LocalVC, which an instance without LocalVC lacks
     * @param branch         the branch the build configuration names; null if it names none
     */
    private Services createService(Optional<LocalVCPushProcessingService> pushProcessing, String branch, String... configuredVersions) {
        ProgrammingExerciseBuildConfig buildConfig = new ProgrammingExerciseBuildConfig();
        buildConfig.setBranch(branch);
        ProgrammingExerciseBuildConfigRepository buildConfigRepository = mock(ProgrammingExerciseBuildConfigRepository.class);
        when(buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(anyLong())).thenReturn(buildConfig);
        SolutionProgrammingExerciseParticipation solutionParticipation = new SolutionProgrammingExerciseParticipation();
        solutionParticipation.setId(SOLUTION_PARTICIPATION_ID);
        SolutionProgrammingExerciseParticipationRepository solutionParticipationRepository = mock(SolutionProgrammingExerciseParticipationRepository.class);
        when(solutionParticipationRepository.findByProgrammingExerciseId(anyLong())).thenReturn(Optional.of(solutionParticipation));
        SandboxConfigurationService configuration = new SandboxConfigurationService(bareGitRepositoryService, buildConfigRepository, resourceLoaderService, "main",
                configuredVersions);
        SandboxTestRepositoryService testRepository = new SandboxTestRepositoryService(gitService, bareGitRepositoryService, tempFileUtilService, pushProcessing,
                solutionParticipationRepository, programmingSubmissionRepository, buildJobRepository, distributedDataAccess, distributedDataProvider, configuration,
                new ProgrammingExerciseMutationGuardService(Optional.empty(), mock(ProgrammingExerciseRepository.class)), mock(ProgrammingExerciseFeedbackCreationService.class));
        testRepository.useQueueHandoffGrace(Duration.ofMillis(10));
        return new Services(configuration, new SandboxActivationService(configuration, testRepository, resourceLoaderService));
    }

    /**
     * The services of the sandbox, wired like Spring wires them.
     */
    private record Services(SandboxConfigurationService configuration, SandboxActivationService activation) {
    }

    /**
     * Creates a new, uniquely named directory below the test's temporary folder (the architecture tests forbid {@code Files.createTempDirectory}).
     */
    private Path newDirectory(String prefix) throws IOException {
        return Files.createDirectories(root.resolve(prefix + directoryCounter.incrementAndGet()));
    }

    /**
     * Creates the bare tests repository with a single commit, laid out like the tests repository of the Java Gradle template.
     */
    private void initRemote(boolean withPolicy) throws Exception {
        Path seed = newDirectory("seed-");
        FileUtils.writeStringToFile(seed.resolve("build.gradle").toFile(), "ext {\n    aresVersion = '2.2.1'\n}\n", StandardCharsets.UTF_8);
        if (withPolicy) {
            FileUtils.writeStringToFile(seed.resolve(TestRepositoryFiles.POLICY_FILE_NAME).toFile(), CUSTOM_POLICY, StandardCharsets.UTF_8);
        }
        FileUtils.writeStringToFile(seed.resolve("test/de/example/SortingTest.java").toFile(), TEST_CLASS, StandardCharsets.UTF_8);
        try (Git git = Git.init().setDirectory(seed.toFile()).setInitialBranch("main").call()) {
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Set up the tests repository").setAuthor("Artemis", "artemis@example.org").call();
        }
        FileUtils.deleteDirectory(remote.toFile());
        Git.cloneRepository().setURI(seed.toUri().toString()).setDirectory(remote.toFile()).setBare(true).call().close();
    }

    private void pushUnrelatedCommit() throws Exception {
        Path otherCheckout = newDirectory("other-");
        try (Git git = Git.cloneRepository().setURI(remote.toUri().toString()).setDirectory(otherCheckout.toFile()).call()) {
            FileUtils.writeStringToFile(otherCheckout.resolve("README.md").toFile(), "Edited in the online editor", StandardCharsets.UTF_8);
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Concurrent change").setAuthor("Editor", "editor@example.org").call();
            git.push().call();
        }
    }

    private static ProgrammingExercise exercise(ProgrammingLanguage language) {
        ProgrammingExercise exercise = mock(ProgrammingExercise.class);
        when(exercise.getId()).thenReturn(1L);
        when(exercise.getProgrammingLanguage()).thenReturn(language);
        when(exercise.getPackageName()).thenReturn(PACKAGE_NAME);
        when(exercise.getVcsTestRepositoryUri()).thenReturn(mock(LocalVCRepositoryUri.class));
        return exercise;
    }

    /**
     * @return the content of the file in the pushed state of the tests repository, if it exists there
     */
    private Optional<String> readPushed(String path) throws IOException {
        try (var repository = new FileRepositoryBuilder().setGitDir(remote.toFile()).setBare().build(); RevWalk revWalk = new RevWalk(repository)) {
            ObjectId head = repository.resolve("refs/heads/main");
            try (TreeWalk treeWalk = TreeWalk.forPath(repository, path, revWalk.parseCommit(head).getTree())) {
                return treeWalk == null ? Optional.empty() : Optional.of(new String(repository.open(treeWalk.getObjectId(0)).getBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    private int pushedCommitCount() throws Exception {
        try (Git git = Git.open(remote.toFile())) {
            int count = 0;
            for (var ignored : git.log().call()) {
                count++;
            }
            return count;
        }
    }

    @Test
    void aTestThatSwitchesItsPolicyOffMakesTheFrameworkInactive() throws Exception {
        Path checkout = newDirectory("instructor-");
        try (Git git = Git.cloneRepository().setURI(remote.toUri().toString()).setDirectory(checkout.toFile()).call()) {
            Path testFile = checkout.resolve("test/de/example/SortingTest.java");
            FileUtils.writeStringToFile(testFile.toFile(),
                    Files.readString(testFile).replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION), StandardCharsets.UTF_8);
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Switch the policy off by hand").setAuthor("Instructor", "instructor@example.org").call();
            git.push().call();
        }

        assertThat(configurationService.getConfiguration(exercise(ProgrammingLanguage.JAVA)).status()).isEqualTo(SandboxStatus.INACTIVE);

        SandboxConfigurationDTO config = activationService.activate(exercise(ProgrammingLanguage.JAVA), "2.2.1", user);
        assertThat(config.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(readPushed("test/de/example/SortingTest.java")).contains(TEST_CLASS);
    }

    @Test
    void updateFrameworkVersionIsRejectedWhileATestSwitchesItsPolicyOff() throws Exception {
        Path checkout = newDirectory("instructor-");
        try (Git git = Git.cloneRepository().setURI(remote.toUri().toString()).setDirectory(checkout.toFile()).call()) {
            Path testFile = checkout.resolve("test/de/example/SortingTest.java");
            FileUtils.writeStringToFile(testFile.toFile(),
                    Files.readString(testFile).replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION), StandardCharsets.UTF_8);
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Switch the policy off by hand").setAuthor("Instructor", "instructor@example.org").call();
            git.push().call();
        }

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.updateFrameworkVersion(exercise(ProgrammingLanguage.JAVA), "2.3.0", user))
                .matches(exception -> "sandboxNotActive".equals(exception.getErrorKey()));
        assertThat(readPushed("build.gradle")).hasValueSatisfying(content -> assertThat(content).contains("aresVersion = '2.2.1'"));
    }

    @Test
    void anInstructorsOwnPolicyFileIsKeptAndNeverReplacedBySecurityPolicyYaml() throws Exception {
        Path checkout = newDirectory("instructor-");
        try (Git git = Git.cloneRepository().setURI(remote.toUri().toString()).setDirectory(checkout.toFile()).call()) {
            Path testFile = checkout.resolve("test/de/example/SortingTest.java");
            FileUtils.writeStringToFile(testFile.toFile(), Files.readString(testFile).replace("SecurityPolicy.yaml", "custom.yaml"), StandardCharsets.UTF_8);
            FileUtils.moveFile(checkout.resolve(TestRepositoryFiles.POLICY_FILE_NAME).toFile(), checkout.resolve("custom.yaml").toFile());
            git.add().setUpdate(true).addFilepattern(".").call();
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Use an own policy file").setAuthor("Instructor", "instructor@example.org").call();
            git.push().call();
        }
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        assertThat(configurationService.getConfiguration(exercise).status()).isEqualTo(SandboxStatus.CONFIGURED);

        assertThat(activationService.deactivate(exercise, user).status()).isEqualTo(SandboxStatus.INACTIVE);
        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(content -> assertThat(content).contains("value = \"custom.yaml\", activated = false"));

        assertThat(activationService.activate(exercise, "2.2.1", user).status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(content -> assertThat(content).contains("value = \"custom.yaml\")"));
        assertThat(readPushed("custom.yaml")).contains(CUSTOM_POLICY);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).isEmpty();
    }

    /**
     * Pushes a change of the test class, as an instructor would through git.
     */
    private void pushTestClassChange(UnaryOperator<String> change) throws Exception {
        Path checkout = newDirectory("instructor-");
        try (Git git = Git.cloneRepository().setURI(remote.toUri().toString()).setDirectory(checkout.toFile()).call()) {
            Path testFile = checkout.resolve("test/de/example/SortingTest.java");
            FileUtils.writeStringToFile(testFile.toFile(), change.apply(Files.readString(testFile)), StandardCharsets.UTF_8);
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Change the test class by hand").setAuthor("Instructor", "instructor@example.org").call();
            git.push().call();
        }
    }

    @Test
    void aParenthesizedActivatedFlagMakesTheFrameworkInactive() throws Exception {
        String parenthesized = "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = (false))";
        pushTestClassChange(source -> source.replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, parenthesized));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        assertThat(configurationService.getConfiguration(exercise).status()).isEqualTo(SandboxStatus.INACTIVE);

        assertThat(activationService.activate(exercise, "2.2.1", user).status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(readPushed("test/de/example/SortingTest.java")).contains(TEST_CLASS);
    }

    @Test
    void aRelativePathToTheRootPolicySurvivesADeactivateActivateCycle() throws Exception {
        pushTestClassChange(source -> source.replace("value = \"SecurityPolicy.yaml\"", "value = \"./SecurityPolicy.yaml\""));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        assertThat(configurationService.getConfiguration(exercise).status()).isEqualTo(SandboxStatus.CONFIGURED);

        assertThat(activationService.deactivate(exercise, user).status()).isEqualTo(SandboxStatus.INACTIVE);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).isEmpty();

        assertThat(activationService.activate(exercise, "2.2.1", user).status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(CUSTOM_POLICY);
        assertThat(readPushed("test/de/example/SortingTest.java"))
                .hasValueSatisfying(content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy(value = \"./SecurityPolicy.yaml\")"));
    }

    /** A change of an instructor's checkout that may throw, e.g. creating a symbolic link. */
    @FunctionalInterface
    private interface CheckoutChange {

        void apply(Path checkout) throws IOException;
    }

    /**
     * Pushes a change of the repository content, as an instructor would through git.
     */
    private void pushCheckoutChange(CheckoutChange change) throws Exception {
        pushCheckoutChange("Change the repository by hand", change);
    }

    /**
     * Pushes a change of the repository content with a commit message of its own, e.g. one that names a Security Framework action.
     */
    private void pushCheckoutChange(String message, CheckoutChange change) throws Exception {
        Path checkout = newDirectory("instructor-");
        try (Git git = Git.cloneRepository().setURI(remote.toUri().toString()).setDirectory(checkout.toFile()).call()) {
            change.apply(checkout);
            git.add().setUpdate(true).addFilepattern(".").call();
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage(message).setAuthor("Instructor", "instructor@example.org").call();
            git.push().call();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "test/de/example/OtherExerciseTest.java", TestRepositoryFiles.POLICY_FILE_NAME, "test/de/linked" })
    void aRepositoryWithSymbolicLinksIsNeverChanged(String link) throws Exception {
        assumeTrue(FS.DETECTED.supportsSymlinks(), "The file system does not support symbolic links");
        Path outside = newDirectory("other-exercise-");
        Path externalTest = outside.resolve("OtherExerciseTest.java");
        String externalContent = TEST_CLASS.replace("SortingTest", "OtherExerciseTest");
        FileUtils.writeStringToFile(externalTest.toFile(), externalContent, StandardCharsets.UTF_8);
        pushCheckoutChange(checkout -> {
            Path linkPath = checkout.resolve(link);
            Files.deleteIfExists(linkPath);
            Files.createDirectories(linkPath.getParent());
            Files.createSymbolicLink(linkPath, link.endsWith(".java") || link.endsWith(".yaml") ? externalTest : outside);
        });
        String headBefore = pushedHead();
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "sandboxSymbolicLinks".equals(exception.getErrorKey()));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.activate(exercise, "2.3.0", user))
                .matches(exception -> "sandboxSymbolicLinks".equals(exception.getErrorKey()));

        assertThat(Files.readString(externalTest)).isEqualTo(externalContent);
        assertThat(outside.toFile().list()).containsExactly("OtherExerciseTest.java");
        assertThat(pushedHead()).isEqualTo(headBefore);
        verifyNoInteractions(localVCPushProcessingService);
    }

    @Test
    void committedBuildOutputDoesNotDecideTheState() throws Exception {
        // The root of the tests repository has a build.gradle, so build/ is build output there, even though it was committed by mistake.
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("build/generated/de/example/GeneratedTest.java").toFile(),
                TEST_CLASS.replace("SortingTest", "GeneratedTest").replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION),
                StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        // A switched-off GeneratedTest would show up as a disabled test class, if the scanner read the build output.
        SandboxConfigurationDTO config = configurationService.getConfiguration(exercise);
        assertThat(config.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(config.disabledTestClasses()).isEmpty();
        SandboxConfigurationDTO updated = activationService.updateFrameworkVersion(exercise, "2.3.0", user);
        assertThat(updated.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(updated.disabledTestClasses()).isEmpty();
        assertThat(readPushed("build.gradle")).hasValueSatisfying(content -> assertThat(content).contains("aresVersion = '2.3.0'"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "value = \"Security\" + \"Policy.yaml\"", "value = \"SecurityPolicy.yaml\", activated = !true" })
    void aRepositoryWithAnnotationsThatCannotBeEvaluatedIsNeitherReportedNorChanged(String arguments) throws Exception {
        pushTestClassChange(source -> source.replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, "@de.tum.cit.ase.ares.api.Policy(" + arguments + ")"));
        String headBefore = pushedHead();
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        SandboxConfigurationDTO config = configurationService.getConfiguration(exercise);
        assertThat(config.status()).isEqualTo(SandboxStatus.UNSUPPORTED);
        assertThat(config.unsupportedReasons()).extracting(SandboxConfigurationDTO.SandboxUnsupportedReasonDTO::type).contains(UnsupportedReasonType.UNEVALUABLE_ARGUMENTS);
        assertRejectedAsUnevaluable(() -> activationService.activate(exercise, "2.2.1", user));
        assertRejectedAsUnevaluable(() -> activationService.deactivate(exercise, user));
        assertRejectedAsUnevaluable(() -> activationService.updateFrameworkVersion(exercise, "2.3.0", user));

        assertThat(pushedHead()).isEqualTo(headBefore);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(CUSTOM_POLICY);
        verifyNoInteractions(localVCPushProcessingService);
    }

    private static void assertRejectedAsUnevaluable(ThrowingCallable call) {
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(call)
                .matches(exception -> "sandboxUnsupportedRepository".equals(exception.getErrorKey()) && exception.getMessage().contains("SortingTest.java"));
    }

    @Test
    void deactivateRemovesThePolicyAndDisablesAres() throws Exception {
        SandboxConfigurationDTO config = activationService.deactivate(exercise(ProgrammingLanguage.JAVA), user);

        assertThat(config.status()).isEqualTo(SandboxStatus.INACTIVE);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).isEmpty();
        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(
                content -> assertThat(content).contains(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION).doesNotContain(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION));
        assertThat(pushedCommitCount()).isEqualTo(2);
        assertThat(configurationService.getConfiguration(exercise(ProgrammingLanguage.JAVA)).status()).isEqualTo(SandboxStatus.INACTIVE);
    }

    @Test
    void reactivationRestoresThePreviousPolicy() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);

        SandboxConfigurationDTO config = activationService.activate(exercise, "2.3.0", user);

        assertThat(config.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(config.frameworkVersion()).isEqualTo("2.3.0");
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(CUSTOM_POLICY);
        assertThat(readPushed("test/de/example/SortingTest.java")).contains(TEST_CLASS);
        assertThat(readPushed("build.gradle")).hasValueSatisfying(content -> assertThat(content).contains("aresVersion = '2.3.0'"));
        assertThat(pushedCommitCount()).isEqualTo(3);
    }

    @Test
    void aSwitchedOffTestMethodStaysSwitchedOffAcrossADeactivateActivateCycle() throws Exception {
        String withSwitchedOffMethod = TEST_CLASS.replace("    @Test\n    void sorts()",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Test\n    void sorts()");
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(), withSwitchedOffMethod, StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        assertThat(activationService.deactivate(exercise, user).status()).isEqualTo(SandboxStatus.INACTIVE);
        // Deactivating switches only the class off; the method stays switched off.
        String deactivated = withSwitchedOffMethod.replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\nclass SortingTest",
                SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION + "\nclass SortingTest");
        assertThat(deactivated).isNotEqualTo(withSwitchedOffMethod);
        assertThat(readPushed("test/de/example/SortingTest.java")).contains(deactivated);
        assertThat(activationService.activate(exercise, "2.2.1", user).status()).isEqualTo(SandboxStatus.CONFIGURED);

        assertThat(readPushed("test/de/example/SortingTest.java")).contains(withSwitchedOffMethod);
    }

    @Test
    void aTestMethodThatReplacedASwitchedOffOneOfTheSameNameIsNotSwitchedOffByItsRestoration() throws Exception {
        String withSwitchedOffMethod = TEST_CLASS.replace("    @Test\n    void sorts()",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Test\n    void sorts()");
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(), withSwitchedOffMethod, StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        // While the sandbox is inactive, another test method of the same name with other parameters replaces the switched-off one.
        pushCheckoutChange(checkout -> {
            Path testFile = checkout.resolve("test/de/example/SortingTest.java");
            FileUtils.writeStringToFile(testFile.toFile(), Files.readString(testFile).replace("void sorts()", "void sorts(org.junit.jupiter.api.TestInfo info)"),
                    StandardCharsets.UTF_8);
        });

        activationService.activate(exercise, "2.2.1", user);

        // The new method is another test, so its annotation follows the class instead of taking over the state of the removed one.
        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(content -> assertThat(content)
                .contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n    @Test\n    void sorts(org.junit.jupiter.api.TestInfo info)"));
    }

    @Test
    void aTestMethodWhoseParameterTypeIsOfAnotherPackageDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        String withSwitchedOffMethod = TEST_CLASS.replace("    @Test\n    void sorts()",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Test\n    void sorts(java.util.Date date)");
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(), withSwitchedOffMethod, StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        // While the sandbox is inactive, a method with a parameter of another type of the same simple name replaces the switched-off one.
        pushCheckoutChange(checkout -> {
            Path testFile = checkout.resolve("test/de/example/SortingTest.java");
            FileUtils.writeStringToFile(testFile.toFile(), Files.readString(testFile).replace("void sorts(java.util.Date date)", "void sorts(java.sql.Date date)"),
                    StandardCharsets.UTF_8);
        });

        activationService.activate(exercise, "2.2.1", user);

        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(
                content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n    @Test\n    void sorts(java.sql.Date date)"));
    }

    @Test
    void aTestMethodWhoseParameterTypeAnotherWildcardImportProvidesDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        String withSwitchedOffMethod = TEST_CLASS.replace("package de.example;\n", "package de.example;\n\nimport java.util.*;\n").replace("    @Test\n    void sorts()",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Test\n    void sorts(Date date)");
        assertThat(withSwitchedOffMethod).contains("import java.util.*;");
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(), withSwitchedOffMethod, StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        // While the sandbox is inactive, another wildcard import makes the same text name a type of another package, so another method replaces the
        // switched-off one.
        pushCheckoutChange(checkout -> {
            Path testFile = checkout.resolve("test/de/example/SortingTest.java");
            FileUtils.writeStringToFile(testFile.toFile(), Files.readString(testFile).replace("import java.util.*;", "import java.sql.*;"), StandardCharsets.UTF_8);
        });

        activationService.activate(exercise, "2.2.1", user);

        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(
                content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n    @Test\n    void sorts(Date date)"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "String", "Date" })
    void aSwitchedOffTestMethodStaysSwitchedOffIfItsParameterTypeIsQualifiedUnderAWildcardImport(String simpleName) throws Exception {
        String qualifiedName = "String".equals(simpleName) ? "java.lang.String" : "java.util.Date";
        String withSwitchedOffMethod = TEST_CLASS.replace("package de.example;\n", "package de.example;\n\nimport java.util.*;\n").replace("    @Test\n    void sorts()",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Test\n    void sorts(" + simpleName + " value)");
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(), withSwitchedOffMethod, StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        // While the sandbox is inactive, the parameter type of the same method is written with the package the wildcard import or java.lang provides it from.
        pushCheckoutChange(checkout -> {
            Path testFile = checkout.resolve("test/de/example/SortingTest.java");
            FileUtils.writeStringToFile(testFile.toFile(), Files.readString(testFile).replace("void sorts(" + simpleName + " value)", "void sorts(" + qualifiedName + " value)"),
                    StandardCharsets.UTF_8);
        });

        activationService.activate(exercise, "2.2.1", user);

        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(content -> assertThat(content)
                .contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Test\n    void sorts(" + qualifiedName + " value)"));
    }

    @ParameterizedTest
    @CsvSource({ "Date, package", "Date, member", "Date, privateMember", "String, package", "String, member", "String, privateMember" })
    void aTestMethodWhoseParameterTypeARepositoryTypeShadowedDoesNotTakeOverTheStateOfTheReplacedOne(String simpleName, String shadowingType) throws Exception {
        String qualifiedName = "String".equals(simpleName) ? "java.lang.String" : "java.util.Date";
        // Date comes from a wildcard import, String from java.lang without any.
        String imports = "Date".equals(simpleName) ? "import java.util.*;\n" : "";
        String withSwitchedOffMethod = TEST_CLASS.replace("package de.example;\n", "package de.example;\n\n" + imports).replace("    @Test\n    void sorts()",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Test\n    void sorts(" + simpleName + " value)");
        // A type of the package or a member type of the class, also a private one, shadows the type of the JDK, so sorts takes a type of the repository.
        String memberType = switch (shadowingType) {
            case "member" -> "    static class " + simpleName + " {\n    }\n";
            case "privateMember" -> "    private static class " + simpleName + " {\n    }\n";
            default -> "";
        };
        String shadowed = withSwitchedOffMethod.replace("class SortingTest {\n", "class SortingTest {\n\n" + memberType);
        pushCheckoutChange(checkout -> {
            FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(), shadowed, StandardCharsets.UTF_8);
            if ("package".equals(shadowingType)) {
                FileUtils.writeStringToFile(checkout.resolve("test/de/example/" + simpleName + ".java").toFile(), "package de.example;\n\nclass " + simpleName + " {\n}\n",
                        StandardCharsets.UTF_8);
            }
        });
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        // While the sandbox is inactive, a method that takes the type of the JDK replaces the switched-off one.
        pushCheckoutChange(checkout -> {
            Path testFile = checkout.resolve("test/de/example/SortingTest.java");
            FileUtils.writeStringToFile(testFile.toFile(), Files.readString(testFile).replace("void sorts(" + simpleName + " value)", "void sorts(" + qualifiedName + " value)"),
                    StandardCharsets.UTF_8);
        });

        activationService.activate(exercise, "2.2.1", user);

        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(content -> assertThat(content)
                .contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n    @Test\n    void sorts(" + qualifiedName + " value)"));
    }

    @Test
    void aSwitchedOffTestMethodStaysSwitchedOffIfItsParameterTypeOfThePackageIsQualified() throws Exception {
        String withSwitchedOffMethod = TEST_CLASS.replace("    @Test\n    void sorts()",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Test\n    void sorts(Payload value)");
        pushCheckoutChange(checkout -> {
            FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(), withSwitchedOffMethod, StandardCharsets.UTF_8);
            FileUtils.writeStringToFile(checkout.resolve("test/de/example/Payload.java").toFile(), "package de.example;\n\nclass Payload {\n}\n", StandardCharsets.UTF_8);
        });
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        // While the sandbox is inactive, the type of the package is written with its package.
        replaceInSortingTest("void sorts(Payload value)", "void sorts(de.example.Payload value)");

        activationService.activate(exercise, "2.2.1", user);

        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(content -> assertThat(content)
                .contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Test\n    void sorts(de.example.Payload value)"));
    }

    @Test
    void aTestMethodWhoseImportedParameterTypeAnInheritedMemberTypeShadowedDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        // The superclass declares a member type Date, which shadows the import of java.util.Date, so sorts(Date) takes a Base.Date.
        String withSwitchedOffMethod = TEST_CLASS.replace("package de.example;\n", "package de.example;\n\nimport java.util.Date;\n")
                .replace("class SortingTest {", "class SortingTest extends Base {").replace("    @Test\n    void sorts()",
                        "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Test\n    void sorts(Date value)");
        pushCheckoutChange(checkout -> {
            FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(), withSwitchedOffMethod, StandardCharsets.UTF_8);
            FileUtils.writeStringToFile(checkout.resolve("test/de/example/Base.java").toFile(), "package de.example;\n\nclass Base {\n\n    public static class Date {\n    }\n}\n",
                    StandardCharsets.UTF_8);
        });
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        // While the sandbox is inactive, a method that takes the actual java.util.Date replaces the switched-off one.
        replaceInSortingTest("void sorts(Date value)", "void sorts(java.util.Date value)");

        activationService.activate(exercise, "2.2.1", user);

        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(
                content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n    @Test\n    void sorts(java.util.Date value)"));
    }

    @Test
    void aTestMethodWhoseParameterTypeAnotherStaticWildcardImportProvidesDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        String withSwitchedOffMethod = TEST_CLASS.replace("package de.example;\n", "package de.example;\n\nimport static helpers.First.*;\n").replace("    @Test\n    void sorts()",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Test\n    void sorts(Value value)");
        pushCheckoutChange(checkout -> {
            FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(), withSwitchedOffMethod, StandardCharsets.UTF_8);
            for (String helper : List.of("First", "Second")) {
                FileUtils.writeStringToFile(checkout.resolve("test/helpers/" + helper + ".java").toFile(),
                        "package helpers;\n\npublic class " + helper + " {\n\n    public static class Value {\n    }\n}\n", StandardCharsets.UTF_8);
            }
        });
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        // While the sandbox is inactive, another static wildcard import makes Value name another member type, so another method replaces the switched-off one.
        replaceInSortingTest("import static helpers.First.*;", "import static helpers.Second.*;");

        activationService.activate(exercise, "2.2.1", user);

        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(
                content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n    @Test\n    void sorts(Value value)"));
    }

    @Test
    void aTestMethodWhoseParameterTypeIsAMemberTypeOfAnotherSuperclassDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        String withSwitchedOffMethod = TEST_CLASS.replace("class SortingTest {", "class SortingTest extends First {").replace("    @Test\n    void sorts()",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Test\n    void sorts(Value value)");
        pushCheckoutChange(checkout -> {
            FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(), withSwitchedOffMethod, StandardCharsets.UTF_8);
            for (String superclass : List.of("First", "Second")) {
                FileUtils.writeStringToFile(checkout.resolve("test/de/example/" + superclass + ".java").toFile(),
                        "package de.example;\n\nclass " + superclass + " {\n\n    public static class Value {\n    }\n}\n", StandardCharsets.UTF_8);
            }
        });
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        // While the sandbox is inactive, the class extends another superclass, so Value names the member type of Second: another method.
        replaceInSortingTest("class SortingTest extends First {", "class SortingTest extends Second {");

        activationService.activate(exercise, "2.2.1", user);

        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(
                content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n    @Test\n    void sorts(Value value)"));
    }

    @Test
    void aTestMethodWhoseParameterTypeIsAMemberTypeOfAnotherSuperclassHidingOneOfTheirSuperclassDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        // Root, First and Second each declare a member type Value; the ones of First and Second hide the one of Root.
        assertRestoration("class SortingTest extends First {", "void sorts(Value value)", "class SortingTest extends First {", "class SortingTest extends Second {", false,
                Map.of("Root", "class Root {\n\n    public static class Value {\n    }\n}\n", "First", "class First extends Root {\n\n    public static class Value {\n    }\n}\n",
                        "Second", "class Second extends Root {\n\n    public static class Value {\n    }\n}\n"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "class SortingTest<T extends Number> {", "class SortingTest<U extends Number, T extends U> {" })
    void aTestMethodWhoseTypeVariableGotAnotherBoundDoesNotTakeOverTheStateOfTheReplacedOne(String classHeader) throws Exception {
        // Also a bound of another type variable, which the type variable of the method takes as its own bound.
        assertRestoration(classHeader, "void sorts(T value)", "extends Number", "extends CharSequence", false, Map.of());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void aSwitchedOffTestMethodStaysSwitchedOffIfItsMemberTypeParameterIsQualified(boolean shadowsAnImport) throws Exception {
        // A member type of the superclass, also one that shadows the import of java.util.Date, written with the class that declares it.
        String imports = shadowsAnImport ? "import java.util.Date;\n" : "";
        assertRestoration(imports + "class SortingTest extends Base {", "void sorts(Date value)", "sorts(Date value)", "sorts(Base.Date value)", true,
                Map.of("Base", "class Base {\n\n    public static class Date {\n    }\n}\n"));
    }

    @Test
    void aSwitchedOffTestMethodStaysSwitchedOffIfTheBoundOfItsTypeVariableIsAMemberTypeThatShadowsAnImportAndIsQualified() throws Exception {
        // The bound Date of T is the member type of the superclass, which shadows the import of java.util.Date, so sorts takes a Base.Date either way.
        assertRestoration("import java.util.Date;\nclass SortingTest extends Base {", "<T extends Date> void sorts(T value)", "<T extends Date> void sorts(T value)",
                "void sorts(Base.Date value)", true, Map.of("Base", "class Base {\n\n    public static class Date {\n    }\n}\n"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "First.Value", "de.example.First.Value" })
    void aSwitchedOffTestMethodStaysSwitchedOffIfItsInheritedMemberTypeIsQualifiedWithTheSubclass(String qualified) throws Exception {
        // First inherits the member type Value of Root, so First.Value, also written with its package, and Value all name Root.Value.
        assertRestoration("class SortingTest extends First {", "void sorts(Value value)", "sorts(Value value)", "sorts(" + qualified + " value)", true,
                Map.of("Root", "class Root {\n\n    public static class Value {\n    }\n}\n", "First", "class First extends Root {\n}\n"));
    }

    @Test
    void aSwitchedOffTestMethodStaysSwitchedOffIfItsParameterTypeOfJavaLangIsQualifiedUnderAStaticWildcardImport() throws Exception {
        // The static import of Math imports no type String, so String is the one of java.lang either way.
        assertRestoration("import static java.lang.Math.*;\nclass SortingTest {", "void sorts(String value)", "sorts(String value)", "sorts(java.lang.String value)", true,
                Map.of());
    }

    @Test
    void aTestMethodWhoseNestedTypeOfAShadowedImportBecameItsOuterTypeDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        // The member type Outer of the superclass shadows the import of a.Outer, so sorts(Outer.Inner) and sorts(Outer) take different types of Base.
        assertRestoration("import a.Outer;\nclass SortingTest extends Base {", "void sorts(Outer.Inner value)", "sorts(Outer.Inner value)", "sorts(Outer value)", false,
                Map.of("Base", "class Base {\n\n    public static class Outer {\n\n        public static class Inner {\n        }\n    }\n}\n"));
    }

    @Test
    void aTestMethodWhoseImportedBoundOfAClassTypeVariableChangedDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        // The method declares a type variable Date, which does not shadow the import that the bound of the class type variable T names.
        assertRestoration("import java.util.Date;\nclass SortingTest<T extends Date> {", "<Date> void sorts(T value)", "import java.util.Date;", "import java.sql.Date;", false,
                Map.of());
    }

    @Test
    void aTestMethodWhoseStaticallyImportedMemberTypeIsInheritedFromAnotherTypeDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        // The static import of Imports provides the member type Value it inherits, first from First, then from Second.
        assertRestoration("import static de.example.Imports.*;\nclass SortingTest {", "void sorts(Value value)", "SortingTest {", "SortingTest {", false,
                Map.of("Imports", "public class Imports extends First {\n}\n", "First", "public class First {\n\n    public static class Value {\n    }\n}\n", "Second",
                        "public class Second {\n\n    public static class Value {\n    }\n}\n"),
                checkout -> {
                    Path imports = checkout.resolve("test/de/example/Imports.java");
                    FileUtils.writeStringToFile(imports.toFile(), Files.readString(imports).replace("extends First", "extends Second"), StandardCharsets.UTF_8);
                });
    }

    @Test
    void aSwitchedOffTestMethodStaysSwitchedOffIfTheImportedBoundOfAClassTypeVariableIsQualifiedThoughTheClassInheritsAMemberTypeOfItsName() throws Exception {
        // The header of the class has no member type in scope (JLS 6.3), so T erases to java.util.Date, not to the Date that Base declares.
        assertRestoration("import java.util.Date;\nclass SortingTest<T extends Date> extends Base {", "void sorts(T value)", "sorts(T value)", "sorts(java.util.Date value)", true,
                Map.of("Base", "public class Base {\n\n    public static class Date {\n    }\n}\n"));
    }

    @Test
    void aSwitchedOffTestMethodStaysSwitchedOffIfTheBoundOfAClassTypeVariableOfItsPackageIsQualifiedThoughTheClassInheritsAMemberTypeOfItsName() throws Exception {
        // Payload of the header is the type of the package, also though the body has the member type Payload of Base in scope.
        assertRestoration("class SortingTest<T extends Payload> extends Base {", "void sorts(T value)", "sorts(T value)", "sorts(de.example.Payload value)", true,
                Map.of("Base", "public class Base {\n\n    public static class Payload {\n    }\n}\n", "Payload", "public class Payload {\n}\n"));
    }

    @Test
    void aSwitchedOffTestMethodStaysSwitchedOffIfItsStaticallyImportedMemberTypeOfTheJdkThatHidesAnInheritedOneIsQualified() throws Exception {
        // DateFormat.Field hides Format.Field, which DateFormat would otherwise inherit (JLS 8.5).
        assertRestoration("import static java.text.DateFormat.*;\nclass SortingTest {", "void sorts(Field value)", "Field value", "java.text.DateFormat.Field value", true,
                Map.of());
    }

    @Test
    void aTestMethodWhoseQualifiedMemberTypeAHelperOfUnknownMemberTypesInheritsFromAnotherTypeDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        // Imports also implements a type of a library, so its member types are unknown; Imports.Value is First.Value, then Second.Value.
        assertRestoration("class SortingTest {", "void sorts(Imports.Value value)", "SortingTest {", "SortingTest {", false,
                Map.of("Imports", "public class Imports extends First implements example.library.Marker {\n}\n", "First",
                        "public class First {\n\n    public static class Value {\n    }\n}\n", "Second", "public class Second {\n\n    public static class Value {\n    }\n}\n"),
                checkout -> {
                    Path imports = checkout.resolve("test/de/example/Imports.java");
                    FileUtils.writeStringToFile(imports.toFile(), Files.readString(imports).replace("extends First", "extends Second"), StandardCharsets.UTF_8);
                });
    }

    @Test
    @Timeout(60)
    void restoresTheStateOfATestMethodWhoseQualifiedMemberTypeAHelperReachesThroughManySharedInterfacesInLinearTime() throws Exception {
        // Each layer has two interfaces that both extend the two below, so Imports reaches the bottom through 2^30 paths; the bottom one extends a type of
        // a library, so the member types of Imports are unknown and the key describes its supertypes, each once.
        Map<String, String> layers = new HashMap<>();
        layers.put("Layer0A", "public interface Layer0A extends example.library.Marker {\n\n    class Value {\n    }\n}\n");
        layers.put("Layer0B", "public interface Layer0B {\n}\n");
        for (int layer = 1; layer <= 30; layer++) {
            for (String side : List.of("A", "B")) {
                layers.put("Layer" + layer + side, "public interface Layer" + layer + side + " extends Layer" + (layer - 1) + "A, Layer" + (layer - 1) + "B {\n}\n");
            }
        }
        layers.put("Imports", "public class Imports implements Layer30A, Layer30B {\n}\n");

        assertRestoration("class SortingTest {", "void sorts(Imports.Value value)", "SortingTest {", "SortingTest {", true, layers);
    }

    @Test
    void aTestMethodWhoseSimpleMemberTypeTheClassInheritsFromAnotherSuperclassOfUnknownMemberTypesDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        // SortingTest also implements a type of a library, so its member types are unknown; Value is First.Value, then Second.Value.
        assertRestoration("class SortingTest extends First implements example.library.Marker {", "void sorts(Value value)", "extends First", "extends Second", false, Map.of(
                "First", "public class First {\n\n    public static class Value {\n    }\n}\n", "Second", "public class Second {\n\n    public static class Value {\n    }\n}\n"));
    }

    @Test
    void aTestMethodWhosePackageLikeFirstNameIsAMemberTypeOfAnotherSuperclassOfUnknownMemberTypesDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        // a in a.Inner names a member type in scope rather than a package; SortingTest also implements a type of a library, so which one is unknown: First.a,
        // then Second.a.
        String memberTypes = "{\n\n    public static class a {\n\n        public static class Inner {\n        }\n    }\n}\n";
        assertRestoration("class SortingTest extends First implements example.library.Marker {", "void sorts(a.Inner value)", "extends First", "extends Second", false,
                Map.of("First", "public class First " + memberTypes, "Second", "public class Second " + memberTypes));
    }

    @Test
    void aTestMethodWhoseParameterTypeBecomesAMemberTypeOfItsClassOfUnknownSupertypesDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        // Value is First.Value until SortingTest declares its own Value, which hides any other, also though a type of a library makes the others unknown.
        assertRestoration("class SortingTest extends First implements example.library.Marker {", "void sorts(Value value)",
                "SortingTest extends First implements example.library.Marker {",
                "SortingTest extends First implements example.library.Marker {\n\n    public static class Value {\n    }\n", false,
                Map.of("First", "public class First {\n\n    public static class Value {\n    }\n}\n"));
    }

    @Test
    void aSwitchedOffTestMethodStaysSwitchedOffIfItsTypeOfJavaLangIsQualifiedThoughAStaticImportOfANestedTypeOfTheJdkProvidesOtherTypes() throws Exception {
        // Map.Entry is a member type of the JDK, whose member types are known, so String still names java.lang.String.
        assertRestoration("import static java.util.Map.Entry.*;\nclass SortingTest {", "void sorts(String value)", "String value", "java.lang.String value", true, Map.of());
    }

    @Test
    void aSwitchedOffTestMethodStaysSwitchedOffIfItsTypeOfJavaLangIsQualifiedThoughAStaticImportProvidesTheTypesOfAHelperWithASupertypeOfTheJdk() throws Exception {
        // Imports extends a type of the JDK, whose member types are known; none of them is called String.
        assertRestoration("import static de.example.Imports.*;\nclass SortingTest {", "void sorts(String value)", "String value", "java.lang.String value", true,
                Map.of("Imports", "public class Imports extends java.util.ArrayList<String> {\n}\n"));
    }

    @Test
    void aTestMethodWhoseStaticallyImportedTypeAHelperOfUnknownMemberTypesInheritsFromAnotherTypeDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        // Imports also implements a type of a library, so Value is unknown; its supertypes are part of the key, so another superclass gives another key.
        assertRestoration("import static de.example.Imports.*;\nclass SortingTest {", "void sorts(Value value)", "SortingTest {", "SortingTest {", false,
                Map.of("Imports", "public class Imports extends First implements example.library.Marker {\n}\n", "First",
                        "public class First {\n\n    public static class Value {\n    }\n}\n", "Second", "public class Second {\n\n    public static class Value {\n    }\n}\n"),
                checkout -> {
                    Path imports = checkout.resolve("test/de/example/Imports.java");
                    FileUtils.writeStringToFile(imports.toFile(), Files.readString(imports).replace("extends First", "extends Second"), StandardCharsets.UTF_8);
                });
    }

    @Test
    void aTestMethodWhoseInheritedMemberTypeBecomesPrivateInASupertypeOfUnknownSiblingsDoesNotTakeOverTheStateOfTheReplacedOne() throws Exception {
        // Date is First.Date while it is public, and java.util.Date once it is private; a type of a library keeps the member types of SortingTest unknown.
        assertRestoration("import java.util.Date;\nclass SortingTest extends First implements example.library.Marker {", "void sorts(Date value)", "SortingTest", "SortingTest",
                false, Map.of("First", "public class First {\n\n    public static class Date {\n    }\n}\n"), checkout -> {
                    Path first = checkout.resolve("test/de/example/First.java");
                    FileUtils.writeStringToFile(first.toFile(), Files.readString(first).replace("public static class Date", "private static class Date"), StandardCharsets.UTF_8);
                });
    }

    @Test
    void aSwitchedOffTestMethodStaysSwitchedOffIfAMemberTypeOfTheJdkThatItsImportReachesIsQualified() throws Exception {
        assertRestoration("import java.util.Map;\nclass SortingTest {", "void sorts(Map.Entry<?, ?> value)", "Map.Entry<?, ?> value", "java.util.Map.Entry<?, ?> value", true,
                Map.of());
    }

    @Test
    void aTestMethodWhoseStaticallyImportedTypeAKnownProviderInheritsFromAnotherTypeDoesNotTakeOverTheStateOfTheReplacedOneBesideAnUnknownProvider() throws Exception {
        // Imports provides First.Value, then Second.Value; the static import of a library leaves Value open, but the key still depends on the supertypes of Imports.
        assertRestoration("import static de.example.Imports.*;\nimport static example.library.Tools.*;\nclass SortingTest {", "void sorts(Value value)", "SortingTest {",
                "SortingTest {", false, Map.of("Imports", "public class Imports extends First {\n}\n", "First",
                        "public class First {\n\n    public static class Value {\n    }\n}\n", "Second", "public class Second {\n\n    public static class Value {\n    }\n}\n"),
                checkout -> {
                    Path imports = checkout.resolve("test/de/example/Imports.java");
                    FileUtils.writeStringToFile(imports.toFile(), Files.readString(imports).replace("extends First", "extends Second"), StandardCharsets.UTF_8);
                });
    }

    @Test
    void aSwitchedOffTestMethodStaysSwitchedOffIfItsOwnMemberTypeIsQualifiedWithTheClassOfUnknownSupertypes() throws Exception {
        // Value is the member type of SortingTest, also where a type of a library makes the member types of its supertypes unknown.
        assertRestoration("class SortingTest implements example.library.Marker { public static class Value { }", "void sorts(Value value)", "sorts(Value value)",
                "sorts(SortingTest.Value value)", true, Map.of());
    }

    @Test
    void aSwitchedOffTestMethodStaysSwitchedOffIfItsParameterTypeThatAStaticImportDoesNotProvideIsQualified() throws Exception {
        // A static import provides no inner class (JLS 7.5.4), so String still names java.lang.String, also after Imports declares an inner class String.
        assertRestoration("import static de.example.Imports.*;\nclass SortingTest {", "void sorts(String value)", "String value", "java.lang.String value", true,
                Map.of("Imports", "public class Imports {\n\n    public class String {\n    }\n}\n"));
    }

    @Test
    void aSwitchedOffTestMethodStaysSwitchedOffIfItsStaticallyImportedInheritedMemberTypeOfTheJdkIsQualified() throws Exception {
        // HashMap inherits SimpleEntry of AbstractMap, which the static import provides.
        assertRestoration("import static java.util.HashMap.*;\nclass SortingTest {", "void sorts(SimpleEntry<String, String> value)", "SimpleEntry<String, String> value",
                "java.util.AbstractMap.SimpleEntry<String, String> value", true, Map.of());
    }

    /**
     * Switches off the policy of a test method, deactivates the sandbox, changes the test class and activates it again.
     *
     * @param classHeader  what replaces the header of the class SortingTest, after the imports it starts with, if any
     * @param method       the declaration of the switched-off method after its annotations, e.g. {@code void sorts(Date value)}
     * @param keepsState   whether the method after the change is the same method, which stays switched off
     * @param otherClasses further classes of the package by their names, without the package declaration
     */
    private void assertRestoration(String classHeader, String method, String text, String replacement, boolean keepsState, Map<String, String> otherClasses) throws Exception {
        assertRestoration(classHeader, method, text, replacement, keepsState, otherClasses, _ -> {
        });
    }

    /**
     * Like {@link #assertRestoration(String, String, String, String, boolean, Map)}, with a further change of the repository while the sandbox is inactive.
     */
    private void assertRestoration(String classHeader, String method, String text, String replacement, boolean keepsState, Map<String, String> otherClasses,
            CheckoutChange furtherChange) throws Exception {
        int header = classHeader.lastIndexOf('\n') + 1;
        String withSwitchedOffMethod = TEST_CLASS.replace("package de.example;\n", "package de.example;\n\n" + classHeader.substring(0, header))
                .replace("class SortingTest {", classHeader.substring(header))
                .replace("    @Test\n    void sorts()", "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Test\n    " + method);
        pushCheckoutChange(checkout -> {
            FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(), withSwitchedOffMethod, StandardCharsets.UTF_8);
            for (Map.Entry<String, String> other : otherClasses.entrySet()) {
                FileUtils.writeStringToFile(checkout.resolve("test/de/example/" + other.getKey() + ".java").toFile(), "package de.example;\n\n" + other.getValue(),
                        StandardCharsets.UTF_8);
            }
        });
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        replaceInSortingTest(text, replacement);
        pushCheckoutChange(furtherChange);

        activationService.activate(exercise, "2.2.1", user);

        String annotation = keepsState ? "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)"
                : "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")";
        String changedMethod = method.contains(text) ? method.replace(text, replacement) : method;
        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(content -> assertThat(content).contains(annotation + "\n    @Test\n    " + changedMethod));
    }

    private void replaceInSortingTest(String text, String replacement) throws Exception {
        pushCheckoutChange(checkout -> {
            Path testFile = checkout.resolve("test/de/example/SortingTest.java");
            String content = Files.readString(testFile);
            assertThat(content).contains(text);
            FileUtils.writeStringToFile(testFile.toFile(), content.replace(text, replacement), StandardCharsets.UTF_8);
        });
    }

    @Test
    void aSwitchedOffTestMethodStaysSwitchedOffIfItsParameterTypeIsWrittenDifferently() throws Exception {
        String withSwitchedOffMethod = TEST_CLASS.replace("    @Test\n    void sorts()",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @org.junit.jupiter.params.ParameterizedTest\n"
                        + "    @org.junit.jupiter.params.provider.ValueSource(strings = \"a\")\n    void sorts(String value)");
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(), withSwitchedOffMethod, StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        // While the sandbox is inactive, the parameter type of the same method is written with its package.
        pushCheckoutChange(checkout -> {
            Path testFile = checkout.resolve("test/de/example/SortingTest.java");
            FileUtils.writeStringToFile(testFile.toFile(), Files.readString(testFile).replace("void sorts(String value)", "void sorts(java.lang.String value)"),
                    StandardCharsets.UTF_8);
        });

        activationService.activate(exercise, "2.2.1", user);

        // It is the same method, so it keeps the state the instructor gave it.
        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(content -> assertThat(content)
                .contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @org.junit.jupiter.params.ParameterizedTest"));
    }

    @Test
    void deactivatingDeletesThePolicyFileOfATestMethodAndActivatingRestoresIt() throws Exception {
        String stressPolicy = CUSTOM_POLICY.replace(
                "    regardingThreadCreations:\n      - createTheFollowingNumberOfThreads: 1\n        ofThisClass: \"java.util.concurrent.ThreadLocalRandom\"\n",
                "    regardingThreadCreations: [ ]\n");
        String withMethodPolicy = TEST_CLASS.replace("    @Test\n    void sorts()",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"StressTests.yaml\")\n    @Test\n    void sorts()");
        pushCheckoutChange(checkout -> {
            FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(), withMethodPolicy, StandardCharsets.UTF_8);
            FileUtils.writeStringToFile(checkout.resolve("StressTests.yaml").toFile(), stressPolicy, StandardCharsets.UTF_8);
        });
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        assertThat(activationService.deactivate(exercise, user).status()).isEqualTo(SandboxStatus.INACTIVE);

        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).isEmpty();
        assertThat(readPushed("StressTests.yaml")).isEmpty();
        assertThat(stressPolicy).isNotEqualTo(CUSTOM_POLICY);

        assertThat(activationService.activate(exercise, "2.2.1", user).status()).isEqualTo(SandboxStatus.CONFIGURED);

        // Both policies come back as the instructor left them, not as newly generated ones.
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(CUSTOM_POLICY);
        assertThat(readPushed("StressTests.yaml")).contains(stressPolicy);
        assertThat(readPushed("test/de/example/SortingTest.java")).contains(withMethodPolicy);
    }

    @Test
    void deactivationDeletesNoFileThatIsNoPolicy() throws Exception {
        String classTest = TEST_CLASS.replace("class SortingTest", "class ClassTest").replace("value = \"SecurityPolicy.yaml\"", "value = \"build.gradle\"");
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/ClassTest.java").toFile(), classTest, StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        String buildFile = readPushed("build.gradle").orElseThrow();

        SandboxConfigurationDTO deactivated = activationService.deactivate(exercise, user);

        assertThat(readPushed("build.gradle")).contains(buildFile);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).isEmpty();
        // ClassTest is switched off as well, so Ares never reads the build file as a policy; its annotation keeps the path for a later activation.
        assertThat(deactivated.status()).isEqualTo(SandboxStatus.INACTIVE);
        assertThat(readPushed("test/de/example/ClassTest.java"))
                .hasValueSatisfying(content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy(value = \"build.gradle\", activated = false)"));
    }

    @Test
    void deactivationKeepsADefaultPolicyFileThatIsNoPolicy() throws Exception {
        String broken = "regardingTheSupervisedCode: [\n";
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve(TestRepositoryFiles.POLICY_FILE_NAME).toFile(), broken, StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        assertThat(activationService.deactivate(exercise, user).status()).isEqualTo(SandboxStatus.INACTIVE);

        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(content -> assertThat(content).contains(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION));
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(broken);
    }

    @Test
    void reactivationFailsIfGitIgnoresTheRestoredPolicyFile() throws Exception {
        // The policy file is tracked, so ignoring it only matters once deactivation has removed it from Git.
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve(".gitignore").toFile(), TestRepositoryFiles.POLICY_FILE_NAME + "\n", StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        int commitsBefore = pushedCommitCount();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.activate(exercise, "2.2.1", user))
                .matches(exception -> "sandboxPolicyFileIgnored".equals(exception.getErrorKey()));
        assertThat(pushedCommitCount()).isEqualTo(commitsBefore);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).isEmpty();
        assertThat(configurationService.getConfiguration(exercise).status()).isEqualTo(SandboxStatus.INACTIVE);
    }

    @Test
    void activationGeneratesADefaultPolicyIfTheRepositoryNeverHadOne() throws Exception {
        initRemote(false);

        activationService.activate(exercise(ProgrammingLanguage.JAVA), "2.2.1", user);

        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).hasValueSatisfying(policy -> assertThat(policy).contains("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ")
                .contains("theSupervisedCodeUsesTheFollowingPackage: \"de.example\"").contains("- \"de.example.SortingTest\"").contains("regardingFileSystemInteractions: [ ]"));
    }

    @Test
    void aGeneratedPolicyTakesOnlyThePermissionsFromTheTemplate() throws Exception {
        initRemote(false);

        SandboxConfigurationDTO config = activationService.activate(exercise(ProgrammingLanguage.JAVA), "2.2.1", user);

        assertThat(config.status()).isEqualTo(SandboxStatus.CONFIGURED);
        String policy = readPushed(TestRepositoryFiles.POLICY_FILE_NAME).orElseThrow();
        assertThat(SecurityPolicySchema.isValid(policy)).isTrue();
        assertThat(policy).contains("java.util.concurrent.ThreadLocalRandom").contains("org.apache.commons.lang3");
        assertThat(policy).doesNotContain("AttributeTest").doesNotContain("packageName").doesNotContain("theMainClassInsideThisPackageIs");
    }

    @Test
    void aGeneratedPolicyIsAnExplicitFileThatTheVerifiedVersionAccepts() throws Exception {
        initRemote(false);

        activationService.activate(exercise(ProgrammingLanguage.JAVA), "2.2.1", user);

        // B9: the generated default spells out every permission category instead of referring to a preset or another policy file.
        String policy = readPushed(TestRepositoryFiles.POLICY_FILE_NAME).orElseThrow();
        assertThat(policy).contains("regardingFileSystemInteractions:", "regardingNetworkConnections:", "regardingCommandExecutions:", "regardingThreadCreations:",
                "regardingPackageImports:", "regardingTimeouts:");
        assertThat(policy).doesNotContain("basedOnTheFollowingPreset").doesNotContain("extendsThePolicyFile");
        // B10: what Artemis generates must be accepted by the release it pins.
        assertThat(configurationService.getConfiguration(exercise(ProgrammingLanguage.JAVA)).versionCompatibilities())
                .contains(new SandboxConfigurationDTO.SandboxVersionCompatibilityDTO("2.2.1", CompatibilityVerdict.COMPATIBLE, List.of()));
    }

    @Test
    void changingThePolicyKeepsTestBehaviourAndCommentsArtemisDoesNotEdit() throws Exception {
        // B13: fields without a control, such as test behaviour that a newer release accepts, and the instructor's comments survive every change Artemis makes.
        String policy = "# Keep the strict timeout, the sorting tests loop otherwise\n" + BEHAVIOR_POLICY;
        String withNewTestClass = policy.replace("    - \"de.example.SortingTest\"\n", "    - \"de.example.SortingTest\"\n    - \"de.example.NewTest\"\n");
        pushPolicyAndVersion(policy, "2.3.0");
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/NewTest.java").toFile(), NEW_TEST_CLASS, StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        activationService.addMissingTestClasses(exercise, user);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(withNewTestClass);

        activationService.deactivate(exercise, user);
        activationService.activate(exercise, "2.3.0", user);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(withNewTestClass);
    }

    private void useTemplatePolicy(Resource resource) throws IOException {
        when(resourceLoaderService.getResource(any(Path.class))).thenAnswer(call -> {
            Path path = call.getArgument(0, Path.class);
            return path.endsWith(TestRepositoryFiles.POLICY_FILE_NAME) ? resource : new FileSystemResource(MAIN_RESOURCES.resolve(path));
        });
    }

    @Test
    void aReorderedTemplateStillProvidesItsPermissions() throws Exception {
        initRemote(false);
        useTemplatePolicy(new ByteArrayResource("""
                thisPolicyFileCompliesToThePolicyVersion: 1
                regardingTheSupervisedCode:
                  theFollowingResourceAccessesArePermitted:
                    regardingFileSystemInteractions: [ ]
                    regardingNetworkConnections: [ ]
                    regardingCommandExecutions: [ ]
                    regardingThreadCreations: [ ]
                    regardingPackageImports:
                      - importTheFollowingPackage: "de.reordered"
                    regardingTimeouts: [ ]
                  theFollowingClassesAreTestClasses:
                    - "de.example.StaleTest"
                """.getBytes(StandardCharsets.UTF_8)));

        activationService.activate(exercise(ProgrammingLanguage.JAVA), "2.2.1", user);

        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME))
                .hasValueSatisfying(policy -> assertThat(policy).contains("de.reordered").contains("- \"de.example.SortingTest\"").doesNotContain("StaleTest"));
    }

    static Stream<Arguments> unusableTemplates() {
        return Stream.of(Arguments.of("unreadable", new FileSystemResource(Path.of("does-not-exist.yaml"))),
                Arguments.of("without permissions", new ByteArrayResource("thisPolicyFileCompliesToThePolicyVersion: 1\n".getBytes(StandardCharsets.UTF_8))),
                Arguments.of("with invalid permissions", new ByteArrayResource(
                        "regardingTheSupervisedCode:\n  theFollowingResourceAccessesArePermitted:\n    regardingTimeouts: 1\n".getBytes(StandardCharsets.UTF_8))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unusableTemplates")
    void anUnusableTemplateGeneratesAPolicyWithoutPermissions(String description, Resource template) throws Exception {
        initRemote(false);
        useTemplatePolicy(template);

        SandboxConfigurationDTO config = activationService.activate(exercise(ProgrammingLanguage.JAVA), "2.2.1", user);

        assertThat(config.status()).isEqualTo(SandboxStatus.CONFIGURED);
        // Each of the six kinds of resource access is listed, and none permits anything.
        Map<String, Object> permitted = permittedResourceAccesses(readPushed(TestRepositoryFiles.POLICY_FILE_NAME).orElseThrow());
        assertThat(permitted).hasSize(6).allSatisfy((kind, accesses) -> assertThat(accesses).isEqualTo(List.of()));
    }

    /**
     * @return the section {@code theFollowingResourceAccessesArePermitted} of a policy, as YAML reads it
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> permittedResourceAccesses(String policy) {
        Map<String, Object> root = new Yaml().load(policy);
        Map<String, Object> supervisedCode = (Map<String, Object>) root.get("regardingTheSupervisedCode");
        return (Map<String, Object>) supervisedCode.get("theFollowingResourceAccessesArePermitted");
    }

    private void pushPolicyAndVersion(String policy, String aresVersion) throws Exception {
        pushCheckoutChange(checkout -> {
            FileUtils.writeStringToFile(checkout.resolve(TestRepositoryFiles.POLICY_FILE_NAME).toFile(), policy, StandardCharsets.UTF_8);
            FileUtils.writeStringToFile(checkout.resolve("build.gradle").toFile(), "ext {\n    aresVersion = '" + aresVersion + "'\n}\n", StandardCharsets.UTF_8);
        });
    }

    private void assertPolicyNotRepairable(ThrowingCallable action) {
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(action).matches(exception -> "sandboxPolicyNotRepairable".equals(exception.getErrorKey()));
    }

    @Test
    void anInvalidPolicyFromTheHistoryIsNeitherPushedNorReplaced() throws Exception {
        pushPolicyAndVersion(PARTIAL_POLICY, "2.2.1");
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        int commitsBefore = pushedCommitCount();

        assertPolicyNotRepairable(() -> activationService.activate(exercise, "2.2.1", user));

        assertThat(pushedCommitCount()).isEqualTo(commitsBefore);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).isEmpty();
    }

    @Test
    void changingToTheVerifiedVersionIsRefusedIfAresWouldRefuseThePolicy() throws Exception {
        pushPolicyAndVersion(PARTIAL_POLICY, "2.3.0");
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        int commitsBefore = pushedCommitCount();

        assertPolicyNotRepairable(() -> activationService.updateFrameworkVersion(exercise, "2.2.1", user));
        assertPolicyNotRepairable(() -> activationService.activate(exercise, "2.2.1", user));

        assertThat(pushedCommitCount()).isEqualTo(commitsBefore);
        assertThat(readPushed("build.gradle")).hasValueSatisfying(content -> assertThat(content).contains("aresVersion = '2.3.0'"));
    }

    @Test
    void activatingWithAnotherVersionChecksThePolicyAgainstThatVersion() throws Exception {
        pushPolicyAndVersion(PARTIAL_POLICY, "2.2.1");
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        SandboxConfigurationDTO config = activationService.activate(exercise, "2.3.0", user);

        assertThat(config.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(readPushed("build.gradle")).hasValueSatisfying(content -> assertThat(content).contains("aresVersion = '2.3.0'"));
    }

    private static void assertVersionIncompatible(ThrowingCallable action) {
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(action).satisfies(exception -> {
            assertThat(exception.getErrorKey()).isEqualTo("sandboxVersionIncompatible");
            assertThat(exception.getBody().getProperties()).containsEntry("message", "error.sandboxVersionIncompatible");
            assertThat(exception.getMessage()).contains("2.2.1", TestRepositoryFiles.POLICY_FILE_NAME + ": " + UNKNOWN_BEHAVIOR_FIELD);
        });
    }

    @Test
    void pinningAVersionThatDoesNotAcceptAPolicyFieldIsRefusedAndNamesTheField() throws Exception {
        pushPolicyAndVersion(BEHAVIOR_POLICY, "2.3.0");
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        int commitsBefore = pushedCommitCount();

        assertVersionIncompatible(() -> activationService.updateFrameworkVersion(exercise, "2.2.1", user));
        assertVersionIncompatible(() -> activationService.activate(exercise, "2.2.1", user));

        assertThat(pushedCommitCount()).isEqualTo(commitsBefore);
        assertThat(readPushed("build.gradle")).hasValueSatisfying(content -> assertThat(content).contains("aresVersion = '2.3.0'"));
    }

    @Test
    void restoringAPolicyThatTheChosenVersionDoesNotAcceptIsRefused() throws Exception {
        pushPolicyAndVersion(BEHAVIOR_POLICY, "2.3.0");
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        int commitsBefore = pushedCommitCount();

        assertVersionIncompatible(() -> activationService.activate(exercise, "2.2.1", user));

        assertThat(pushedCommitCount()).isEqualTo(commitsBefore);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).isEmpty();
    }

    @Test
    void theConfigTellsWhichVersionsAcceptThePolicy() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        pushPolicyAndVersion(BEHAVIOR_POLICY, "2.3.0");
        assertThat(configurationService.getConfiguration(exercise).versionCompatibilities()).containsExactly(
                new SandboxConfigurationDTO.SandboxVersionCompatibilityDTO("2.3.0", CompatibilityVerdict.UNVERIFIED, List.of()),
                new SandboxConfigurationDTO.SandboxVersionCompatibilityDTO("2.2.1", CompatibilityVerdict.INCOMPATIBLE,
                        List.of(TestRepositoryFiles.POLICY_FILE_NAME + ": " + UNKNOWN_BEHAVIOR_FIELD)));

        pushPolicyAndVersion(CUSTOM_POLICY, "2.2.1");
        assertThat(configurationService.getConfiguration(exercise).versionCompatibilities()).containsExactly(
                new SandboxConfigurationDTO.SandboxVersionCompatibilityDTO("2.3.0", CompatibilityVerdict.UNVERIFIED, List.of()),
                new SandboxConfigurationDTO.SandboxVersionCompatibilityDTO("2.2.1", CompatibilityVerdict.COMPATIBLE, List.of()));

        activationService.deactivate(exercise, user);
        assertThat(configurationService.getConfiguration(exercise).versionCompatibilities()).isEmpty();
    }

    @Test
    void activatingAnActiveExerciseWithTheSameVersionCreatesNoCommit() throws Exception {
        activationService.activate(exercise(ProgrammingLanguage.JAVA), "2.2.1", user);

        assertThat(pushedCommitCount()).isEqualTo(1);
        verify(gitService, never()).pushCommitWithLease(any(Repository.class), anyString(), anyString(), anyString());
    }

    @Test
    void aPushThatFailsAfterTheServerTookItIsApplied() throws Exception {
        // The server takes the commit, but the answer to the push is lost, e.g. because the connection breaks.
        doAnswer(call -> {
            String remoteRef = "refs/heads/" + call.getArgument(2, String.class);
            try (Git git = new Git(call.getArgument(0, Repository.class))) {
                git.push().setRefSpecs(new RefSpec(call.getArgument(1, String.class) + ":" + remoteRef)).call();
            }
            throw new TransportException("Connection reset while reading the answer to the push");
        }).when(gitService).pushCommitWithLease(any(Repository.class), anyString(), anyString(), anyString());
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        // The change is saved, so it is neither a conflict nor a failed push, and its processing starts.
        assertThat(activationService.deactivate(exercise, user).status()).isEqualTo(SandboxStatus.INACTIVE);
        verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(pushedHead()), any(Repository.class), eq(user));
    }

    @Test
    void aPushThatFailsAfterTheServerTookItIsAppliedAlsoIfSomeonePushedOnTopOfItMeanwhile() throws Exception {
        // The server takes the commit, someone pushes on top of it, and only then is the lost answer to the push checked.
        doAnswer(call -> {
            String remoteRef = "refs/heads/" + call.getArgument(2, String.class);
            try (Git git = new Git(call.getArgument(0, Repository.class))) {
                git.push().setRefSpecs(new RefSpec(call.getArgument(1, String.class) + ":" + remoteRef)).call();
            }
            pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("README.md").toFile(), "Edited in the online editor", StandardCharsets.UTF_8));
            throw new TransportException("Connection reset while reading the answer to the push");
        }).when(gitService).pushCommitWithLease(any(Repository.class), anyString(), anyString(), anyString());
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        // The change is saved, so it is no conflict.
        assertThat(activationService.deactivate(exercise, user).status()).isEqualTo(SandboxStatus.INACTIVE);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).isEmpty();
        // The newer push is processed on its own; building the older commit could drop test cases that only the newer one has.
        verify(localVCPushProcessingService, never()).processNewPushWithoutVersion(any(), any(Repository.class), any());

        // If the processing of the newer push failed as well, a retry resumes the processing at the head, which contains the change.
        doNothing().when(gitService).pushCommitWithLease(any(Repository.class), anyString(), anyString(), anyString());
        activationService.deactivate(exercise, user);
        verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(pushedHead()), any(Repository.class), eq(user));
    }

    @Test
    void aConcurrentPushIsNeitherOverwrittenNorReportedAsApplied() throws Exception {
        pushConcurrentlyAfterCheckout = true;

        // A conflict, so the instructor can reload and try again, unlike after a failure of the push itself.
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> activationService.deactivate(exercise(ProgrammingLanguage.JAVA), user))
                .matches(exception -> "sandboxConcurrentChange".equals(exception.getErrorKey()));
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(CUSTOM_POLICY);
        assertThat(readPushed("README.md")).contains("Edited in the online editor");
    }

    @Test
    void temporaryCheckoutsAreDeleted() throws Exception {
        activationService.deactivate(exercise(ProgrammingLanguage.JAVA), user);

        try (var entries = Files.list(root)) {
            assertThat(entries.map(path -> path.getFileName().toString())).noneMatch(name -> name.startsWith("sandbox-"));
        }
    }

    @Test
    void updateFrameworkVersionPinsTheVersionInTheBuildFile() throws Exception {
        SandboxConfigurationDTO config = activationService.updateFrameworkVersion(exercise(ProgrammingLanguage.JAVA), "2.3.0", user);

        assertThat(config.frameworkVersion()).isEqualTo("2.3.0");
        assertThat(readPushed("build.gradle")).hasValueSatisfying(content -> assertThat(content).contains("aresVersion = '2.3.0'"));
    }

    @Test
    void updateFrameworkVersionIsRejectedWhileInactive() {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.updateFrameworkVersion(exercise, "2.3.0", user))
                .matches(exception -> "sandboxNotActive".equals(exception.getErrorKey()));
    }

    @Test
    void unsupportedFrameworkVersionIsRejectedBeforeTouchingTheRepository() {
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.activate(exercise(ProgrammingLanguage.JAVA), "9.9.9", user))
                .matches(exception -> "unsupportedFrameworkVersion".equals(exception.getErrorKey()));
        verifyNoInteractions(gitService, bareGitRepositoryService);
    }

    @Test
    void nonJavaExercisesAreRejectedBeforeTouchingTheRepository() {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.PYTHON);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.activate(exercise, "2.2.1", user))
                .matches(exception -> "onlyJavaSupported".equals(exception.getErrorKey()));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "onlyJavaSupported".equals(exception.getErrorKey()));
        assertThat(configurationService.getConfiguration(exercise).status()).isEqualTo(SandboxStatus.INACTIVE);
        verifyNoInteractions(gitService, bareGitRepositoryService);
    }

    @Test
    void aChangeRunsThePushProcessingOfTheTestsRepository() throws Exception {
        activationService.deactivate(exercise(ProgrammingLanguage.JAVA), user);

        String pushedHead = pushedHead();
        // The processing derives the exercise and the repository type from the location of the repository, so it gets the bare one on the server.
        verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(pushedHead), argThat(repository -> remote.toFile().equals(repository.getDirectory())), eq(user));
    }

    @Test
    void aRetryResumesTheProcessingOfAChangeWhoseProcessingFailed() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());

        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "sandboxProcessingFailed".equals(exception.getErrorKey()));
        String pushedHead = pushedHead();
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).isEmpty();

        // The retry finds nothing left to change, but the pushed change has not been processed yet.
        processingSchedulesTheBuilds();
        SandboxConfigurationDTO config = activationService.deactivate(exercise, user);

        assertThat(config.status()).isEqualTo(SandboxStatus.INACTIVE);
        assertThat(pushedHead()).isEqualTo(pushedHead);
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(eq(pushedHead), any(Repository.class), eq(user));
    }

    @Test
    void resumingTheProcessingOfASavedChangeChangesNothingThatAnotherEditorSavedSince() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "sandboxProcessingFailed".equals(exception.getErrorKey()));
        // Another editor changes the tests repository before the first one resumes the processing of the deactivation.
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("README.md").toFile(), "Edited by another editor", StandardCharsets.UTF_8));
        String headBefore = pushedHead();
        int commitsBefore = pushedCommitCount();
        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());

        SandboxConfigurationDTO config = activationService.resumeProcessing(exercise, user);

        // Nothing is written again; the processing runs at the head, which holds the deactivation.
        assertThat(pushedCommitCount()).isEqualTo(commitsBefore);
        assertThat(pushedHead()).isEqualTo(headBefore);
        assertThat(readPushed("README.md")).contains("Edited by another editor");
        assertThat(config.status()).isEqualTo(SandboxStatus.INACTIVE);
        verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(headBefore), any(Repository.class), eq(user));
    }

    @Test
    void aRetryResumesAProcessingThatFailedAfterSavingTheSubmission() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        // The processing saves the solution submission and then fails, e.g. while triggering the builds.
        Set<String> submittedCommits = ConcurrentHashMap.newKeySet();
        when(programmingSubmissionRepository.existsByParticipationIdAndCommitHash(eq(SOLUTION_PARTICIPATION_ID), anyString()))
                .thenAnswer(call -> submittedCommits.contains(call.getArgument(1, String.class)));
        doAnswer(call -> {
            submittedCommits.add(call.getArgument(0, String.class));
            throw new VersionControlException("Build trigger failed");
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());

        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "sandboxProcessingFailed".equals(exception.getErrorKey()));
        String pushedHead = pushedHead();
        assertThat(submittedCommits).containsExactly(pushedHead);

        // Although the submission exists, the processing did not complete, so the retry resumes it.
        processingSchedulesTheBuilds();
        activationService.deactivate(exercise, user);
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(eq(pushedHead), any(Repository.class), eq(user));

        // Once the processing has completed, a further retry does not process the change again.
        activationService.deactivate(exercise, user);
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
    }

    @Test
    void aRejectedCompetingChangeKeepsTheRetryOfThePushedChange() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        Set<String> submittedCommits = ConcurrentHashMap.newKeySet();
        when(programmingSubmissionRepository.existsByParticipationIdAndCommitHash(eq(SOLUTION_PARTICIPATION_ID), anyString()))
                .thenAnswer(call -> submittedCommits.contains(call.getArgument(1, String.class)));
        AtomicBoolean failProcessing = new AtomicBoolean(true);
        doAnswer(call -> {
            submittedCommits.add(call.getArgument(0, String.class));
            if (failProcessing.get()) {
                throw new VersionControlException("Build trigger failed");
            }
            return null;
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());

        // Instructor B checks out the repository. Before B pushes, instructor A pushes a change whose processing fails after saving the submission.
        afterNextCheckout = () -> assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "sandboxProcessingFailed".equals(exception.getErrorKey()));
        // B's push is rejected, because its checkout no longer matches the repository.
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> activationService.updateFrameworkVersion(exercise, "2.3.0", user))
                .matches(exception -> "sandboxConcurrentChange".equals(exception.getErrorKey()));
        String pushedHead = pushedHead();
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).isEmpty();
        assertThat(submittedCommits).containsExactly(pushedHead);

        // The rejected change of B has not replaced the pending entry of A, so the retry resumes the processing of A.
        failProcessing.set(false);
        activationService.deactivate(exercise, user);
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(eq(pushedHead), any(Repository.class), eq(user));
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
    }

    @Test
    void aRetryResumesTheProcessingAtTheHeadIfTheCommitsAfterTheChangeWereNotProcessedEither() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user));
        // Someone pushes on top of the change, and the processing of that commit fails, too.
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("README.md").toFile(), "An unrelated change\n", StandardCharsets.UTF_8));
        String later = pushedHead();

        // The processing of the head builds the change as well.
        processingSchedulesTheBuilds();
        activationService.deactivate(exercise, user);
        verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(later), any(Repository.class), eq(user));

        // Once it has completed, a further retry processes nothing.
        activationService.deactivate(exercise, user);
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
    }

    @Test
    void aRetryReturnsTheConfigurationOfTheHeadItProcessedAfterAConcurrentPush() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user));
        processingSchedulesTheBuilds();
        // Right after the retry checked out the repository, someone pins Ares 2.3.0 instead of 2.2.1, and the processing of that push fails, too.
        afterNextCheckout = () -> {
            try {
                pushCheckoutChange(
                        checkout -> FileUtils.writeStringToFile(checkout.resolve("build.gradle").toFile(), "ext {\n    aresVersion = '2.3.0'\n}\n", StandardCharsets.UTF_8));
            }
            catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };

        SandboxConfigurationDTO config = activationService.deactivate(exercise, user);
        String later = pushedHead();

        // The retry processed the newer head, so it describes that head, not the checkout it started from.
        verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(later), any(Repository.class), eq(user));
        assertThat(config.frameworkVersion()).isEqualTo("2.3.0").isEqualTo(configurationService.getConfiguration(exercise).frameworkVersion());
        assertThat(config.status()).isEqualTo(SandboxStatus.INACTIVE);
    }

    @Test
    void aChangeReturnsTheConfigurationOfTheHeadIfSomeonePushedOnTopOfIt() throws Exception {
        // The server takes the deactivation, and right after, before the change gets the lease of the processing, someone pins Ares 2.3.0 instead of 2.2.1.
        doAnswer(call -> {
            String remoteRef = "refs/heads/" + call.getArgument(2, String.class);
            try (Git git = new Git(call.getArgument(0, Repository.class))) {
                git.push().setRefSpecs(new RefSpec(call.getArgument(1, String.class) + ":" + remoteRef)).call();
            }
            pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("build.gradle").toFile(), "ext {\n    aresVersion = '2.3.0'\n}\n", StandardCharsets.UTF_8));
            return null;
        }).when(gitService).pushCommitWithLease(any(Repository.class), anyString(), anyString(), anyString());
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        SandboxConfigurationDTO config = activationService.deactivate(exercise, user);

        // The newer push is processed on its own, and the answer describes the repository as it is now, with the change and the newer pin.
        verify(localVCPushProcessingService, never()).processNewPushWithoutVersion(any(), any(Repository.class), any());
        assertThat(config.frameworkVersion()).isEqualTo("2.3.0").isEqualTo(configurationService.getConfiguration(exercise).frameworkVersion());
        assertThat(config.status()).isEqualTo(SandboxStatus.INACTIVE);
    }

    @Test
    void aRetryResumesAPendingChangeAlthoughTheProcessingOfALaterCommitSavedItsSubmission() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user));
        // Someone pushes on top of the change. The processing of that commit saves its submission and then fails to trigger the builds, too.
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("README.md").toFile(), "An unrelated change\n", StandardCharsets.UTF_8));
        String later = pushedHead();
        when(programmingSubmissionRepository.existsByParticipationIdAndCommitHash(SOLUTION_PARTICIPATION_ID, later)).thenReturn(true);

        // The submission of the later commit does not prove that its builds were triggered, so the retry resumes the processing at the head.
        processingSchedulesTheBuilds();
        activationService.deactivate(exercise, user);
        verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(later), any(Repository.class), eq(user));

        // Once it has completed, a further retry processes nothing.
        activationService.deactivate(exercise, user);
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
    }

    @Test
    void aRetryResumesAChangeThatOthersPushedOnTopOfAlthoughItsPendingEntryIsGone() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user));
        // Someone pushes on top of the change, whose processing fails as well, and the pending entry is lost with a restart of all nodes.
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("README.md").toFile(), "An unrelated change\n", StandardCharsets.UTF_8));
        String later = pushedHead();
        distributedDataProvider.getExpiringMap("sandboxPendingProcessing", Duration.ofDays(7)).clear();

        // Nothing built the change, so the retry processes the head, which contains it.
        processingSchedulesTheBuilds();
        activationService.deactivate(exercise, user);
        verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(later), any(Repository.class), eq(user));
    }

    @Test
    void aRetryProcessesNothingOnceAPushSinceItsCheckoutWasProcessed() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user));
        String sandboxCommit = pushedHead();
        processingSchedulesTheBuilds();
        // The retry checks out the repository; right after, someone pushes on top of it, and that push is processed, which builds the change as well.
        when(programmingSubmissionRepository.existsResultForParticipationAndCommitHash(eq(SOLUTION_PARTICIPATION_ID), anyString()))
                .thenAnswer(call -> !call.getArgument(1, String.class).equals(sandboxCommit));
        AtomicBoolean pushed = new AtomicBoolean();
        when(gitService.getLocalHeadHash(any(Repository.class))).thenAnswer(call -> {
            String checkedOut = call.getArgument(0, Repository.class).resolve("HEAD").name();
            if (!pushed.getAndSet(true)) {
                pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("README.md").toFile(), "An unrelated change\n", StandardCharsets.UTF_8));
            }
            return checkedOut;
        });

        activationService.deactivate(exercise, user);
        String later = pushedHead();

        // The head of the server has a result, so neither the old nor the new head is processed again.
        verify(localVCPushProcessingService, never()).processNewPushWithoutVersion(eq(later), any(Repository.class), any());
        verify(localVCPushProcessingService, times(1)).processNewPushWithoutVersion(eq(sandboxCommit), any(Repository.class), any());
    }

    @Test
    void aRepeatedActionDoesNotProcessAnAlreadyProcessedChangeAgain() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        when(programmingSubmissionRepository.existsByParticipationIdAndCommitHash(SOLUTION_PARTICIPATION_ID, pushedHead())).thenReturn(true);

        activationService.deactivate(exercise, user);

        verify(localVCPushProcessingService, times(1)).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
    }

    /** Lets the push processing return normally, which queues the builds of the commit it processes. */
    private void processingSchedulesTheBuilds() throws Exception {
        doAnswer(call -> {
            scheduledCommits.add(call.getArgument(0, String.class));
            return null;
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
    }

    @Test
    void aChangeWhoseProcessingFailedAfterItQueuedTheBuildsIsSavedAndNotProcessedAgain() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        // The processing queues the build of the solution and fails afterwards, e.g. while it records the docker image.
        doAnswer(call -> {
            scheduledCommits.add(call.getArgument(0, String.class));
            throw new VersionControlException("Recording the docker image failed");
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());

        SandboxConfigurationDTO config = activationService.deactivate(exercise, user);

        assertThat(config.status()).isEqualTo(SandboxStatus.INACTIVE);
        // A retry does not queue the builds a second time.
        activationService.deactivate(exercise, user);
        verify(localVCPushProcessingService, times(1)).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
    }

    @Test
    void aRetryDuringTheProcessingOfTheChangeWaitsForItAndDoesNotProcessTheChangeAgain() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        // The processing of the change is held up before it queues the builds, e.g. while it waits for the database.
        CountDownLatch processing = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        doAnswer(call -> {
            if (calls.incrementAndGet() == 1) {
                processing.countDown();
                assertThat(release.await(30, TimeUnit.SECONDS)).isTrue();
            }
            scheduledCommits.add(call.getArgument(0, String.class));
            return null;
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> change = executor.submit(() -> activationService.deactivate(exercise, user));
            assertThat(processing.await(30, TimeUnit.SECONDS)).isTrue();
            // The instructor retries, e.g. after the request timed out in the client; the change is pushed already, so the retry finds nothing to commit.
            Future<?> retry = executor.submit(() -> activationService.deactivate(exercise, user));
            Thread.sleep(300);
            release.countDown();
            change.get(30, TimeUnit.SECONDS);
            retry.get(30, TimeUnit.SECONDS);
        }
        finally {
            release.countDown();
            executor.shutdownNow();
        }

        verify(localVCPushProcessingService, times(1)).processNewPushWithoutVersion(eq(pushedHead()), any(Repository.class), eq(user));
    }

    @Test
    void aRetryResumesAProcessingThatSavedTheSubmissionAlthoughItsPendingEntryIsGone() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        // The processing saves the solution submission and fails before it queues the builds.
        Set<String> submittedCommits = ConcurrentHashMap.newKeySet();
        when(programmingSubmissionRepository.existsByParticipationIdAndCommitHash(eq(SOLUTION_PARTICIPATION_ID), anyString()))
                .thenAnswer(call -> submittedCommits.contains(call.getArgument(1, String.class)));
        doAnswer(call -> {
            submittedCommits.add(call.getArgument(0, String.class));
            throw new VersionControlException("Reading the head of the solution failed");
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "sandboxProcessingFailed".equals(exception.getErrorKey()));
        String pushedHead = pushedHead();
        // The pending entry expired or was lost with a restart of all nodes.
        distributedDataProvider.getExpiringMap("sandboxPendingProcessing", Duration.ofDays(7)).clear();

        // The submission does not show that the builds were queued, so the retry resumes the processing.
        processingSchedulesTheBuilds();
        activationService.deactivate(exercise, user);
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(eq(pushedHead), any(Repository.class), eq(user));
    }

    @Test
    void aRetryBuildsTheHeadIfAChangeThatOthersPushedOnTopOfWasNeverBuiltAndItsPendingEntryIsGone() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "sandboxProcessingFailed".equals(exception.getErrorKey()));
        // Someone pushes on top of the change, and the processing of that push fails, too, so nothing built the change. Then the pending entry is lost.
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("README.md").toFile(), "Edited in the online editor", StandardCharsets.UTF_8));
        distributedDataProvider.getExpiringMap("sandboxPendingProcessing", Duration.ofDays(7)).clear();

        processingSchedulesTheBuilds();
        activationService.deactivate(exercise, user);

        // The retry builds the head, which holds the change.
        verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(pushedHead()), any(Repository.class), eq(user));
    }

    @Test
    void aChangeWhoseVersionCouldNotBeCreatedStartsNoBuildsAndIsResumedByARetry() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        doThrow(new IllegalStateException("Could not save the exercise version")).when(localVCPushProcessingService).createExerciseVersionOfPush(anyString(), any(Repository.class),
                any());

        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "sandboxProcessingFailed".equals(exception.getErrorKey()));
        String pushedHead = pushedHead();
        verify(localVCPushProcessingService, never()).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
        // The results are marked as outdated all the same, since the tests changed.
        InOrder marked = inOrder(localVCPushProcessingService);
        marked.verify(localVCPushProcessingService).markResultsOutdatedByTestsPush(any(Repository.class));
        marked.verify(localVCPushProcessingService).createExerciseVersionOfPush(eq(pushedHead), any(Repository.class), eq(user));

        // Once the version can be created, the retry creates it and then starts the builds.
        clearInvocations(localVCPushProcessingService);
        doNothing().when(localVCPushProcessingService).createExerciseVersionOfPush(anyString(), any(Repository.class), any());
        processingSchedulesTheBuilds();
        activationService.deactivate(exercise, user);
        InOrder inOrder = inOrder(localVCPushProcessingService);
        inOrder.verify(localVCPushProcessingService).createExerciseVersionOfPush(eq(pushedHead), any(Repository.class), eq(user));
        inOrder.verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(pushedHead), any(Repository.class), eq(user));
    }

    @Test
    void aRetryDoesNotProcessASuccessorPushedAfterItCreatedTheVersionOfTheHead() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "sandboxProcessingFailed".equals(exception.getErrorKey()));
        String change = pushedHead();
        // Once the retry created the version of the change, another save pushes a successor and stops before it creates the version of the successor.
        AtomicBoolean pushSuccessor = new AtomicBoolean(true);
        doAnswer(call -> {
            if (pushSuccessor.getAndSet(false)) {
                pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("README.md").toFile(), "Saved by another editor", StandardCharsets.UTF_8));
            }
            return null;
        }).when(localVCPushProcessingService).createExerciseVersionOfPush(eq(change), any(Repository.class), any());
        processingSchedulesTheBuilds();

        // The retry does not process the successor, whose version it did not create, and asks for another retry.
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "sandboxProcessingFailed".equals(exception.getErrorKey()));
        String successor = pushedHead();
        assertThat(successor).isNotEqualTo(change);
        verify(localVCPushProcessingService, never()).processNewPushWithoutVersion(eq(successor), any(Repository.class), any());

        // The next retry creates the version of the successor before it processes it.
        activationService.deactivate(exercise, user);
        InOrder inOrder = inOrder(localVCPushProcessingService);
        inOrder.verify(localVCPushProcessingService).createExerciseVersionOfPush(eq(successor), any(Repository.class), eq(user));
        inOrder.verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(successor), any(Repository.class), eq(user));
    }

    @Test
    void aRepeatedActionDoesNotProcessAChangeWhoseBuildsHaveAResultAlthoughTheirBuildJobsAreGone() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        // The build jobs were cleaned up; the results of the builds remain.
        scheduledCommits.clear();
        when(programmingSubmissionRepository.existsResultForParticipationAndCommitHash(SOLUTION_PARTICIPATION_ID, pushedHead())).thenReturn(true);

        activationService.deactivate(exercise, user);

        verify(localVCPushProcessingService, times(1)).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
    }

    @Test
    void aRepeatedActionDoesNotProcessAChangeAgainWhoseBuildsLeftNoLocalTrace() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        // With Jenkins, the processing only asks Jenkins to build: no build job and no result exist until Jenkins reports back.
        doAnswer(_ -> null).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
        activationService.deactivate(exercise, user);

        activationService.deactivate(exercise, user);

        verify(localVCPushProcessingService, times(1)).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
    }

    @Test
    void aBuildJobThatWasSavedButNeverQueuedDoesNotCountAsQueued() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        // LocalCI saves the build job as QUEUED before it adds it to the queue, and adding it fails.
        doAnswer(call -> {
            savedButNotQueuedCommits.add(call.getArgument(0, String.class));
            throw new VersionControlException("Adding the build job to the queue failed");
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());

        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "sandboxProcessingFailed".equals(exception.getErrorKey()));

        // The retry resumes the processing instead of taking the saved job for a queued one.
        processingSchedulesTheBuilds();
        activationService.deactivate(exercise, user);
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(eq(pushedHead()), any(Repository.class), eq(user));
    }

    @Test
    void aChangeWhoseBuildJobIsInTheQueueIsNotProcessedAgainAfterTheProcessingFailed() throws Exception {
        DistributedDataAccessService queue = mock(DistributedDataAccessService.class);
        distributedDataAccess = Optional.of(queue);
        activationService = createService("2.3.0", "2.2.1").activation();
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        // The build job reached the queue, and the processing failed afterwards; no agent has taken the job yet, so it is still saved as QUEUED.
        doAnswer(call -> {
            String commit = call.getArgument(0, String.class);
            savedButNotQueuedCommits.add(commit);
            BuildJobQueueItem queued = mock(BuildJobQueueItem.class);
            when(queued.buildConfig()).thenReturn(mock(BuildConfig.class));
            when(queued.buildConfig().commitHashToBuild()).thenReturn(commit);
            when(queue.getQueuedJobsForParticipation(SOLUTION_PARTICIPATION_ID)).thenReturn(List.of(queued));
            throw new VersionControlException("Recording the docker image failed");
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());

        SandboxConfigurationDTO config = activationService.deactivate(exercise, user);

        assertThat(config.status()).isEqualTo(SandboxStatus.INACTIVE);
        activationService.deactivate(exercise, user);
        verify(localVCPushProcessingService, times(1)).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
    }

    @Test
    void aBuildJobThatAnAgentIsTakingFromTheQueueCountsAsQueued() throws Exception {
        DistributedDataAccessService queue = mock(DistributedDataAccessService.class);
        distributedDataAccess = Optional.of(queue);
        activationService = createService("2.3.0", "2.2.1").activation();
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        // The job reached the queue, and the processing failed afterwards. When the retry looks, an agent has taken the job out of the queue, but has not yet
        // added it to the jobs in processing; a moment later it has.
        doAnswer(call -> {
            String commit = call.getArgument(0, String.class);
            savedButNotQueuedCommits.add(commit);
            BuildJobQueueItem processing = mock(BuildJobQueueItem.class);
            when(processing.buildConfig()).thenReturn(mock(BuildConfig.class));
            when(processing.buildConfig().commitHashToBuild()).thenReturn(commit);
            when(queue.getQueuedJobsForParticipation(SOLUTION_PARTICIPATION_ID)).thenReturn(List.of());
            when(queue.getProcessingJobsForParticipation(SOLUTION_PARTICIPATION_ID)).thenReturn(List.of(), List.of(processing));
            throw new VersionControlException("Recording the docker image failed");
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());

        activationService.deactivate(exercise, user);
        activationService.deactivate(exercise, user);

        verify(localVCPushProcessingService, times(1)).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
    }

    @Test
    void aWaitForTheQueueThatIsInterruptedDoesNotCountANeverQueuedJobAsQueued() throws Exception {
        DistributedDataAccessService queue = mock(DistributedDataAccessService.class);
        distributedDataAccess = Optional.of(queue);
        activationService = createService("2.3.0", "2.2.1").activation();
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        // LocalCI saves the build job, but it never reaches the queue, and the wait for a job in the handoff between the queue and the jobs in processing is
        // interrupted.
        doAnswer(call -> savedButNotQueuedCommits.add(call.getArgument(0, String.class))).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(),
                any(Repository.class), any());
        when(queue.getQueuedJobsForParticipation(SOLUTION_PARTICIPATION_ID)).thenReturn(List.of());
        when(queue.getProcessingJobsForParticipation(SOLUTION_PARTICIPATION_ID)).thenAnswer(_ -> {
            Thread.currentThread().interrupt();
            return List.of();
        });

        try {
            // The builds were never queued, so the change stays unprocessed and a retry can start them.
            assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                    .matches(exception -> "sandboxProcessingFailed".equals(exception.getErrorKey()));
        }
        finally {
            // The interruption of this thread was only a means of the test.
            Thread.interrupted();
        }
    }

    @Test
    void theSandboxIsNotChangedAfterTheCourseEnded() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        Course course = new Course();
        course.setEndDate(ZonedDateTime.now().minusDays(1));
        when(exercise.getCourseViaExerciseGroupOrCourseMember()).thenReturn(course);
        String head = pushedHead();

        // Like a push to the tests repository, the change is refused until the end date of the course is extended.
        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> activationService.deactivate(exercise, user));
        assertThat(pushedHead()).isEqualTo(head);
        verifyNoInteractions(localVCPushProcessingService);

        course.setEndDate(ZonedDateTime.now().plusDays(1));
        assertThat(activationService.deactivate(exercise, user).status()).isEqualTo(SandboxStatus.INACTIVE);
    }

    @Test
    void aChangeWhoseBuildLocalCiSkippedIsProcessedAgainOnRetry() throws Exception {
        DistributedDataAccessService queue = mock(DistributedDataAccessService.class);
        distributedDataAccess = Optional.of(queue);
        activationService = createService("2.3.0", "2.2.1").activation();
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        // The processing returns, but LocalCI skipped the build, e.g. because the head of the solution repository was not available, so no job was queued.
        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
        when(queue.getQueuedJobsForParticipation(SOLUTION_PARTICIPATION_ID)).thenReturn(List.of());
        when(queue.getProcessingJobsForParticipation(SOLUTION_PARTICIPATION_ID)).thenReturn(List.of());

        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "sandboxProcessingFailed".equals(exception.getErrorKey()));

        // The retry starts the builds of the saved change, which LocalCI now queues.
        doAnswer(call -> {
            BuildJobQueueItem queued = mock(BuildJobQueueItem.class);
            when(queued.buildConfig()).thenReturn(mock(BuildConfig.class));
            when(queued.buildConfig().commitHashToBuild()).thenReturn(call.getArgument(0, String.class));
            when(queue.getQueuedJobsForParticipation(SOLUTION_PARTICIPATION_ID)).thenReturn(List.of(queued));
            return null;
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(Repository.class), any());
        assertThat(activationService.deactivate(exercise, user).status()).isEqualTo(SandboxStatus.INACTIVE);
        activationService.deactivate(exercise, user);
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(eq(pushedHead()), any(Repository.class), eq(user));
    }

    private String pushedHead() throws IOException {
        try (Git git = Git.open(remote.toFile())) {
            return git.getRepository().resolve("refs/heads/main").name();
        }
    }

    @Test
    void anUnchangedRepositoryIsNotProcessed() {
        activationService.activate(exercise(ProgrammingLanguage.JAVA), "2.2.1", user);

        verifyNoInteractions(localVCPushProcessingService);
    }

    private static final String SECOND_TEST_CLASS = TEST_CLASS.replace("SortingTest", "ClassTest");

    private static final String NEW_TEST_CLASS = TEST_CLASS.replace("SortingTest", "NewTest");

    @Test
    void aDeliberatelyDisabledTestClassStaysDisabledAcrossADeactivateActivateCycle() throws Exception {
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/ClassTest.java").toFile(),
                SECOND_TEST_CLASS.replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION), StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        SandboxConfigurationDTO mixed = configurationService.getConfiguration(exercise);
        assertThat(mixed.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(mixed.disabledTestClasses()).containsExactly("de.example.ClassTest");

        activationService.deactivate(exercise, user);
        // A test class added while the framework is off runs with the sandbox once it is activated again.
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/NewTest.java").toFile(),
                NEW_TEST_CLASS.replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION), StandardCharsets.UTF_8));
        SandboxConfigurationDTO config = activationService.activate(exercise, "2.2.1", user);

        assertThat(config.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(config.disabledTestClasses()).containsExactly("de.example.ClassTest");
        assertThat(readPushed("test/de/example/SortingTest.java")).contains(TEST_CLASS);
        assertThat(readPushed("test/de/example/NewTest.java")).contains(NEW_TEST_CLASS);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME))
                .contains(CUSTOM_POLICY.replace("    - \"de.example.SortingTest\"\n", "    - \"de.example.SortingTest\"\n    - \"de.example.NewTest\"\n"));
    }

    @Test
    void addingTheDiscoveredTestClassesListsTheMissingOnesOnceAndKeepsEveryEntry() throws Exception {
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/NewTest.java").toFile(), NEW_TEST_CLASS, StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        assertThat(configurationService.getConfiguration(exercise).policyFiles()).singleElement()
                .satisfies(policyFile -> assertThat(policyFile.missingTestClasses()).containsExactly("de.example.NewTest"));
        int commitsBefore = pushedCommitCount();

        SandboxConfigurationDTO config = activationService.addMissingTestClasses(exercise, user);

        assertThat(config.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(config.policyFiles()).singleElement().satisfies(policyFile -> assertThat(policyFile.missingTestClasses()).isEmpty());
        assertThat(pushedCommitCount()).isEqualTo(commitsBefore + 1);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME))
                .contains(CUSTOM_POLICY.replace("    - \"de.example.SortingTest\"\n", "    - \"de.example.SortingTest\"\n    - \"de.example.NewTest\"\n"));

        // Nothing is missing any more, so a second run changes nothing.
        activationService.addMissingTestClasses(exercise, user);
        assertThat(pushedCommitCount()).isEqualTo(commitsBefore + 1);
    }

    @Test
    void addingTheDiscoveredTestClassesKeepsACommentBehindTheSectionHeader() throws Exception {
        String policy = CUSTOM_POLICY.replace("regardingTheSupervisedCode:\n", "regardingTheSupervisedCode: # sandbox settings\n");
        pushPolicyAndVersion(policy, "2.2.1");
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/NewTest.java").toFile(), NEW_TEST_CLASS, StandardCharsets.UTF_8));
        int commitsBefore = pushedCommitCount();

        activationService.addMissingTestClasses(exercise(ProgrammingLanguage.JAVA), user);

        assertThat(pushedCommitCount()).isEqualTo(commitsBefore + 1);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME))
                .contains(policy.replace("    - \"de.example.SortingTest\"\n", "    - \"de.example.SortingTest\"\n    - \"de.example.NewTest\"\n"));
    }

    @Test
    void addingTheDiscoveredTestClassesFailsInsteadOfReportingSuccessWhenTheListCannotBeRewritten() throws Exception {
        // A flow list over several lines is valid YAML, but Artemis does not rewrite it.
        String policy = CUSTOM_POLICY.replace("  theFollowingClassesAreTestClasses:\n    - \"de.example.SortingTest\"\n",
                "  theFollowingClassesAreTestClasses: [\"de.example.SortingTest\",\n    \"de.example.OtherTest\"]\n");
        pushPolicyAndVersion(policy, "2.2.1");
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/NewTest.java").toFile(), NEW_TEST_CLASS, StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        assertThat(configurationService.getConfiguration(exercise).policyFiles()).singleElement()
                .satisfies(policyFile -> assertThat(policyFile.missingTestClasses()).containsExactly("de.example.NewTest"));
        int commitsBefore = pushedCommitCount();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.addMissingTestClasses(exercise, user))
                .matches(exception -> "sandboxTestClassesNotAdded".equals(exception.getErrorKey()));
        assertThat(pushedCommitCount()).isEqualTo(commitsBefore);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(policy);
    }

    @Test
    void addingTheDiscoveredTestClassesFailsIfTheListOfTestClassesCannotBeLocated() throws Exception {
        String policy = CUSTOM_POLICY.replace("  theFollowingClassesAreTestClasses:\n    - \"de.example.SortingTest\"\n", "  theFollowingClassesAreTestClasses: [42]\n");
        pushPolicyAndVersion(policy, "2.3.0");
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        assertThat(configurationService.getConfiguration(exercise).policyFiles()).singleElement()
                .satisfies(policyFile -> assertThat(policyFile.problem()).isEqualTo(PolicyFileProblem.TEST_CLASS_LIST_NOT_FOUND));
        int commitsBefore = pushedCommitCount();

        // Reporting success would change nothing, and the same request would report success again.
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.addMissingTestClasses(exercise, user))
                .matches(exception -> "sandboxTestClassesNotAdded".equals(exception.getErrorKey()));
        assertThat(pushedCommitCount()).isEqualTo(commitsBefore);
    }

    @Test
    void addingTestClassesToAPolicyThatWouldBecomeTooLargeNamesThePolicyInTheTranslation() throws Exception {
        // Text outside ASCII takes two bytes per character, so the policy is below the limit in characters but reaches it in bytes with the new class.
        String policy = CUSTOM_POLICY + "# " + "ä".repeat((SecurityPolicyYaml.MAX_POLICY_SIZE - CUSTOM_POLICY.getBytes(StandardCharsets.UTF_8).length - 13) / 2) + "\n";
        pushPolicyAndVersion(policy, "2.2.1");
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/NewTest.java").toFile(), NEW_TEST_CLASS, StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        int commitsBefore = pushedCommitCount();

        // The translation names the policy, as the message in English does.
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.addMissingTestClasses(exercise, user))
                .matches(exception -> "sandboxPolicyTooLarge".equals(exception.getErrorKey()))
                .matches(exception -> Map.of("path", TestRepositoryFiles.POLICY_FILE_NAME).equals(exception.getBody().getProperties().get("params")));
        assertThat(pushedCommitCount()).isEqualTo(commitsBefore);
    }

    @Test
    void aDeactivationIsRefusedIfATestSourceIsTooLargeToSwitchOff() throws Exception {
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/LargeTest.java").toFile(),
                NEW_TEST_CLASS.replace("NewTest", "LargeTest") + "// " + "x".repeat(1024 * 1024) + "\n", StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        int commitsBefore = pushedCommitCount();

        // Artemis cannot read the large test, so it does not manage the repository; deleting the shared policy would leave its annotation pointing to the
        // deleted file.
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "sandboxUnsupportedRepository".equals(exception.getErrorKey()));
        assertThat(pushedCommitCount()).isEqualTo(commitsBefore);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(CUSTOM_POLICY);
    }

    @Test
    void reactivationRefusesToRestoreAnOlderPolicyIfTheLastOneCannotBeRead() throws Exception {
        // The last policy is above the size limit and was then deleted; restoring the one before it would drop what the instructor changed since.
        pushPolicyAndVersion(CUSTOM_POLICY + "#" + "x".repeat(300 * 1024) + "\n", "2.2.1");
        pushCheckoutChange(checkout -> Files.delete(checkout.resolve(TestRepositoryFiles.POLICY_FILE_NAME)));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        int commitsBefore = pushedCommitCount();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.activate(exercise, "2.2.1", user))
                .matches(exception -> "sandboxPreviousPolicyUnreadable".equals(exception.getErrorKey()));
        assertThat(pushedCommitCount()).isEqualTo(commitsBefore);
    }

    @Test
    void reactivationFailsInsteadOfLeavingANewTestClassOutOfAPolicyThatCannotBeRewritten() throws Exception {
        // A flow list over several lines is valid YAML, but Artemis does not rewrite it.
        String policy = CUSTOM_POLICY.replace("  theFollowingClassesAreTestClasses:\n    - \"de.example.SortingTest\"\n",
                "  theFollowingClassesAreTestClasses: [\"de.example.SortingTest\",\n    \"de.example.OtherTest\"]\n");
        pushPolicyAndVersion(policy, "2.2.1");
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        // The new class is written while the sandbox is off, so reactivating switches its annotation on.
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/NewTest.java").toFile(),
                NEW_TEST_CLASS.replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION), StandardCharsets.UTF_8));
        int commitsBefore = pushedCommitCount();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.activate(exercise, "2.2.1", user))
                .matches(exception -> "sandboxTestClassesNotAdded".equals(exception.getErrorKey()));
        assertThat(pushedCommitCount()).isEqualTo(commitsBefore);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).isEmpty();
        assertThat(configurationService.getConfiguration(exercise).status()).isEqualTo(SandboxStatus.INACTIVE);
    }

    @Test
    void addingTheDiscoveredTestClassesIsRejectedWhileInactive() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        int commitsBefore = pushedCommitCount();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.addMissingTestClasses(exercise, user))
                .matches(exception -> "sandboxNotActive".equals(exception.getErrorKey()));
        assertThat(pushedCommitCount()).isEqualTo(commitsBefore);
    }

    @Test
    void aMissingPolicyFileIsReportedAsMisconfiguredAndRepairedWithoutTouchingTheAnnotations() throws Exception {
        pushCheckoutChange(checkout -> {
            FileUtils.writeStringToFile(checkout.resolve("test/de/example/ClassTest.java").toFile(),
                    SECOND_TEST_CLASS.replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION), StandardCharsets.UTF_8);
            Files.delete(checkout.resolve(TestRepositoryFiles.POLICY_FILE_NAME));
        });
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        SandboxConfigurationDTO misconfigured = configurationService.getConfiguration(exercise);
        assertThat(misconfigured.status()).isEqualTo(SandboxStatus.MISCONFIGURED);
        assertThat(misconfigured.policyFiles()).singleElement().satisfies(policyFile -> {
            assertThat(policyFile.policyPath()).isEqualTo(TestRepositoryFiles.POLICY_FILE_NAME);
            assertThat(policyFile.problem()).isEqualTo(PolicyFileProblem.MISSING);
            assertThat(policyFile.referencedBy()).containsExactly("de.example.SortingTest");
        });

        SandboxConfigurationDTO repaired = activationService.activate(exercise, "2.2.1", user);

        assertThat(repaired.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(repaired.disabledTestClasses()).containsExactly("de.example.ClassTest");
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(CUSTOM_POLICY);
    }

    @Test
    void deactivatingAnInactiveExerciseCreatesNoCommit() throws Exception {
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        String headAfterFirstDeactivation = pushedHead();

        assertThat(activationService.deactivate(exercise, user).status()).isEqualTo(SandboxStatus.INACTIVE);
        assertThat(pushedHead()).isEqualTo(headAfterFirstDeactivation);
    }

    @Test
    void aDeactivationThatSwitchedNothingOffIsNoRestorePoint() throws Exception {
        // Everything is switched off by hand; a deactivation commit after that, e.g. one an earlier version made, switched nothing off.
        pushTestClassChange(source -> source.replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION));
        pushCheckoutChange("Deactivate the Ares security policy\n\nSandbox-Action: deactivate\n",
                checkout -> FileUtils.writeStringToFile(checkout.resolve("README.md").toFile(), "Sorting exercise\n", StandardCharsets.UTF_8));
        try (Git git = Git.open(remote.toFile())) {
            assertThat(git.log().setMaxCount(1).call().iterator().next().getFullMessage()).contains("Sandbox-Action: deactivate");
        }
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        // Restoring that commit's parent would keep the test class switched off; skipping it switches every class on.
        assertThat(activationService.activate(exercise, "2.2.1", user).status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(readPushed("test/de/example/SortingTest.java")).contains(TEST_CLASS);
    }

    @Test
    void aTestClassThatReplacedADisabledOneAtTheSamePathIsSwitchedOnByActivation() throws Exception {
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/ClassTest.java").toFile(),
                SECOND_TEST_CLASS.replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION), StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        // While the framework is off, another class replaces the deliberately disabled one in the same file.
        String replacement = TEST_CLASS.replace("SortingTest", "ReplacementTest");
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/ClassTest.java").toFile(),
                replacement.replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION), StandardCharsets.UTF_8));

        SandboxConfigurationDTO config = activationService.activate(exercise, "2.2.1", user);

        assertThat(config.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(config.disabledTestClasses()).isEmpty();
        assertThat(readPushed("test/de/example/ClassTest.java")).contains(replacement);
    }

    @Test
    void ares1RepositoriesAreReportedAsUnsupportedAndNeverChanged() throws Exception {
        pushCheckoutChange(checkout -> {
            FileUtils.writeStringToFile(checkout.resolve("build.gradle").toFile(), "dependencies {\n    testImplementation 'de.tum.in.ase:artemis-java-test-sandbox:1.15.0'\n}\n",
                    StandardCharsets.UTF_8);
            FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(),
                    "package de.example;\n\nimport org.junit.jupiter.api.Test;\n\nimport de.tum.in.test.api.jupiter.Public;\n\n@Public\nclass SortingTest {\n\n    @Test\n    void sorts() {\n    }\n}\n",
                    StandardCharsets.UTF_8);
        });
        String headBefore = pushedHead();
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        SandboxConfigurationDTO config = configurationService.getConfiguration(exercise);
        assertThat(config.status()).isEqualTo(SandboxStatus.UNSUPPORTED);
        assertThat(config.unsupportedReasons()).extracting(SandboxConfigurationDTO.SandboxUnsupportedReasonDTO::type).contains(UnsupportedReasonType.ARES_1,
                UnsupportedReasonType.NO_ARES_VERSION_PINNED);
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.deactivate(exercise, user))
                .matches(exception -> "sandboxUnsupportedRepository".equals(exception.getErrorKey()));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.activate(exercise, "2.2.1", user))
                .matches(exception -> "sandboxUnsupportedRepository".equals(exception.getErrorKey()));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void versionsOlderThanTheMinimumOrUnparseableAreNeverSelectableAndTheNewestComesFirst() {
        Services service = createService("2.1.0", "2.2.10", "not-a-version", "2.3.0");

        assertThat(service.configuration().getFrameworkVersions().selectableVersions()).containsExactly("2.3.0", "2.2.10", "2.2.1");
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> service.activation().activate(exercise(ProgrammingLanguage.JAVA), "2.1.0", user))
                .matches(exception -> "unsupportedFrameworkVersion".equals(exception.getErrorKey()));
        assertThat(SandboxConfigurationService.isAtLeastMinimumVersion("2.3.0-SNAPSHOT")).isTrue();
        assertThat(SandboxConfigurationService.isAtLeastMinimumVersion("2.2.1-SNAPSHOT")).isFalse();
    }

    @Test
    void unreadableTemplatesAndManifestOfferNoVersion() {
        when(resourceLoaderService.getResource(any(Path.class))).thenReturn(new FileSystemResource(root.resolve("missing.yml")));
        Services service = createService();

        assertThat(service.configuration().getFrameworkVersions().templateVersions()).isEmpty();
        assertThat(service.configuration().getFrameworkVersions().selectableVersions()).isEmpty();
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> service.activation().activate(exercise(ProgrammingLanguage.JAVA), "2.2.1", user))
                .matches(exception -> "unsupportedFrameworkVersion".equals(exception.getErrorKey()));
    }

    @Test
    void anActivationThatWouldLeaveNoTestClassInTheSandboxIsRefused() throws Exception {
        // ClassTest is switched off on purpose before the deactivation, and the only test class that used the sandbox is deleted after it.
        pushCheckoutChange(checkout -> FileUtils.writeStringToFile(checkout.resolve("test/de/example/ClassTest.java").toFile(),
                SECOND_TEST_CLASS.replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION), StandardCharsets.UTF_8));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        activationService.deactivate(exercise, user);
        pushCheckoutChange(checkout -> Files.delete(checkout.resolve("test/de/example/SortingTest.java")));
        String headBefore = pushedHead();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.activate(exercise, "2.2.1", user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxNoActiveTestClass"));
        assertThat(pushedHead()).isEqualTo(headBefore);
        assertThat(readPushed("test/de/example/ClassTest.java")).hasValueSatisfying(content -> assertThat(content).contains(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION));
    }

    @Test
    void aPolicyPathOutsideTheRepositoryIsNeitherCheckedNorRepaired() throws Exception {
        pushTestClassChange(source -> source.replace("value = \"SecurityPolicy.yaml\"", "value = \"../SecurityPolicy.yaml\""));
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        SandboxConfigurationDTO config = configurationService.getConfiguration(exercise);
        assertThat(config.status()).isEqualTo(SandboxStatus.MISCONFIGURED);
        assertThat(config.versionCompatibilities()).isEmpty();
        assertPolicyNotRepairable(() -> activationService.activate(exercise, "2.2.1", user));
    }

    @Test
    void theHistoryOfARepositoryWithoutCommitsHasNoPreviousPolicy() throws Exception {
        Path checkout = newDirectory("unborn-");
        Git.init().setDirectory(checkout.toFile()).setInitialBranch("main").call().close();
        try (Repository repository = new Repository(new FileRepositoryBuilder().setGitDir(checkout.resolve(".git").toFile()).setWorkTree(checkout.toFile()).setup(), checkout,
                mock(LocalVCRepositoryUri.class))) {
            assertThat(TestRepositoryCommitFiles.findPreviousPolicy(repository, TestRepositoryFiles.POLICY_FILE_NAME)).isEmpty();
        }
    }

    @Test
    void anUnreadableHistoryIsReportedInsteadOfHavingNoPreviousPolicy() throws Exception {
        Path checkout = newDirectory("corrupt-");
        ObjectId firstCommit;
        try (Git git = Git.init().setDirectory(checkout.toFile()).setInitialBranch("main").call()) {
            FileUtils.writeStringToFile(checkout.resolve(TestRepositoryFiles.POLICY_FILE_NAME).toFile(), CUSTOM_POLICY, StandardCharsets.UTF_8);
            git.add().addFilepattern(".").call();
            firstCommit = GitService.commit(git).setMessage("Write the policy").call().getId();
            git.rm().addFilepattern(TestRepositoryFiles.POLICY_FILE_NAME).call();
            GitService.commit(git).setMessage("Remove the policy").call();
        }
        // The commit with the policy is lost, so whether the history has a previous policy is unknown.
        String name = firstCommit.name();
        Files.delete(checkout.resolve(".git/objects").resolve(name.substring(0, 2)).resolve(name.substring(2)));
        try (Repository repository = new Repository(new FileRepositoryBuilder().setGitDir(checkout.resolve(".git").toFile()).setWorkTree(checkout.toFile()).setup(), checkout,
                mock(LocalVCRepositoryUri.class))) {
            assertThatExceptionOfType(IOException.class).isThrownBy(() -> TestRepositoryCommitFiles.findPreviousPolicy(repository, TestRepositoryFiles.POLICY_FILE_NAME));
        }
    }

    @Test
    void thePreviousPolicyIsFoundAcrossAMergeThatDeletedIt() throws Exception {
        Path checkout = newDirectory("merged-");
        try (Git git = Git.init().setDirectory(checkout.toFile()).setInitialBranch("main").call()) {
            FileUtils.writeStringToFile(checkout.resolve("README.md").toFile(), "Tests", StandardCharsets.UTF_8);
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Start").call();
            // The custom policy is written on one branch, and the merge of that branch deletes it.
            git.checkout().setCreateBranch(true).setName("policies").call();
            FileUtils.writeStringToFile(checkout.resolve(TestRepositoryFiles.POLICY_FILE_NAME).toFile(), CUSTOM_POLICY, StandardCharsets.UTF_8);
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Write the policy").call();
            git.checkout().setName("main").call();
            FileUtils.writeStringToFile(checkout.resolve("README.md").toFile(), "Tests of the exercise", StandardCharsets.UTF_8);
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Edit the readme").call();
            git.merge().include(git.getRepository().resolve("policies")).setCommit(false).call();
            git.rm().addFilepattern(TestRepositoryFiles.POLICY_FILE_NAME).call();
            GitService.commit(git).setMessage("Merge without the policy").call();
        }
        try (Repository repository = new Repository(new FileRepositoryBuilder().setGitDir(checkout.resolve(".git").toFile()).setWorkTree(checkout.toFile()).setup(), checkout,
                mock(LocalVCRepositoryUri.class))) {
            assertThat(TestRepositoryCommitFiles.findPreviousPolicy(repository, TestRepositoryFiles.POLICY_FILE_NAME))
                    .hasValueSatisfying(policy -> assertThat(policy.content()).isEqualTo(CUSTOM_POLICY));
        }
    }

    @Test
    void aRestorePointWhoseTestsWereUnsupportedIsNotRestored() throws Exception {
        pushTestClassChange(source -> source.replace("import org.junit.jupiter.api.Test;", "import org.junit.jupiter.api.Test;\nimport de.tum.in.test.api.jupiter.Public;"));
        Path checkout = newDirectory("instructor-");
        try (Git git = Git.cloneRepository().setURI(remote.toUri().toString()).setDirectory(checkout.toFile()).call()) {
            FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(),
                    TEST_CLASS.replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION), StandardCharsets.UTF_8);
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Deactivate by hand\n\nSandbox-Action: deactivate").setAuthor("Instructor", "instructor@example.org").call();
            git.push().call();
        }
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);
        assertThat(configurationService.getConfiguration(exercise).status()).isEqualTo(SandboxStatus.INACTIVE);
        int commitsBefore = pushedCommitCount();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> activationService.activate(exercise, "2.2.1", user))
                .matches(exception -> "sandboxRestorePointUnsupported".equals(exception.getErrorKey()));
        assertThat(pushedCommitCount()).isEqualTo(commitsBefore);
    }

    @Test
    void withoutPushProcessingAChangeIsOnlyPushed() throws Exception {
        Services service = createService(Optional.empty(), " ", " ", "2.2.1");
        ProgrammingExercise exercise = exercise(ProgrammingLanguage.JAVA);

        assertThat(service.configuration().getFrameworkVersions().selectableVersions()).doesNotContain(" ", "");
        assertThat(service.activation().deactivate(exercise, user).status()).isEqualTo(SandboxStatus.INACTIVE);

        assertThat(readPushed("test/de/example/SortingTest.java")).hasValueSatisfying(content -> assertThat(content).contains(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION));
        verifyNoInteractions(localVCPushProcessingService);
    }

    @Test
    void theDeactivationOfTheExerciseBranchDecidesOverALaterOneOfAMergedBranch() throws Exception {
        Path checkout = newDirectory("branches-");
        String active = SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION;
        String inactive = SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION;
        try (Git git = Git.cloneRepository().setURI(remote.toUri().toString()).setDirectory(checkout.toFile()).call()) {
            commitTestClasses(git, checkout, TEST_CLASS, SECOND_TEST_CLASS, "Add a second test class", 1);
            git.checkout().setCreateBranch(true).setName("side").call();
            git.checkout().setName("main").call();
            // The exercise branch switches ClassTest off on purpose and is deactivated afterwards.
            commitTestClasses(git, checkout, TEST_CLASS, SECOND_TEST_CLASS.replace(active, inactive), "Switch ClassTest off", 2);
            commitTestClasses(git, checkout, TEST_CLASS.replace(active, inactive), SECOND_TEST_CLASS.replace(active, inactive),
                    "Deactivate the Ares security policy\n\nSandbox-Action: deactivate\n", 3);
            // The other branch made the opposite choice and was deactivated later; its merge keeps everything switched off.
            git.checkout().setName("side").call();
            commitTestClasses(git, checkout, TEST_CLASS.replace(active, inactive), SECOND_TEST_CLASS, "Switch SortingTest off", 4);
            commitTestClasses(git, checkout, TEST_CLASS.replace(active, inactive), SECOND_TEST_CLASS.replace(active, inactive),
                    "Deactivate the Ares security policy\n\nSandbox-Action: deactivate\n", 5);
            git.checkout().setName("main").call();
            assertThat(git.merge().include(git.getRepository().resolve("side")).setCommit(false).call().getMergeStatus().isSuccessful()).isTrue();
            GitService.commit(git).setMessage("Merge the other branch").call();
        }

        try (Repository repository = new Repository(checkout.resolve(".git").toString(), null)) {
            TestRepositoryFiles.AnnotationDecision states = SandboxActivationService.annotationStatesBeforeLastDeactivation(repository);
            assertThat(states.isActive("de.example.SortingTest", null)).isTrue();
            assertThat(states.isActive("de.example.ClassTest", null)).isFalse();
        }
    }

    /**
     * Commits both test classes at a fixed time, so that the order of the commits by time is known.
     *
     * @param minute the minute after the start of 2026 the commit was made at
     */
    private static void commitTestClasses(Git git, Path checkout, String sortingTest, String classTest, String message, int minute) throws Exception {
        FileUtils.writeStringToFile(checkout.resolve("test/de/example/SortingTest.java").toFile(), sortingTest, StandardCharsets.UTF_8);
        FileUtils.writeStringToFile(checkout.resolve("test/de/example/ClassTest.java").toFile(), classTest, StandardCharsets.UTF_8);
        git.add().addFilepattern(".").call();
        PersonIdent author = new PersonIdent("Instructor", "instructor@example.org", Instant.parse("2026-01-01T00:00:00Z").plusSeconds(60L * minute), ZoneOffset.UTC);
        GitService.commit(git).setMessage(message).setAuthor(author).setCommitter(author).call();
    }

    @Test
    void aRestorePointWhoseHistoryCannotBeReadWhileItIsWalkedIsReported() throws Exception {
        Path history = newDirectory("history-");
        RevCommit first;
        try (Git git = Git.init().setDirectory(history.toFile()).setInitialBranch("main").call()) {
            first = commitFile(git, history, "first");
            commitFile(git, history, "second");
            commitFile(git, history, "third");
        }
        // The walk reads the head and its parent before it reaches the first commit, which is gone.
        String name = first.name();
        Files.delete(history.resolve(".git").resolve("objects").resolve(name.substring(0, 2)).resolve(name.substring(2)));

        try (Repository repository = new Repository(history.resolve(".git").toString(), null)) {
            assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> SandboxActivationService.annotationStatesBeforeLastDeactivation(repository))
                    .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxRestorePointUnreadable"));
        }
    }

    private RevCommit commitFile(Git git, Path directory, String content) throws Exception {
        FileUtils.writeStringToFile(directory.resolve("notes.txt").toFile(), content, StandardCharsets.UTF_8);
        git.add().addFilepattern(".").call();
        return GitService.commit(git).setMessage(content).setAuthor("Artemis", "artemis@example.org").call();
    }
}
