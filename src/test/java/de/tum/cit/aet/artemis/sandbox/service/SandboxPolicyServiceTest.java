package de.tum.cit.aet.artemis.sandbox.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.Status;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.PushResult;
import org.eclipse.jgit.transport.RefLeaseSpec;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.RemoteRefUpdate;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.core.io.FileSystemResource;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorAlertException;
import de.tum.cit.aet.artemis.core.service.ResourceLoaderService;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.service.distributed.api.lock.DistributedLock;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.hyperion.api.HyperionExerciseMutationApi;
import de.tum.cit.aet.artemis.localci.repository.BuildJobRepository;
import de.tum.cit.aet.artemis.localci.service.ProgrammingExerciseFeedbackCreationService;
import de.tum.cit.aet.artemis.localvc.service.BareGitRepositoryService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCPushProcessingService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.service.StagedContentValidator;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.exception.GitException;
import de.tum.cit.aet.artemis.programming.exception.VersionControlException;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingSubmissionTestRepository;
import de.tum.cit.aet.artemis.sandbox.domain.CompatibilityVerdict;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyReadOnlyReason;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxStatus;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyPreviewDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySaveResultDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;
import de.tum.cit.aet.artemis.sandbox.util.PolicyDocuments;
import de.tum.cit.aet.artemis.sandbox.util.TestRepositoryFiles;

/**
 * Tests {@link SandboxPolicyService} against real git repositories: a bare repository stands in for the LocalVC tests repository. The policies and the test
 * cases are read from one commit of it, and a save checks out, commits and pushes for real, so the assertions see exactly what an instructor would find in
 * the repository.
 */
class SandboxPolicyServiceTest {

    private static final Path MAIN_RESOURCES = Path.of("src", "main", "resources");

    private static final String POLICY = """
            # The policy of the sorting exercise
            thisPolicyFileCompliesToThePolicyVersion: 1
            regardingTheSupervisedCode:
              theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ
              theSupervisedCodeUsesTheFollowingPackage: "de.example"
              theFollowingClassesAreTestClasses:
                - "de.example.SortingTest"
                - "de.example.StressTest"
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

    private static final String SORTING_TEST = """
            package de.example;

            import org.junit.jupiter.api.Test;

            @de.tum.cit.ase.ares.api.jupiter.Public
            @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
            class SortingTest {

                @Test
                void testBubbleSort() {
                }

                @Test
                void testMergeSort() {
                }
            }
            """;

    private static final String STRESS_TEST = """
            package de.example;

            import org.junit.jupiter.api.Test;

            @de.tum.cit.ase.ares.api.jupiter.Public
            @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
            class StressTest {

                @Test
                void testManyElements() {
                }
            }
            """;

    private static final String HELPER = """
            package de.example;

            class SortingTestUtils {
            }
            """;

    private static final String SORTING_TEST_PATH = "test/de/example/SortingTest.java";

    private static final String STRESS_TEST_PATH = "test/de/example/StressTest.java";

    private static final List<String> BOTH_CLASSES = List.of("de.example.SortingTest", "de.example.StressTest");

    private static final SandboxPolicyDocumentDTO.FilePermissionDTO LOGS = new SandboxPolicyDocumentDTO.FilePermissionDTO("logs/", false, true, true, false, false);

    @TempDir
    private Path root;

    private Path testsRemote;

    private final AtomicInteger directoryCounter = new AtomicInteger();

    /** Runs once after the next checkout, e.g. another instructor's change that is pushed while this change is being prepared. */
    private Runnable afterNextCheckout;

    /** Whether reading the tests repository fails, e.g. because a pack file became unreadable after a push. */
    private boolean testsReadFails;

    /** Whether opening the tests repository fails, like {@link BareGitRepositoryService#getBareRepository} does on an I/O error. */
    private boolean testsOpenFails;

    /** How many more times the tests repository opens before every further open fails, see {@link #testsOpenFails}; negative for no limit. */
    private int testsOpensBeforeFailure = -1;

    private LocalVCPushProcessingService localVCPushProcessingService;

    private final LocalDataProviderService distributedDataProvider = new LocalDataProviderService();

    private final HyperionExerciseMutationApi mutationApi = mock(HyperionExerciseMutationApi.class);

    /** Coordinates nothing unless a test enables the coordination of {@link #mutationApi}. */
    private final ProgrammingExerciseMutationGuardService mutationGuard = new ProgrammingExerciseMutationGuardService(Optional.of(mutationApi),
            mock(ProgrammingExerciseRepository.class));

    private final ProgrammingExerciseFeedbackCreationService feedbackCreationService = mock(ProgrammingExerciseFeedbackCreationService.class);

    private SandboxActivationService activationService;

    private SandboxPolicyService policyService;

    /** The size that the files of the tests repository may add up to, see {@link BareGitRepositoryService#getMaxRepositorySizeBytes}. */
    private long maxRepositorySizeBytes = Long.MAX_VALUE;

    private final User user = new User();

    @BeforeEach
    void setUp() throws Exception {
        testsRemote = root.resolve("tests.git");
        createRemote(Map.of("build.gradle", "ext {\n    aresVersion = '2.2.1'\n}\n", TestRepositoryFiles.POLICY_FILE_NAME, POLICY, SORTING_TEST_PATH, SORTING_TEST,
                STRESS_TEST_PATH, STRESS_TEST, "test/de/example/SortingTestUtils.java", HELPER));

        GitService gitService = mock(GitService.class);
        when(gitService.getOrCheckoutRepositoryOnBranch(any(LocalVCRepositoryUri.class), any(Path.class), anyString())).thenAnswer(call -> {
            Path localPath = call.getArgument(1, Path.class);
            Git.cloneRepository().setURI(testsRemote.toUri().toString()).setDirectory(localPath.toFile()).setBranch(call.getArgument(2, String.class)).call().close();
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

        BareGitRepositoryService bareGitRepositoryService = mock(BareGitRepositoryService.class);
        when(bareGitRepositoryService.getBareRepository(any(LocalVCRepositoryUri.class), anyString(), anyBoolean())).thenAnswer(_ -> {
            if (testsOpensBeforeFailure == 0) {
                testsOpenFails = true;
            }
            else if (testsOpensBeforeFailure > 0) {
                testsOpensBeforeFailure--;
            }
            if (testsOpenFails) {
                throw new GitException("Could not create the bare repository");
            }
            Repository repository = new Repository(new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().setup(), testsRemote, mock(LocalVCRepositoryUri.class));
            if (!testsReadFails) {
                return repository;
            }
            Repository unreadable = spy(repository);
            doThrow(new IOException("The pack file is unreadable")).when(unreadable).resolve(anyString());
            return unreadable;
        });

        when(bareGitRepositoryService.getMaxRepositorySizeBytes(any(Repository.class))).thenAnswer(_ -> maxRepositorySizeBytes);

        TempFileUtilService tempFileUtilService = mock(TempFileUtilService.class);
        when(tempFileUtilService.createTempDirectory(anyString())).thenAnswer(call -> newDirectory(call.getArgument(0, String.class)));
        ResourceLoaderService resourceLoaderService = mock(ResourceLoaderService.class);
        when(resourceLoaderService.getResource(any(Path.class))).thenAnswer(call -> new FileSystemResource(MAIN_RESOURCES.resolve(call.getArgument(0, Path.class))));
        localVCPushProcessingService = mock(LocalVCPushProcessingService.class);

        ProgrammingExerciseBuildConfigRepository buildConfigRepository = mock(ProgrammingExerciseBuildConfigRepository.class);
        when(buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(anyLong())).thenReturn(new ProgrammingExerciseBuildConfig());
        SolutionProgrammingExerciseParticipation solutionParticipation = new SolutionProgrammingExerciseParticipation();
        solutionParticipation.setId(5L);
        SolutionProgrammingExerciseParticipationRepository solutionParticipationRepository = mock(SolutionProgrammingExerciseParticipationRepository.class);
        when(solutionParticipationRepository.findByProgrammingExerciseId(anyLong())).thenReturn(Optional.of(solutionParticipation));
        SandboxConfigurationService configurationService = new SandboxConfigurationService(bareGitRepositoryService, buildConfigRepository, resourceLoaderService, "main",
                new String[] { "2.2.1" });
        SandboxTestRepositoryService testRepositoryService = new SandboxTestRepositoryService(gitService, bareGitRepositoryService, tempFileUtilService,
                Optional.of(localVCPushProcessingService), solutionParticipationRepository, mock(ProgrammingSubmissionTestRepository.class), mock(BuildJobRepository.class),
                Optional.empty(), distributedDataProvider, configurationService, mutationGuard, feedbackCreationService);
        activationService = new SandboxActivationService(configurationService, testRepositoryService, resourceLoaderService);
        policyService = new SandboxPolicyService(configurationService, testRepositoryService, bareGitRepositoryService, JsonMapper.builder().build());
    }

    /**
     * Creates a new, uniquely named directory below the test's temporary folder (the architecture tests forbid {@code Files.createTempDirectory}).
     */
    private Path newDirectory(String prefix) throws IOException {
        return Files.createDirectories(root.resolve(prefix + directoryCounter.incrementAndGet()));
    }

    private void createRemote(Map<String, String> files) throws Exception {
        Path seed = newDirectory("seed-");
        for (Map.Entry<String, String> file : files.entrySet()) {
            FileUtils.writeStringToFile(seed.resolve(file.getKey()).toFile(), file.getValue(), StandardCharsets.UTF_8);
        }
        try (Git git = Git.init().setDirectory(seed.toFile()).setInitialBranch("main").call()) {
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Set up the tests repository").setAuthor("Artemis", "artemis@example.org").call();
        }
        Git.cloneRepository().setURI(seed.toUri().toString()).setDirectory(testsRemote.toFile()).setBare(true).call().close();
    }

    /** Pushes a change of one file to the tests repository as someone else, e.g. through the online editor. */
    private void pushToTests(String path, String content) {
        pushToTests(Map.of(path, content));
    }

    /** Pushes a change of several files to the tests repository in one commit, like an instructor who edits the repository directly. */
    private void pushToTests(Map<String, String> files) {
        pushToTests(files, "Change " + String.join(", ", files.keySet()));
    }

    private void pushToTests(Map<String, String> files, String message) {
        try {
            Path checkout = newDirectory("other-");
            try (Git git = Git.cloneRepository().setURI(testsRemote.toUri().toString()).setDirectory(checkout.toFile()).call()) {
                for (Map.Entry<String, String> file : files.entrySet()) {
                    FileUtils.writeStringToFile(checkout.resolve(file.getKey()).toFile(), file.getValue(), StandardCharsets.UTF_8);
                }
                git.add().addFilepattern(".").call();
                GitService.commit(git).setMessage(message).setAuthor("Other Instructor", "other@example.org").call();
                // A rejected ref update does not throw, so a test could otherwise run without the commit it relies on.
                for (PushResult result : git.push().call()) {
                    for (RemoteRefUpdate update : result.getRemoteUpdates()) {
                        if (update.getStatus() != RemoteRefUpdate.Status.OK) {
                            throw new IllegalStateException("The push of " + files.keySet() + " was not accepted: " + update.getStatus());
                        }
                    }
                }
            }
        }
        catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Pushes an executable file to the tests repository, which Git records with the mode 100755. */
    private void pushExecutableToTests(String path, String content) {
        try {
            Path checkout = newDirectory("other-");
            try (Git git = Git.cloneRepository().setURI(testsRemote.toUri().toString()).setDirectory(checkout.toFile()).call()) {
                FileUtils.writeStringToFile(checkout.resolve(path).toFile(), content, StandardCharsets.UTF_8);
                assertThat(checkout.resolve(path).toFile().setExecutable(true)).isTrue();
                git.add().addFilepattern(path).call();
                GitService.commit(git).setMessage("Add " + path).setAuthor("Other Instructor", "other@example.org").call();
                git.push().call();
            }
        }
        catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private FileMode pushedMode(String path) throws IOException {
        try (var repository = new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().build();
                RevWalk revWalk = new RevWalk(repository);
                TreeWalk treeWalk = TreeWalk.forPath(repository, path, revWalk.parseCommit(repository.resolve("refs/heads/main")).getTree())) {
            return treeWalk.getFileMode(0);
        }
    }

    private static ProgrammingExercise exercise() {
        return exercise(ProgrammingLanguage.JAVA);
    }

    private static ProgrammingExercise exercise(ProgrammingLanguage language) {
        ProgrammingExercise exercise = mock(ProgrammingExercise.class);
        when(exercise.getId()).thenReturn(1L);
        when(exercise.getProgrammingLanguage()).thenReturn(language);
        when(exercise.getPackageName()).thenReturn("de.example");
        when(exercise.getVcsTestRepositoryUri()).thenReturn(mock(LocalVCRepositoryUri.class));
        // The tests repository of these tests is built with Gradle.
        when(exercise.getProjectType()).thenReturn(ProjectType.GRADLE_GRADLE);
        return exercise;
    }

    /**
     * @return the content of the file in the pushed state of the tests repository, if it exists there
     */
    private Optional<String> readPushed(String path) throws IOException {
        try (var repository = new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().build(); RevWalk revWalk = new RevWalk(repository)) {
            ObjectId head = repository.resolve("refs/heads/main");
            try (TreeWalk treeWalk = TreeWalk.forPath(repository, path, revWalk.parseCommit(head).getTree())) {
                return treeWalk == null ? Optional.empty() : Optional.of(new String(repository.open(treeWalk.getObjectId(0)).getBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    private String parentOf(String commit) throws IOException {
        try (var repository = new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().build(); RevWalk revWalk = new RevWalk(repository)) {
            return revWalk.parseCommit(ObjectId.fromString(commit)).getParent(0).name();
        }
    }

    private String pushedObjectId(String path) throws IOException {
        try (var repository = new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().build()) {
            return repository.resolve("refs/heads/main:" + path).name();
        }
    }

    /** @return the size of the files at the head of the tests repository, as {@link StagedContentValidator} adds them up */
    private long sizeOfFilesAtHead() throws IOException {
        try (var repository = new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().build();
                RevWalk revWalk = new RevWalk(repository);
                TreeWalk treeWalk = new TreeWalk(repository)) {
            treeWalk.addTree(revWalk.parseCommit(repository.resolve("refs/heads/main")).getTree());
            treeWalk.setRecursive(true);
            long size = 0;
            while (treeWalk.next()) {
                size += repository.getObjectDatabase().open(treeWalk.getObjectId(0)).getSize();
            }
            return size;
        }
    }

    private String pushedHead() throws IOException {
        try (var repository = new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().build()) {
            return repository.resolve("refs/heads/main").name();
        }
    }

    private static SandboxPolicyDocumentDTO loadedPolicy(SandboxPoliciesDTO loaded) {
        return loaded.policies().getFirst().document();
    }

    private static SandboxPolicyDocumentDTO withFiles(SandboxPolicyDocumentDTO document, List<SandboxPolicyDocumentDTO.FilePermissionDTO> files) {
        return new SandboxPolicyDocumentDTO(document.policyPath(), document.languageConfiguration(), document.supervisedPackage(), document.mainClass(), document.testClasses(),
                files, document.network(), document.commands(), document.threads(), document.packages(), document.timeouts());
    }

    private static SandboxPolicyDocumentDTO withLanguageConfiguration(SandboxPolicyDocumentDTO document, String languageConfiguration) {
        return new SandboxPolicyDocumentDTO(document.policyPath(), languageConfiguration, document.supervisedPackage(), document.mainClass(), document.testClasses(),
                document.files(), document.network(), document.commands(), document.threads(), document.packages(), document.timeouts());
    }

    private static SandboxPolicyDocumentDTO withTestClasses(SandboxPolicyDocumentDTO document, String policyPath, List<String> testClasses) {
        return new SandboxPolicyDocumentDTO(policyPath, document.languageConfiguration(), document.supervisedPackage(), document.mainClass(), testClasses, document.files(),
                document.network(), document.commands(), document.threads(), document.packages(), document.timeouts());
    }

    private static SandboxPolicyChangeDTO.PolicyChangeDTO edited(SandboxPolicyDocumentDTO document, List<String> assignedTests) {
        return new SandboxPolicyChangeDTO.PolicyChangeDTO(document.policyPath(), document, assignedTests);
    }

    private static SandboxPolicyChangeDTO.PolicyChangeDTO added(SandboxPolicyDocumentDTO document, List<String> assignedTests) {
        return new SandboxPolicyChangeDTO.PolicyChangeDTO(null, document, assignedTests);
    }

    private static SandboxPolicyChangeDTO change(SandboxPoliciesDTO loaded, SandboxPolicyChangeDTO.PolicyChangeDTO... policies) {
        return new SandboxPolicyChangeDTO(loaded.baseCommitHash(), null, List.of(policies), List.of());
    }

    private static final String SCANNING = "JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION";

    /** A Gradle build that attaches the Ares agent to the JVM of the tests, like the build of the Java template. */
    private static final String BUILD_WITH_AGENT = """
            ext {
                aresVersion = '2.2.1'
            }
            dependencies {
                aresAgent "de.tum.cit.ase:ares:${aresVersion}:agent"
            }
            test {
                jvmArgs '-javaagent:/opt/ares/ares-agent.jar'
            }
            """;

    @ParameterizedTest
    @ValueSource(strings = { "'-javaagent:${agentJar.singleFile.absolutePath}'.toString()", "\"-javaagent:\\${agentJar.singleFile.absolutePath}\"" })
    void doesNotStartScanningIfGroovyPassesThePlaceholderOfTheAgentAsItIs(String agent) throws Exception {
        String build = BUILD_WITH_AGENT.replace("test {", "def agentJar = configurations.aresAgent\ntest {");
        pushToTests("build.gradle", build.replace("'-javaagent:/opt/ares/ares-agent.jar'", "\"-javaagent:${agentJar.singleFile.absolutePath}\""));
        assertThat(policyService.getPolicies(exercise()).scanAvailable()).isTrue();

        pushToTests("build.gradle", build.replace("'-javaagent:/opt/ares/ares-agent.jar'", agent));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.scanAvailable()).isFalse();
        SandboxPolicyDocumentDTO scanning = withLanguageConfiguration(loadedPolicy(loaded), SCANNING);

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(scanning, loaded.policies().getFirst().assignedTests())), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyAgentMissing"));
        assertThat(pushedHead()).isEqualTo(loaded.baseCommitHash());
    }

    @Test
    void readsTheAgentFromTheBuildFileThatTheProjectTypeOfTheExerciseRuns() throws Exception {
        pushToTests("build.gradle", BUILD_WITH_AGENT);
        // A POM next to it pins Ares as well, but does not attach the agent.
        pushToTests("pom.xml", "<project><properties><ares.version>2.2.1</ares.version></properties><dependencies><dependency><artifactId>ares</artifactId>"
                + "<version>${ares.version}</version></dependency></dependencies></project>");
        ProgrammingExercise gradleExercise = exercise();
        when(gradleExercise.getProjectType()).thenReturn(ProjectType.GRADLE_GRADLE);
        ProgrammingExercise mavenExercise = exercise();
        when(mavenExercise.getProjectType()).thenReturn(ProjectType.MAVEN_MAVEN);

        assertThat(policyService.getPolicies(gradleExercise).scanAvailable()).isTrue();
        SandboxPoliciesDTO loaded = policyService.getPolicies(mavenExercise);
        assertThat(loaded.scanAvailable()).isFalse();
        SandboxPolicyDocumentDTO scanning = withLanguageConfiguration(loadedPolicy(loaded), SCANNING);
        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> policyService.save(mavenExercise, change(loaded, edited(scanning, loaded.policies().getFirst().assignedTests())), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyAgentMissing"));
    }

    @Test
    void takesTheBuildToolOfTheBuildFileThatTheProjectTypeOfTheExerciseRuns() throws Exception {
        // A POM next to the Gradle build pins Ares as well; a Maven exercise runs the POM, so its policies have to name Maven.
        pushToTests("pom.xml", "<project><properties><ares.version>2.2.1</ares.version></properties><dependencies><dependency><artifactId>ares</artifactId>"
                + "<version>${ares.version}</version></dependency></dependencies></project>");
        ProgrammingExercise mavenExercise = exercise();
        when(mavenExercise.getProjectType()).thenReturn(ProjectType.MAVEN_MAVEN);

        SandboxPoliciesDTO loaded = policyService.getPolicies(mavenExercise);
        assertThat(loaded.newPolicyTemplate().languageConfiguration()).isEqualTo("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ");
        assertThat(policyService.getPolicies(exercise()).newPolicyTemplate().languageConfiguration()).isEqualTo("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ");

        // The policy of the repository names Gradle, which it may keep, but a new policy of the Maven exercise must name Maven.
        SandboxPolicyDocumentDTO existing = withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml", List.of("de.example.SortingTest"));
        SandboxPolicyDocumentDTO gradle = withTestClasses(loadedPolicy(loaded), "StressTests.yaml", List.of("de.example.StressTest"));
        SandboxPolicyChangeDTO change = change(loaded, edited(existing, List.of("de.example.SortingTest")), added(gradle, List.of("de.example.StressTest")));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.preview(mavenExercise, change))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyBuildToolMismatch"));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(mavenExercise, change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyBuildToolMismatch"));
        assertThat(policyService.preview(exercise(), change).files()).extracting(SandboxPolicyPreviewDTO.FileDTO::path).contains("StressTests.yaml");
    }

    @Test
    void allocatesNoNewPolicyPathThatAnExecutableGitignoreIgnores() throws Exception {
        // Git reads an executable .gitignore like any other, so its entry keeps the new policy from being committed.
        pushExecutableToTests(".gitignore", "SecurityPolicy2.yaml\n");
        assertThat(pushedMode(".gitignore")).isEqualTo(FileMode.EXECUTABLE_FILE);

        SandboxPolicyService.Snapshot snapshot = policyService.getSnapshot(exercise());
        assertThat(snapshot.ignoredPaths().test("SecurityPolicy2.yaml")).isTrue();
        assertThat(snapshot.ignoredPaths().test("SecurityPolicy3.yaml")).isFalse();

        // The save agrees: it refuses the ignored path and commits the next one, which a suggestion takes instead.
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO existing = withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml", List.of("de.example.SortingTest"));
        SandboxPolicyChangeDTO ignored = change(loaded, edited(existing, List.of("de.example.SortingTest")),
                added(withTestClasses(loadedPolicy(loaded), "SecurityPolicy2.yaml", List.of("de.example.StressTest")), List.of("de.example.StressTest")));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), ignored, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyFileIgnored"));
        SandboxPolicyChangeDTO allocated = change(loaded, edited(existing, List.of("de.example.SortingTest")),
                added(withTestClasses(loadedPolicy(loaded), "SecurityPolicy3.yaml", List.of("de.example.StressTest")), List.of("de.example.StressTest")));
        policyService.save(exercise(), allocated, user);
        assertThat(readPushed("SecurityPolicy3.yaml")).isPresent();
    }

    @Test
    void startsScanningTheLibrariesOnlyIfTheBuildAttachesTheAresAgent() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.scanAvailable()).isFalse();
        SandboxPolicyDocumentDTO scanning = withLanguageConfiguration(loadedPolicy(loaded), SCANNING);
        List<String> tests = loaded.policies().getFirst().assignedTests();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(scanning, tests)), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyAgentMissing"));
        assertThat(pushedHead()).isEqualTo(loaded.baseCommitHash());
        // The review refuses it alike, before the instructor confirms the save.
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.preview(exercise(), change(loaded, edited(scanning, tests))))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyAgentMissing"));

        pushToTests("build.gradle", BUILD_WITH_AGENT);
        SandboxPoliciesDTO withAgent = policyService.getPolicies(exercise());
        assertThat(withAgent.scanAvailable()).isTrue();

        policyService.save(exercise(), change(withAgent, edited(withLanguageConfiguration(loadedPolicy(withAgent), SCANNING), tests)), user);

        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).hasValueSatisfying(content -> assertThat(content).contains(SCANNING));
    }

    @Test
    void keepsAPolicyThatScansTheLibrariesEditableWithoutTheAresAgent() throws Exception {
        pushToTests(TestRepositoryFiles.POLICY_FILE_NAME, POLICY.replace("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ", SCANNING));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO policy = loadedPolicy(loaded);
        assertThat(policy.languageConfiguration()).isEqualTo(SCANNING);
        List<SandboxPolicyDocumentDTO.FilePermissionDTO> files = List.of(new SandboxPolicyDocumentDTO.FilePermissionDTO("logs/", true, false, false, false, false));

        policyService.save(exercise(), change(loaded, edited(withFiles(policy, files), loaded.policies().getFirst().assignedTests())), user);

        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).hasValueSatisfying(content -> assertThat(content).contains(SCANNING).contains("logs/"));
    }

    @Test
    void loadsThePoliciesWithTheCommitTheyWereReadFrom() throws Exception {
        SandboxPoliciesDTO policies = policyService.getPolicies(exercise(ProgrammingLanguage.JAVA));

        assertThat(policies.baseCommitHash()).isEqualTo(pushedHead());
        assertThat(policies.lastCommit().hash()).isEqualTo(pushedHead());
        assertThat(policies.lastCommit().authorName()).isEqualTo("Artemis");
        assertThat(policies.frameworkVersion()).isEqualTo("2.2.1");
        assertThat(policies.policies()).singleElement().satisfies(policy -> {
            assertThat(policy.policyPath()).isEqualTo("SecurityPolicy.yaml");
            assertThat(policy.content()).isEqualTo(POLICY);
            assertThat(policy.readOnlyReason()).isNull();
            assertThat(policy.assignedTests()).containsExactly("de.example.SortingTest", "de.example.StressTest");
            assertThat(policy.document().testClasses()).containsExactly("de.example.SortingTest", "de.example.StressTest");
            assertThat(policy.document().threads()).containsExactly(new SandboxPolicyDocumentDTO.ThreadPermissionDTO("java.util.concurrent.ThreadLocalRandom", 1));
        });
        assertThat(policies.newPolicyTemplate()).isNotNull();
        assertThat(policies.newPolicyTemplate().languageConfiguration()).isEqualTo("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ");
        assertThat(policies.newPolicyTemplate().supervisedPackage()).isEqualTo("de.example");
    }

    @Test
    void showsAPolicyReadOnlyIfTheEditorCannotKeepItsContent() throws Exception {
        pushToTests(Map.of(TestRepositoryFiles.POLICY_FILE_NAME, POLICY + "  theFollowingTestBehaviorIsConfigured:\n    regardingStrictTimeouts:\n      theTimeoutIs: 2\n"));

        SandboxPoliciesDTO.PolicyDTO policy = policyService.getPolicies(exercise(ProgrammingLanguage.JAVA)).policies().getFirst();

        assertThat(policy.document()).isNull();
        assertThat(policy.readOnlyReason()).isEqualTo(PolicyReadOnlyReason.UNSUPPORTED_CONTENT);
        assertThat(policy.content()).contains("regardingStrictTimeouts");
        assertThat(policy.assignedTests()).containsExactly("de.example.SortingTest", "de.example.StressTest");
    }

    @Test
    void showsAPolicyThatATestMethodUsesWithItsTestCase() throws Exception {
        String stressPolicy = POLICY.replace("# The policy of the sorting exercise", "# The policy of the stress tests");
        pushToTests(Map.of("policies/Stress.yaml", stressPolicy, SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testMergeSort()",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"policies/Stress.yaml\")\n    @Test\n    void testMergeSort()")));

        List<SandboxPoliciesDTO.PolicyDTO> policies = policyService.getPolicies(exercise(ProgrammingLanguage.JAVA)).policies();

        // The class no longer uses one policy as a whole, so each of its test cases is listed with the policy it uses.
        assertThat(policies).extracting(SandboxPoliciesDTO.PolicyDTO::policyPath).containsExactly("SecurityPolicy.yaml", "policies/Stress.yaml");
        assertThat(policies.getFirst().assignedTests()).containsExactly("de.example.SortingTest#testBubbleSort", "de.example.StressTest");
        assertThat(policies.getLast().assignedTests()).containsExactly("de.example.SortingTest#testMergeSort");
        assertThat(policies.getLast().content()).isEqualTo(stressPolicy);
    }

    @Test
    void showsAMissingPolicyReadOnly() throws Exception {
        pushToTests(Map.of(SORTING_TEST_PATH, SORTING_TEST.replace("value = \"SecurityPolicy.yaml\"", "value = \"Missing.yaml\"")));

        SandboxPoliciesDTO.PolicyDTO missing = policyService.getPolicies(exercise(ProgrammingLanguage.JAVA)).policies().getFirst();

        assertThat(missing.policyPath()).isEqualTo("Missing.yaml");
        assertThat(missing.content()).isNull();
        assertThat(missing.readOnlyReason()).isEqualTo(PolicyReadOnlyReason.MISSING);
    }

    @Test
    void listsTheTestClassesWithTheirTestCasesAndTheOtherClassesAsHelpers() {
        SandboxTestStructureDTO structure = policyService.getTestStructure(exercise(ProgrammingLanguage.JAVA), null);

        assertThat(structure.testClasses()).containsExactly(
                new SandboxTestStructureDTO.TestClassDTO("de.example.SortingTest", List.of("testBubbleSort", "testMergeSort"), true, false, List.of(), List.of(), List.of()),
                new SandboxTestStructureDTO.TestClassDTO("de.example.SortingTestUtils", List.of(), false, false, List.of(), List.of(), List.of()),
                new SandboxTestStructureDTO.TestClassDTO("de.example.StressTest", List.of("testManyElements"), true, false, List.of(), List.of(), List.of()));
    }

    @Test
    void listsTheTestCasesOfTheCommitThePoliciesWereLoadedFrom() throws Exception {
        SandboxPoliciesDTO policies = policyService.getPolicies(exercise(ProgrammingLanguage.JAVA));
        pushToTests(Map.of(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testMergeSort() {\n    }",
                "    @Test\n    void testMergeSort() {\n    }\n\n    @Test\n    void testQuickSort() {\n    }")));

        SandboxTestStructureDTO loaded = policyService.getTestStructure(exercise(ProgrammingLanguage.JAVA), policies.baseCommitHash());
        SandboxTestStructureDTO head = policyService.getTestStructure(exercise(ProgrammingLanguage.JAVA), pushedHead());

        assertThat(loaded.testClasses().getFirst().testCases()).containsExactly("testBubbleSort", "testMergeSort");
        assertThat(head.testClasses().getFirst().testCases()).containsExactly("testBubbleSort", "testMergeSort", "testQuickSort");
    }

    @Test
    void refusesToListTheTestCasesOfACommitTheRepositoryDoesNotHave() throws Exception {
        String fileId = pushedObjectId(SORTING_TEST_PATH);

        for (String commit : List.of("0".repeat(40), fileId, "not a commit")) {
            assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.getTestStructure(exercise(ProgrammingLanguage.JAVA), commit))
                    .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        }
    }

    @Test
    void refusesExercisesInOtherLanguagesThanJava() {
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.getPolicies(exercise(ProgrammingLanguage.PYTHON)))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("onlyJavaSupported"));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.getTestStructure(exercise(ProgrammingLanguage.PYTHON), null))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("onlyJavaSupported"));
    }

    @Test
    void refusesATestsRepositoryWithoutACommit() throws Exception {
        FileUtils.deleteDirectory(testsRemote.toFile());
        Git.init().setDirectory(testsRemote.toFile()).setBare(true).setInitialBranch("main").call().close();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.getPolicies(exercise(ProgrammingLanguage.JAVA)))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyEmptyRepository"));
    }

    @Test
    void previewsAChangeWithoutCommittingIt() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO changed = withFiles(loadedPolicy(loaded), List.of(LOGS));

        SandboxPolicyPreviewDTO preview = policyService.preview(exercise(), change(loaded, edited(changed, BOTH_CLASSES)));

        assertThat(preview.verdict()).isEqualTo(CompatibilityVerdict.COMPATIBLE);
        assertThat(preview.frameworkVersion()).isEqualTo("2.2.1");
        assertThat(preview.problems()).isEmpty();
        assertThat(preview.files()).singleElement().satisfies(file -> {
            assertThat(file.path()).isEqualTo("SecurityPolicy.yaml");
            assertThat(file.previousPath()).isEqualTo("SecurityPolicy.yaml");
            assertThat(file.before()).isEqualTo(POLICY);
            assertThat(file.after()).startsWith("# The policy of the sorting exercise\n").contains("onThisPathAndAllPathsBelow: \"logs/\"");
        });
        assertThat(pushedHead()).isEqualTo(loaded.baseCommitHash());
    }

    @Test
    void refusesAPolicyPathBelowAFile() throws Exception {
        pushToTests("notes.txt", "notes\n");
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO belowAFile = withTestClasses(loadedPolicy(loaded), "notes.txt/Stress.yaml", List.of("de.example.StressTest"));
        String headBefore = pushedHead();

        // No file can be written below notes.txt, so the change is refused as invalid instead of failing while it is written.
        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> policyService.save(exercise(), change(loaded, added(belowAFile, List.of("de.example.StressTest"))), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInvalidPath"));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void refusesToSwitchAPolicyToTheBuildToolTheTestsRepositoryIsNotBuiltWith() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO maven = withLanguageConfiguration(loadedPolicy(loaded), "JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ");
        String headBefore = pushedHead();

        // The tests repository pins Ares in build.gradle, so Ares would refuse a Maven configuration and fail every test; the review never shows it either.
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.preview(exercise(), change(loaded, edited(maven, BOTH_CLASSES))))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyBuildToolMismatch"));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(maven, BOTH_CLASSES)), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyBuildToolMismatch"));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void refusesANewPolicyWithTheBuildToolTheTestsRepositoryIsNotBuiltWith() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO existing = withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml", List.of("de.example.SortingTest"));
        SandboxPolicyDocumentDTO stress = withLanguageConfiguration(withTestClasses(loadedPolicy(loaded), "StressTests.yaml", List.of("de.example.StressTest")),
                "JAVA_USING_MAVEN_WALA_AND_INSTRUMENTATION");

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(
                () -> policyService.save(exercise(), change(loaded, edited(existing, List.of("de.example.SortingTest")), added(stress, List.of("de.example.StressTest"))), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyBuildToolMismatch"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "NOPE", "JAVA_USING_GRADLE_NOPE" })
    void refusesALanguageConfigurationThatAresDoesNotKnow(String languageConfiguration) throws Exception {
        // Artemis does not know the rules of this version, so the check of the whole policy against them does not apply.
        pushToTests("build.gradle", "ext {\n    aresVersion = '2.3.0'\n}\n");
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO unknown = withLanguageConfiguration(loadedPolicy(loaded), languageConfiguration);
        String headBefore = pushedHead();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.preview(exercise(), change(loaded, edited(unknown, BOTH_CLASSES))))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInvalid"));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(unknown, BOTH_CLASSES)), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInvalid"));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void keepsAnUnknownLanguageConfigurationThatThePolicyAlreadyNames() throws Exception {
        // Artemis does not know the rules of this version, so the check of the whole policy against them does not apply.
        pushToTests("build.gradle", "ext {\n    aresVersion = '2.3.0'\n}\n");
        pushToTests(TestRepositoryFiles.POLICY_FILE_NAME, POLICY.replace("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ", "JAVA_USING_GRADLE_NOPE"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO changed = withFiles(loadedPolicy(loaded), List.of(LOGS));

        policyService.save(exercise(), change(loaded, edited(changed, BOTH_CLASSES)), user);

        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME))
                .hasValueSatisfying(content -> assertThat(content).contains("JAVA_USING_GRADLE_NOPE").contains("onThisPathAndAllPathsBelow: \"logs/\""));
    }

    @Test
    void keepsAPolicyThatAlreadyNamesTheOtherBuildTool() throws Exception {
        pushToTests(TestRepositoryFiles.POLICY_FILE_NAME, POLICY.replace("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ", "JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO changed = withFiles(loadedPolicy(loaded), List.of(LOGS));

        policyService.save(exercise(), change(loaded, edited(changed, BOTH_CLASSES)), user);

        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME))
                .hasValueSatisfying(content -> assertThat(content).contains("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ").contains("onThisPathAndAllPathsBelow: \"logs/\""));
    }

    @ParameterizedTest
    @ValueSource(strings = { " Stress.yaml", "Stress.yaml ", "policies /Stress.yaml", " policies/Stress.yaml" })
    void refusesANewPolicyWhoseFolderOrFileNameStartsOrEndsWithASpace(String policyPath) throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO existing = withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml", List.of("de.example.SortingTest"));
        SandboxPolicyDocumentDTO stress = withTestClasses(loadedPolicy(loaded), policyPath, List.of("de.example.StressTest"));
        SandboxPolicyChangeDTO change = change(loaded, edited(existing, List.of("de.example.SortingTest")), added(stress, List.of("de.example.StressTest")));

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.preview(exercise(), change))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInvalidPath"));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInvalidPath"));
    }

    @Test
    void aPolicyWhoseNameStartsWithASpaceCanStillBeEditedAndRenamed() throws Exception {
        pushToTests(Map.of(" Padded.yaml", POLICY, TestRepositoryFiles.POLICY_FILE_NAME, POLICY, STRESS_TEST_PATH,
                STRESS_TEST.replace("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")", "@de.tum.cit.ase.ares.api.Policy(value = \" Padded.yaml\")")));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO padded = loaded.policies().stream().filter(policy -> policy.policyPath().equals(" Padded.yaml")).findFirst().orElseThrow().document();

        policyService.save(exercise(), change(loaded, edited(withFiles(padded, List.of(LOGS)), List.of("de.example.StressTest"))), user);
        assertThat(readPushed(" Padded.yaml")).hasValueSatisfying(content -> assertThat(content).contains("onThisPathAndAllPathsBelow: \"logs/\""));

        SandboxPoliciesDTO edited = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO renamed = withTestClasses(
                edited.policies().stream().filter(policy -> policy.policyPath().equals(" Padded.yaml")).findFirst().orElseThrow().document(), "Padded.yaml",
                List.of("de.example.StressTest"));
        policyService.save(exercise(), change(edited, new SandboxPolicyChangeDTO.PolicyChangeDTO(" Padded.yaml", renamed, List.of("de.example.StressTest"))), user);
        assertThat(readPushed("Padded.yaml")).isPresent();
        assertThat(readPushed(" Padded.yaml")).isEmpty();
        assertThat(readPushed(STRESS_TEST_PATH)).hasValueSatisfying(content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy(value = \"Padded.yaml\")"));
    }

    @Test
    void refusesTwoPoliciesOfWhichOneIsTheDirectoryOfTheOther() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO file = withTestClasses(loadedPolicy(loaded), "Nested.yaml", List.of("de.example.SortingTest"));
        SandboxPolicyDocumentDTO below = withTestClasses(loadedPolicy(loaded), "Nested.yaml/Stress.yaml", List.of("de.example.StressTest"));
        SandboxPolicyChangeDTO overlapping = change(loaded, new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", file, List.of("de.example.SortingTest")),
                added(below, List.of("de.example.StressTest")));
        String headBefore = pushedHead();

        // Nested.yaml cannot be a file and a directory at once, so the change is refused before anything is written.
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), overlapping, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInvalidPath"));
        assertThat(pushedHead()).isEqualTo(headBefore);

        // Policies next to each other in a directory are fine.
        SandboxPolicyDocumentDTO sorting = withTestClasses(loadedPolicy(loaded), "policies/Sorting.yaml", List.of("de.example.SortingTest"));
        SandboxPolicyDocumentDTO stress = withTestClasses(loadedPolicy(loaded), "policies/Stress.yaml", List.of("de.example.StressTest"));
        policyService.save(exercise(), change(loaded, new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", sorting, List.of("de.example.SortingTest")),
                added(stress, List.of("de.example.StressTest"))), user);
        assertThat(readPushed("policies/Sorting.yaml")).isPresent();
        assertThat(readPushed("policies/Stress.yaml")).isPresent();
    }

    @Test
    void aRenamedPolicyCanBecomeTheDirectoryOfItsNewPath() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO renamed = withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml/Stress.yaml", BOTH_CLASSES);

        // The old policy file is deleted before the new one is written, so its path is free to become a directory.
        policyService.save(exercise(), change(loaded, new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", renamed, BOTH_CLASSES)), user);

        assertThat(readPushed("SecurityPolicy.yaml/Stress.yaml")).isPresent();
    }

    @Test
    void aFileThatIsNoPolicyStaysInTheWayWhenTheReferenceToItIsRemoved() throws Exception {
        pushToTests("build.gradle", "ext {\n    aresVersion = '2.3.0'\n}\n");
        pushToTests("notes.yaml", "notes:\n  - keep me\n");
        pushToTests(STRESS_TEST_PATH, STRESS_TEST.replace("value = \"SecurityPolicy.yaml\"", "value = \"notes.yaml\""));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO policy = loaded.policies().stream().filter(candidate -> candidate.policyPath().equals("SecurityPolicy.yaml")).findFirst().orElseThrow().document();
        SandboxPolicyDocumentDTO added = withTestClasses(policy, "notes.yaml/Stress.yaml", List.of("de.example.StressTest"));
        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO(loaded.baseCommitHash(), null,
                List.of(edited(policy, List.of("de.example.SortingTest")), added(added, List.of("de.example.StressTest"))), List.of("notes.yaml"));
        String headBefore = pushedHead();

        // Removing the reference keeps notes.yaml, since it holds no policy, so no policy can be written below it.
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInvalidPath"));
        assertThat(pushedHead()).isEqualTo(headBefore);
        assertThat(readPushed("notes.yaml")).contains("notes:\n  - keep me\n");
    }

    @Test
    void removingAReferenceToAFileThatIsNoPolicyKeepsTheFile() throws Exception {
        // With a version whose schema Artemis does not verify, an unrelated YAML mapping that an annotation names by mistake leaves the tests configured.
        pushToTests("build.gradle", "ext {\n    aresVersion = '2.3.0'\n}\n");
        pushToTests("notes.yaml", "notes:\n  - keep me\n");
        pushToTests(STRESS_TEST_PATH, STRESS_TEST.replace("value = \"SecurityPolicy.yaml\"", "value = \"notes.yaml\""));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO policy = loaded.policies().stream().filter(candidate -> candidate.policyPath().equals("SecurityPolicy.yaml")).findFirst().orElseThrow().document();
        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO(loaded.baseCommitHash(), null, List.of(edited(policy, BOTH_CLASSES)), List.of("notes.yaml"));

        assertThat(policyService.preview(exercise(), change).files()).extracting(SandboxPolicyPreviewDTO.FileDTO::path).doesNotContain("notes.yaml");
        policyService.save(exercise(), change, user);

        // The change removes the reference only; the file stays, since it holds no policy.
        assertThat(readPushed("notes.yaml")).contains("notes:\n  - keep me\n");
        assertThat(readPushed(STRESS_TEST_PATH)).hasValueSatisfying(source -> assertThat(source).contains("value = \"SecurityPolicy.yaml\"").doesNotContain("notes.yaml"));
    }

    @Test
    void editsAPolicyThatTheAnnotationsNameWithADotSegment() throws Exception {
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("value = \"SecurityPolicy.yaml\"", "value = \"./SecurityPolicy.yaml\""));
        pushToTests(STRESS_TEST_PATH, STRESS_TEST.replace("value = \"SecurityPolicy.yaml\"", "value = \"./SecurityPolicy.yaml\""));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());

        policyService.save(exercise(), change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES)), user);

        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).hasValueSatisfying(content -> assertThat(content).contains("logs/"));
    }

    @Test
    void previewShowsTheTestClassesWhoseAnnotationsTheChangeRewrites() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());

        SandboxPolicyPreviewDTO preview = policyService.preview(exercise(),
                change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testMergeSort", "de.example.StressTest"))));

        // Only the annotations change: the preview renders the policy as it is, which the review dialog leaves out, and shows the test class.
        assertThat(preview.files()).extracting(SandboxPolicyPreviewDTO.FileDTO::path).containsExactly(TestRepositoryFiles.POLICY_FILE_NAME, SORTING_TEST_PATH);
        assertThat(preview.files().getFirst()).satisfies(policy -> assertThat(policy.after()).isEqualTo(policy.before()));
        assertThat(preview.files().getLast()).satisfies(file -> {
            assertThat(file.path()).isEqualTo(SORTING_TEST_PATH);
            assertThat(file.before()).isEqualTo(SORTING_TEST);
            assertThat(file.after()).contains("@de.tum.cit.ase.ares.api.Policy\nclass SortingTest {")
                    .contains("    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n    @Test\n    void testMergeSort()");
        });
        // A preview of a single policy whose test is still assigned to another one shows the policy without the test classes.
        SandboxPolicyDocumentDTO other = withTestClasses(loadedPolicy(loaded), "OtherPolicy.yaml", List.of("de.example.StressTest"));
        SandboxPolicyChangeDTO singlePolicy = change(loaded, added(other, List.of("de.example.StressTest")));
        assertThat(policyService.preview(exercise(), singlePolicy).files()).extracting(SandboxPolicyPreviewDTO.FileDTO::path).containsExactly("OtherPolicy.yaml");
        assertThat(pushedHead()).isEqualTo(loaded.baseCommitHash());
    }

    @Test
    void previewReportsWhatThePinnedVersionDoesNotAccept() {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO withTestCase = withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml", List.of("de.example.SortingTest#testBubbleSort"));

        SandboxPolicyPreviewDTO testCasePreview = policyService.preview(exercise(), change(loaded, edited(withTestCase, BOTH_CLASSES)));

        assertThat(testCasePreview.verdict()).isEqualTo(CompatibilityVerdict.INCOMPATIBLE);
        assertThat(testCasePreview.problems()).singleElement().asString().contains("single test cases (de.example.SortingTest#testBubbleSort)");
    }

    @Test
    void commitsAChangedPolicyInOneCommitAndStartsTheBuilds() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO changed = withFiles(loadedPolicy(loaded), List.of(LOGS));
        String expected = policyService.preview(exercise(), change(loaded, edited(changed, BOTH_CLASSES))).files().getFirst().after();

        SandboxPolicySaveResultDTO result = policyService.save(exercise(),
                new SandboxPolicyChangeDTO(loaded.baseCommitHash(), "Allow writing logs", List.of(edited(changed, BOTH_CLASSES)), List.of()), user);

        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(expected);
        assertThat(result.configuration().status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(result.policies().baseCommitHash()).isEqualTo(pushedHead()).isNotEqualTo(loaded.baseCommitHash());
        assertThat(result.policies().lastCommit().authorName()).isEqualTo("Instructor");
        assertThat(loadedPolicy(result.policies()).files()).containsExactly(LOGS);
        assertThat(readPushed(SORTING_TEST_PATH)).contains(SORTING_TEST);
        try (var repository = new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().build(); RevWalk revWalk = new RevWalk(repository)) {
            RevCommit commit = revWalk.parseCommit(repository.resolve("refs/heads/main"));
            assertThat(commit.getFullMessage()).startsWith("Allow writing logs\n\n").contains("Sandbox-Action: policy");
            // The save is exactly one commit on top of the one the editor loaded.
            assertThat(commit.getParents()).extracting(RevCommit::name).containsExactly(loaded.baseCommitHash());
        }
        verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(pushedHead()), any(), any());
    }

    @Test
    void aNewPolicyIsUsedByTheTestClassesAssignedToIt() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO existing = withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml", List.of("de.example.SortingTest"));
        SandboxPolicyDocumentDTO stress = withTestClasses(loadedPolicy(loaded), "StressTests.yaml", List.of("de.example.StressTest"));

        SandboxPolicySaveResultDTO result = policyService.save(exercise(),
                change(loaded, edited(existing, List.of("de.example.SortingTest")), added(stress, List.of("de.example.StressTest"))), user);

        assertThat(readPushed("StressTests.yaml")).hasValueSatisfying(content -> assertThat(content).contains("- \"de.example.StressTest\"").doesNotContain("SortingTest"));
        assertThat(readPushed(STRESS_TEST_PATH)).hasValueSatisfying(content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy(value = \"StressTests.yaml\")"));
        assertThat(readPushed(SORTING_TEST_PATH)).contains(SORTING_TEST);
        assertThat(result.policies().policies()).extracting(SandboxPoliciesDTO.PolicyDTO::policyPath).containsExactly("SecurityPolicy.yaml", "StressTests.yaml");
        assertThat(result.policies().policies().getLast().assignedTests()).containsExactly("de.example.StressTest");
        assertThat(result.configuration().status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @Test
    void deactivatingDeletesEveryPolicyFileAndActivatingRestoresThem() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO existing = withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml", List.of("de.example.SortingTest"));
        SandboxPolicyDocumentDTO stress = withTestClasses(loadedPolicy(loaded), "StressTests.yaml", List.of("de.example.StressTest"));
        policyService.save(exercise(), change(loaded, edited(existing, List.of("de.example.SortingTest")), added(stress, List.of("de.example.StressTest"))), user);
        String defaultPolicy = readPushed("SecurityPolicy.yaml").orElseThrow();
        String stressPolicy = readPushed("StressTests.yaml").orElseThrow();

        activationService.deactivate(exercise(), user);

        assertThat(readPushed("SecurityPolicy.yaml")).isEmpty();
        assertThat(readPushed("StressTests.yaml")).isEmpty();

        activationService.activate(exercise(), "2.2.1", user);

        // Both policies come back as the instructor left them, not as newly generated ones.
        assertThat(readPushed("SecurityPolicy.yaml")).contains(defaultPolicy);
        assertThat(readPushed("StressTests.yaml")).contains(stressPolicy);
        assertThat(policyService.getPolicies(exercise()).policies()).extracting(SandboxPoliciesDTO.PolicyDTO::policyPath).containsExactly("SecurityPolicy.yaml",
                "StressTests.yaml");
    }

    @Test
    void refusesANewPolicyNoTestClassUses() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO unused = withTestClasses(loadedPolicy(loaded), "StressTests.yaml", List.of());

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded, added(unused, List.of())), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyUnused"));
        assertThat(pushedHead()).isEqualTo(loaded.baseCommitHash());
        assertThat(readPushed("StressTests.yaml")).isEmpty();
        // The review refuses it alike, before the instructor confirms the save, also the strict one of a suggestion, although no test class needs a rewrite.
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.preview(exercise(), change(loaded, added(unused, List.of()))))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyUnused"));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.previewAtUnchangedHead(exercise(), change(loaded, added(unused, List.of()))))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyUnused"));
    }

    @Test
    void refusesARemovalListedTwiceUnderTwoSpellingsOfItsPath() {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO twice = new SandboxPolicyChangeDTO(loaded.baseCommitHash(), null, List.of(), List.of("Old.yaml", "./Old.yaml"));

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.preview(exercise(), twice))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyDuplicate"));
    }

    @Test
    void refusesTheCommitIfThePolicyChangedSinceItWasLoaded() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO changed = withFiles(loadedPolicy(loaded), List.of(LOGS));
        pushToTests(TestRepositoryFiles.POLICY_FILE_NAME, POLICY.replace("ThreadLocalRandom", "ForkJoinPool"));
        String concurrentHead = pushedHead();

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(changed, BOTH_CLASSES)), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(concurrentHead);
        verify(localVCPushProcessingService, never()).processNewPushWithoutVersion(any(), any(), any());
    }

    @Test
    void refusesTheCommitIfATestMethodGotAnOverrideSinceThePoliciesWereLoaded() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.policies().getFirst().assignedTests()).containsExactlyElementsOf(BOTH_CLASSES);
        SandboxPolicyDocumentDTO changed = withFiles(loadedPolicy(loaded), List.of(LOGS));
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testBubbleSort()", "    @de.tum.cit.ase.ares.api.Policy\n    @Test\n    void testBubbleSort()"));
        String concurrentHead = pushedHead();

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(changed, BOTH_CLASSES)), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(concurrentHead);
        assertThat(readPushed(SORTING_TEST_PATH))
                .hasValueSatisfying(content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy\n    @Test\n    void testBubbleSort()"));
    }

    @Test
    void refusesTheCommitIfATestWasAddedToAClassAssignedCaseByCaseSinceThePoliciesWereLoaded() throws Exception {
        String withOverride = SORTING_TEST.replace("    @Test\n    void testBubbleSort()", "    @de.tum.cit.ase.ares.api.Policy\n    @Test\n    void testBubbleSort()");
        pushToTests(SORTING_TEST_PATH, withOverride);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.policies().getFirst().assignedTests()).containsExactly("de.example.SortingTest#testMergeSort", "de.example.StressTest");
        SandboxPolicyDocumentDTO changed = withFiles(loadedPolicy(loaded), List.of(LOGS));
        pushToTests(SORTING_TEST_PATH, withOverride.replace("    @Test\n    void testMergeSort() {\n    }",
                "    @Test\n    void testMergeSort() {\n    }\n\n    @Test\n    void testQuickSort() {\n    }"));

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(changed, List.of("de.example.SortingTest#testMergeSort", "de.example.StressTest"))), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
    }

    @Test
    void acceptsTheCommitIfOnlyATestOfAClassAssignedAsAWholeChanged() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO changed = withFiles(loadedPolicy(loaded), List.of(LOGS));
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testMergeSort() {\n    }",
                "    @Test\n    void testMergeSort() {\n    }\n\n    @Test\n    void testQuickSort() {\n    }"));

        policyService.save(exercise(), change(loaded, edited(changed, BOTH_CLASSES)), user);

        assertThat(loadedPolicy(policyService.getPolicies(exercise())).files()).containsExactly(LOGS);
        // The commit keeps the test case added meanwhile.
        assertThat(readPushed(SORTING_TEST_PATH)).hasValueSatisfying(content -> assertThat(content).contains("    @Test\n    void testQuickSort() {\n    }"));
    }

    @Test
    void refusesSplittingAClassAssignedAsAWholeIfATestWasAddedToItSinceThePoliciesWereLoaded() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.policies().getFirst().assignedTests()).containsExactlyElementsOf(BOTH_CLASSES);
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testMergeSort() {\n    }",
                "    @Test\n    void testMergeSort() {\n    }\n\n    @Test\n    void testQuickSort() {\n    }"));
        String concurrentHead = pushedHead();

        // Releasing testBubbleSort would release testQuickSort as well, which the editor never showed.
        SandboxPolicyChangeDTO split = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testMergeSort", "de.example.StressTest")));
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), split, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(concurrentHead);
        // The review refuses it the same way, at the commit it previews, so it never offers to save it.
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.preview(exercise(), split))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
    }

    @Test
    void refusesSplittingAClassWhoseAnnotationGotAnotherWithinPathSinceThePoliciesWereLoaded() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        String withinTest = SORTING_TEST.replace("Policy(value = \"SecurityPolicy.yaml\")\nclass", "Policy(value = \"SecurityPolicy.yaml\", withinPath = \"test\")\nclass");
        pushToTests(SORTING_TEST_PATH, withinTest);
        String concurrentHead = pushedHead();

        // The split would copy a withinPath to the annotation of testMergeSort that the editor never showed.
        assertThatExceptionOfType(ConflictException.class).isThrownBy(
                () -> policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testMergeSort", "de.example.StressTest"))), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(concurrentHead);
    }

    @Test
    void namesTheProblemOfAnAssignmentThatTheCommitWouldRefuseToRewriteButStillShowsThePolicy() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), List.of("de.example.SortingTest#missing", "de.example.StressTest")));

        SandboxPolicyPreviewDTO preview = policyService.preview(exercise(), change);

        // The policy still shows, e.g. in the preview of one policy while the change is being edited, but the review cannot save the change as it is.
        assertThat(preview.files()).extracting(SandboxPolicyPreviewDTO.FileDTO::path).containsExactly(TestRepositoryFiles.POLICY_FILE_NAME);
        assertThat(preview.assignmentProblem()).contains("de.example.SortingTest#missing");
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user));
        assertThat(policyService.preview(exercise(), change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES))).assignmentProblem()).isNull();
    }

    @Test
    void refusesSplittingAClassWhereAMemberTypeNamedDeShadowsThePackageOfTheNewMethodAnnotation() throws Exception {
        // Inside the class, de of @de.tum.cit.ase.ares.api.Policy would refer to the member type, so the split source would not compile.
        String withMemberType = SORTING_TEST.replace("    @Test\n    void testMergeSort() {\n    }",
                "    static class de {\n    }\n\n    @Test\n    void testMergeSort() {\n    }");
        assertThat(withMemberType).isNotEqualTo(SORTING_TEST);
        pushToTests(SORTING_TEST_PATH, withMemberType);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        String headBefore = pushedHead();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(
                () -> policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testMergeSort", "de.example.StressTest"))), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyAresPackageShadowed"));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void refusesAMethodWhoseTestAnnotationATypeOfItsPackageShadowsButAssignsAFullyQualifiedTestOfTheSameClass() throws Exception {
        // de.example.Test shadows the Test of the wildcard import (JLS 6.4.1), so JUnit does not run helper; testMergeSort names JUnit fully qualified.
        pushToTests("test/de/example/Test.java", "package de.example;\n\nclass Test {\n}\n");
        pushToTests(SORTING_TEST_PATH,
                SORTING_TEST.replace("import org.junit.jupiter.api.Test;", "import org.junit.jupiter.api.*;")
                        .replace("    @Test\n    void testBubbleSort()", "    @Test\n    void helper()")
                        .replace("    @Test\n    void testMergeSort()", "    @org.junit.jupiter.api.Test\n    void testMergeSort()"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        String headBefore = pushedHead();

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(
                        () -> policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#helper", "de.example.StressTest"))), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyUnknownTest"));
        assertThat(pushedHead()).isEqualTo(headBefore);

        policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testMergeSort", "de.example.StressTest"))), user);
        assertThat(policyService.getPolicies(exercise()).policies().getFirst().assignedTests()).containsExactly("de.example.SortingTest#testMergeSort", "de.example.StressTest");
    }

    @Test
    void acceptsSplittingAClassAssignedAsAWholeIfOnlyTheBodyOfOneOfItsTestsChanged() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        pushToTests(SORTING_TEST_PATH,
                SORTING_TEST.replace("    @Test\n    void testMergeSort() {\n    }", "    @Test\n    void testMergeSort() {\n        int[] values = { 3, 1, 2 };\n    }"));

        policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testMergeSort", "de.example.StressTest"))), user);

        assertThat(policyService.getPolicies(exercise()).policies().getFirst().assignedTests()).containsExactly("de.example.SortingTest#testMergeSort", "de.example.StressTest");
        // The split rewrites only the annotations of the pushed source, so the edit of the body stays.
        String editedBody = "    void testMergeSort() {\n        int[] values = { 3, 1, 2 };\n    }";
        assertThat(readPushed(SORTING_TEST_PATH)).hasValueSatisfying(content -> assertThat(content).contains(editedBody));
    }

    @Test
    void aSuggestedChangeThatWritesNothingNewAnswersWithTheCommitItWasMadeForAlthoughSomeonePushedSince() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO unchanged = change(loaded, edited(loadedPolicy(loaded), loaded.policies().getFirst().assignedTests()));
        // Someone pushes after the change was checked against the commit it was made for, but before the save reads its commit back.
        afterNextCheckout = () -> pushToTests("README.md", "Edited in the online editor");

        assertThat(policyService.saveAtUnchangedHead(exercise(), unchanged, user)).isEqualTo(loaded.baseCommitHash());
        assertThat(pushedHead()).isNotEqualTo(loaded.baseCommitHash());
    }

    @Test
    void aRetryOfASuggestedChangeThatWroteNothingNewIsAcceptedAlsoAfterTheBranchMovedOn() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO unchanged = change(loaded, edited(loadedPolicy(loaded), loaded.policies().getFirst().assignedTests()));
        assertThat(policyService.saveAtUnchangedHead(exercise(), unchanged, user)).isEqualTo(loaded.baseCommitHash());

        // The answer was lost, and someone pushed an unrelated commit before the same request was sent again; no commit carries the fingerprint of the change.
        pushToTests("README.md", "Edited in the online editor");

        assertThat(policyService.saveAtUnchangedHead(exercise(), unchanged, user)).isEqualTo(loaded.baseCommitHash());
        // Another change still needs the head it was made for.
        SandboxPolicyChangeDTO other = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES));
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.saveAtUnchangedHead(exercise(), other, user));
    }

    @Test
    void aSuggestedChangeThatWroteNothingNewIsAcceptedAlsoIfTheRepositoryCannotBeReadAfterwardsAndARetryFollowsAPush() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO unchanged = change(loaded, edited(loadedPolicy(loaded), loaded.policies().getFirst().assignedTests()));
        // After the save looked whether an earlier change still waits for its processing, the tests repository can no longer be opened to read the change back.
        afterNextCheckout = () -> testsOpensBeforeFailure = 1;
        try {
            assertThat(policyService.saveAtUnchangedHead(exercise(), unchanged, user)).isEqualTo(loaded.baseCommitHash());
        }
        finally {
            testsOpensBeforeFailure = -1;
            testsOpenFails = false;
        }

        // The acceptance was kept, so the same request after an unrelated push gets the same commit instead of a conflict.
        pushToTests("README.md", "Edited in the online editor");

        assertThat(policyService.saveAtUnchangedHead(exercise(), unchanged, user)).isEqualTo(loaded.baseCommitHash());
    }

    @Test
    void aSuggestedChangeWhoseCommitIsGoneAfterItsPushDoesNotNameTheCommitItWasMadeFor() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES));
        // Someone replaces the history with the commit the change was made for after the push, but before the save reads its commit back.
        doAnswer(_ -> {
            try (var repository = new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().build()) {
                RefUpdate update = repository.updateRef("refs/heads/main");
                update.setNewObjectId(ObjectId.fromString(loaded.baseCommitHash()));
                update.setForceUpdate(true);
                update.update();
            }
            return null;
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        // The commit the change was made for never held it, so the save is reported as saved but not read rather than as that commit.
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.saveAtUnchangedHead(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicySavedButNotRead"));
        assertThat(pushedHead()).isEqualTo(loaded.baseCommitHash());
    }

    @Test
    void acceptsSplittingASubclassIfItsSuperclassOnlyAddedATestThatTheSubclassOverrides() throws Exception {
        String moreSortingTestPath = "test/de/example/MoreSortingTest.java";
        pushToTests(moreSortingTestPath, """
                package de.example;

                import org.junit.jupiter.api.Test;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
                class MoreSortingTest extends SortingTest {

                    @Test
                    void testQuickSort() {
                    }
                }
                """);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        List<String> testClasses = new ArrayList<>(loadedPolicy(loaded).testClasses());
        if (!testClasses.contains("de.example.MoreSortingTest")) {
            testClasses.add("de.example.MoreSortingTest");
        }
        // The superclass gets a test that the subclass overrides, so the subclass runs the same tests as before.
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testMergeSort() {\n    }",
                "    @Test\n    void testMergeSort() {\n    }\n\n    @Test\n    void testQuickSort() {\n    }"));
        List<String> split = new ArrayList<>(loaded.policies().getFirst().assignedTests());
        // The subclass is assigned test by test, its inherited tests included.
        split.remove("de.example.MoreSortingTest");
        split.addAll(List.of("de.example.MoreSortingTest#testBubbleSort", "de.example.MoreSortingTest#testMergeSort", "de.example.MoreSortingTest#testQuickSort"));

        policyService.save(exercise(), change(loaded, edited(withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml", testClasses), split)), user);

        // Saved without a conflict; every test of the subclass is assigned, so the class is assigned as a whole.
        assertThat(policyService.getPolicies(exercise()).policies().getFirst().assignedTests()).contains("de.example.MoreSortingTest");
    }

    @Test
    void acceptsSplittingASubclassIfItsSuperclassAddedATestThatAMethodOfTheSubclassWithoutTestAnnotationOverrides() throws Exception {
        String moreSortingTestPath = "test/de/example/MoreSortingTest.java";
        pushToTests(moreSortingTestPath, """
                package de.example;

                import org.junit.jupiter.api.Test;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
                class MoreSortingTest extends SortingTest {

                    @Test
                    void testQuickSort() {
                    }

                    void skipped() {
                    }
                }
                """);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        List<String> testClasses = new ArrayList<>(loadedPolicy(loaded).testClasses());
        if (!testClasses.contains("de.example.MoreSortingTest")) {
            testClasses.add("de.example.MoreSortingTest");
        }
        // The superclass gets a test that a method of the subclass without a test annotation overrides, so JUnit runs no new test in the subclass.
        pushToTests(SORTING_TEST_PATH,
                SORTING_TEST.replace("    @Test\n    void testMergeSort() {\n    }", "    @Test\n    void testMergeSort() {\n    }\n\n    @Test\n    void skipped() {\n    }"));
        List<String> split = new ArrayList<>(loaded.policies().getFirst().assignedTests());
        // The subclass is assigned test by test, its inherited tests included.
        split.remove("de.example.MoreSortingTest");
        split.addAll(List.of("de.example.MoreSortingTest#testBubbleSort", "de.example.MoreSortingTest#testMergeSort", "de.example.MoreSortingTest#testQuickSort"));

        policyService.save(exercise(), change(loaded, edited(withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml", testClasses), split)), user);

        // Saved without a conflict; every test of the subclass is assigned, so the class is assigned as a whole.
        assertThat(policyService.getPolicies(exercise()).policies().getFirst().assignedTests()).contains("de.example.MoreSortingTest");
    }

    @Test
    void refusesSplittingASubclassIfAnInheritedMemberTypeMakesItsMethodAnOverloadOfAReplacedTestOfItsSuperclass() throws Exception {
        // The superclass declares a member type Date, which shadows the import of java.util.Date in the subclass, so runs(Date) of the subclass takes a
        // SortingTest.Date and overrides no test.
        String withMemberType = SORTING_TEST.replace("class SortingTest {\n", "class SortingTest {\n\n    public static class Date {\n    }\n")
                .replace("    @Test\n    void testMergeSort() {\n    }", "    @Test\n    void testMergeSort() {\n    }\n\n    @Test\n    void runs(java.sql.Date date) {\n    }");
        pushToTests(SORTING_TEST_PATH, withMemberType);
        String moreSortingTestPath = "test/de/example/MoreSortingTest.java";
        pushToTests(moreSortingTestPath, """
                package de.example;

                import java.util.Date;

                import org.junit.jupiter.api.Test;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
                class MoreSortingTest extends SortingTest {

                    @Test
                    void testQuickSort() {
                    }

                    void runs(Date date) {
                    }
                }
                """);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        List<String> testClasses = new ArrayList<>(loadedPolicy(loaded).testClasses());
        if (!testClasses.contains("de.example.MoreSortingTest")) {
            testClasses.add("de.example.MoreSortingTest");
        }
        List<String> split = new ArrayList<>(loaded.policies().getFirst().assignedTests());
        split.remove("de.example.MoreSortingTest");
        split.addAll(List.of("de.example.MoreSortingTest#testBubbleSort", "de.example.MoreSortingTest#testMergeSort", "de.example.MoreSortingTest#runs",
                "de.example.MoreSortingTest#testQuickSort"));
        SandboxPolicyChangeDTO change = change(loaded, edited(withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml", testClasses), split));
        // The superclass replaces its test by runs(java.util.Date) under the same name, which the method of the subclass only overloads, so the subclass
        // runs a test the review never showed.
        pushToTests(SORTING_TEST_PATH, withMemberType.replace("void runs(java.sql.Date date)", "void runs(java.util.Date date)"));
        String headBefore = pushedHead();

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void refusesAChangeThatMakesTheTestsRepositoryLargerThanItsLimit() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        // The repository may not grow at all; a policy with one more file permission makes it larger.
        maxRepositorySizeBytes = sizeOfFilesAtHead();
        SandboxPolicyDocumentDTO larger = withFiles(loadedPolicy(loaded), List.of(LOGS));
        String headBefore = pushedHead();

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(larger, loaded.policies().getFirst().assignedTests())), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).startsWith(StagedContentValidator.ERROR_KEY));
        assertThat(pushedHead()).isEqualTo(headBefore);
        verifyNoInteractions(localVCPushProcessingService);
    }

    @Test
    void refusesTheCommitIfSomeonePushesWhileItIsPrepared() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO changed = withFiles(loadedPolicy(loaded), List.of(LOGS));
        afterNextCheckout = () -> pushToTests(STRESS_TEST_PATH,
                STRESS_TEST.replace("Policy(value = \"SecurityPolicy.yaml\")", "Policy(value = \"SecurityPolicy.yaml\", activated = false)"));

        // A conflict, so the editor offers to reload instead of a retry of the same commit.
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(changed, BOTH_CLASSES)), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxConcurrentChange"));
        assertThat(readPushed(STRESS_TEST_PATH)).hasValueSatisfying(content -> assertThat(content).contains("Policy(value = \"SecurityPolicy.yaml\", activated = false)"));
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(POLICY);
    }

    @Test
    void aSuggestedChangeCountsAsSavedIfItsEarlierSendPushedItWhileTheRetryWasPrepared() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest")));
        // The earlier send, which timed out in the client, pushes only after the retry checked out the repository, so the push of the retry is refused. The
        // retry commits only after that push, and a second later, so that its commit differs from the one of the earlier send, which would otherwise be the
        // same commit, see the next test.
        afterNextCheckout = () -> {
            policyService.saveAtUnchangedHead(exercise(), change, user);
            sleepPastTheSecondOfTheCommit();
        };

        String saved = policyService.saveAtUnchangedHead(exercise(), change, user);

        assertThat(saved).isEqualTo(pushedHead());
        // The earlier send processed the change; the retry neither commits nor processes it again.
        verify(localVCPushProcessingService, times(1)).processNewPushWithoutVersion(anyString(), any(), any());
    }

    @Test
    void aSuggestedChangeIsNotProcessedAgainIfItsEarlierSendPushedTheSameCommit() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest")));
        // Within the same second, the earlier send creates the very commit the retry creates, so the push of the retry finds it on the server.
        afterNextCheckout = () -> policyService.saveAtUnchangedHead(exercise(), change, user);
        long second = startOfANewSecond();

        String saved = policyService.saveAtUnchangedHead(exercise(), change, user);

        // A commit records its time in seconds; only if both commits fell into the same one, this test exercised the case it is about.
        assumeTrue(System.currentTimeMillis() / 1000 == second, "The commits fell into different seconds");
        assertThat(saved).isEqualTo(pushedHead());
        verify(localVCPushProcessingService, times(1)).processNewPushWithoutVersion(anyString(), any(), any());
    }

    /** @return the second that just started, so that what follows likely happens within it */
    private static long startOfANewSecond() {
        long now = System.currentTimeMillis();
        try {
            Thread.sleep(1000 - now % 1000);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        return System.currentTimeMillis() / 1000;
    }

    /** Waits until the second changes, because a commit records its time in seconds. */
    private static void sleepPastTheSecondOfTheCommit() {
        try {
            Thread.sleep(1100);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Test
    void aSuggestedChangeIsRefusedAsMadeForAnOlderRepositoryIfSomeoneElsePushesWhileItIsPrepared() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest")));
        afterNextCheckout = () -> pushToTests("README.md", "Edited in the online editor");

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.saveAtUnchangedHead(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxRepositoryChanged"));
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(POLICY);
    }

    @Test
    void aRejectedSaveReplaysTheTestCaseDiscoveryThatBuildResultsSkippedWhileItHeldTheBoundary() throws Exception {
        when(mutationApi.isCoordinationEnabled()).thenReturn(true);
        when(mutationApi.claimExternalMutationSlot(1L)).thenReturn("save");
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO changed = withFiles(loadedPolicy(loaded), List.of(LOGS));
        // Another push lands after the checkout; its build result may arrive while the rejected save holds the boundary and skip its discovery.
        afterNextCheckout = () -> pushToTests(STRESS_TEST_PATH,
                STRESS_TEST.replace("Policy(value = \"SecurityPolicy.yaml\")", "Policy(value = \"SecurityPolicy.yaml\", activated = false)"));

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(changed, BOTH_CLASSES)), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxConcurrentChange"));

        // Once the boundary is released, the skipped discovery is replayed; the rejected save starts no build.
        InOrder order = inOrder(mutationApi, feedbackCreationService);
        order.verify(mutationApi).claimExternalMutationSlot(1L);
        order.verify(mutationApi).clearExternalMutationSlot(1L, "save");
        order.verify(feedbackCreationService).replaySkippedTestCaseDiscovery(1L);
        verify(localVCPushProcessingService, never()).processNewPushWithoutVersion(anyString(), any(), any());
    }

    @Test
    void aSaveReplaysTheSkippedTestCaseDiscoveryBeforeItAdmitsItsBuilds() throws Exception {
        when(mutationApi.isCoordinationEnabled()).thenReturn(true);
        when(mutationApi.claimExternalMutationSlot(1L)).thenReturn("save");
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());

        policyService.save(exercise(), change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES)), user);

        InOrder order = inOrder(mutationApi, feedbackCreationService, localVCPushProcessingService);
        order.verify(mutationApi).clearExternalMutationSlot(1L, "save");
        order.verify(feedbackCreationService).replaySkippedTestCaseDiscovery(1L);
        order.verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(pushedHead()), any(), any());
    }

    @Test
    void anUnrelatedCommitSinceLoadingDoesNotConflict() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO changed = withFiles(loadedPolicy(loaded), List.of(LOGS));
        pushToTests("README.md", "Edited in the online editor");

        policyService.save(exercise(), change(loaded, edited(changed, BOTH_CLASSES)), user);

        assertThat(readPushed("README.md")).contains("Edited in the online editor");
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).hasValueSatisfying(content -> assertThat(content).contains("\"logs/\""));
    }

    @Test
    void refusesAPolicyThePinnedVersionDoesNotAccept() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        // Ares 2.2.1 reads every entry of theFollowingClassesAreTestClasses as a class, so it does not accept a single test case there.
        SandboxPolicyDocumentDTO withTestCase = withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml",
                List.of("de.example.SortingTest#testBubbleSort", "de.example.SortingTest", "de.example.StressTest"));

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(withTestCase, BOTH_CLASSES)), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyVersionIncompatible"));
        assertThat(pushedHead()).isEqualTo(loaded.baseCommitHash());
    }

    @Test
    void refusesATestThatIsAssignedToTwoPolicies() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO stress = withTestClasses(loadedPolicy(loaded), "StressTests.yaml", List.of("de.example.StressTest"));
        SandboxPolicyDocumentDTO sorting = withTestClasses(loadedPolicy(loaded), "SortingTests.yaml", List.of("de.example.SortingTest"));

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> policyService.save(exercise(), change(loaded, added(stress, List.of("de.example.StressTest"))), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyTestAssignedTwice"));
        // A whole class and one of its test cases cannot use two policies.
        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> policyService.save(exercise(),
                        change(loaded, edited(loadedPolicy(loaded), BOTH_CLASSES), added(sorting, List.of("de.example.SortingTest#testBubbleSort"))), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyTestAssignedTwice"));
    }

    @Test
    void refusesToRewriteAPolicyTheEditorShowsReadOnly() throws Exception {
        // Only the rules of Ares 2.2.1 are known, so a policy with a field the editor does not know stays configured for a newer version.
        pushToTests("build.gradle", "ext {\n    aresVersion = '2.3.0'\n}\n");
        pushToTests(TestRepositoryFiles.POLICY_FILE_NAME,
                POLICY.replace("  theFollowingResourceAccessesArePermitted:", "  aFieldAresDoesNotKnow: 1\n  theFollowingResourceAccessesArePermitted:"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO document = withFiles(PolicyDocuments.parse("SecurityPolicy.yaml", POLICY, null).document(), List.of(LOGS));

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(document, BOTH_CLASSES)), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyReadOnly"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "../SecurityPolicy.yaml", "Policy.txt", "/etc/SecurityPolicy.yaml", "Stress\"Tests.yaml" })
    void refusesAnInvalidPolicyPath(String policyPath) {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO document = withTestClasses(loadedPolicy(loaded), policyPath, List.of("de.example.StressTest"));

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> policyService.save(exercise(), change(loaded, added(document, List.of("de.example.StressTest"))), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInvalidPath"));
    }

    @Test
    void refusesAChangeWithAnEmptyEntryAsInvalidInput() {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        List<SandboxPolicyChangeDTO.PolicyChangeDTO> noPolicy = new ArrayList<>();
        noPolicy.add(null);
        List<String> noTest = new ArrayList<>(BOTH_CLASSES);
        noTest.add(null);

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> policyService.preview(exercise(), new SandboxPolicyChangeDTO(loaded.baseCommitHash(), null, noPolicy, List.of())))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyNoChange"));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), noTest)), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyNoChange"));
    }

    @Test
    void refusesAChangeWithoutTheCommitItIsBasedOn() {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> policyService.save(exercise(), new SandboxPolicyChangeDTO(null, null, List.of(edited(loadedPolicy(loaded), BOTH_CLASSES)), List.of()), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyNoBaseCommit"));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyNoChange"));
    }

    @Test
    void refusesInvalidValues() {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO document = withFiles(loadedPolicy(loaded), List.of(new SandboxPolicyDocumentDTO.FilePermissionDTO("logs/", false, false, false, false, false)));

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.preview(exercise(), change(loaded, edited(document, BOTH_CLASSES))))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInvalid"));
    }

    @Test
    void refusesToCommitAResourceListedTwice() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        String headBefore = pushedHead();
        SandboxPolicyDocumentDTO twice = withFiles(loadedPolicy(loaded), List.of(LOGS, LOGS));

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(twice, BOTH_CLASSES)), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInvalid"));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void assignsSingleTestCasesWithAnnotationsOnTheirMethods() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO stress = withTestClasses(loadedPolicy(loaded), "StressTests.yaml", List.of("de.example.SortingTest"));

        SandboxPolicySaveResultDTO result = policyService.save(exercise(),
                change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testBubbleSort", "de.example.StressTest")),
                        added(stress, List.of("de.example.SortingTest#testMergeSort"))),
                user);

        assertThat(readPushed(SORTING_TEST_PATH)).hasValueSatisfying(content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy\nclass SortingTest {")
                .contains("    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n    @Test\n    void testBubbleSort()")
                .contains("    @de.tum.cit.ase.ares.api.Policy(value = \"StressTests.yaml\")\n    @Test\n    void testMergeSort()"));
        assertThat(readPushed(STRESS_TEST_PATH)).contains(STRESS_TEST);
        assertThat(result.configuration().status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(result.policies().policies()).extracting(SandboxPoliciesDTO.PolicyDTO::assignedTests)
                .containsExactly(List.of("de.example.SortingTest#testBubbleSort", "de.example.StressTest"), List.of("de.example.SortingTest#testMergeSort"));

        // Assigning both test cases to one policy again makes the class annotation point to it, so test cases added later use it too.
        SandboxPoliciesDTO reloaded = result.policies();
        SandboxPolicyDocumentDTO keptStress = reloaded.policies().getLast().document();
        policyService.save(exercise(), new SandboxPolicyChangeDTO(reloaded.baseCommitHash(), null, List.of(edited(reloaded.policies().getFirst().document(), BOTH_CLASSES)),
                List.of(keptStress.policyPath())), user);

        assertThat(readPushed(SORTING_TEST_PATH)).contains(SORTING_TEST);
        assertThat(readPushed("StressTests.yaml")).isEmpty();
    }

    @Test
    void answersWithTheSavedPoliciesAlsoIfSomeoneRewritesTheHistoryRightAfterTheSave() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        String headBefore = pushedHead();
        SandboxPolicyDocumentDTO withLogs = withFiles(loadedPolicy(loaded), List.of(LOGS));
        // Right after the push, someone force-pushes the branch back to the commit before the save, which removes the saved commit from its history.
        doAnswer(_ -> {
            try (var repository = new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().build()) {
                var update = repository.updateRef("refs/heads/main");
                update.setNewObjectId(ObjectId.fromString(headBefore));
                update.setForceUpdate(true);
                update.update();
            }
            return null;
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        SandboxPolicySaveResultDTO result = policyService.save(exercise(), change(loaded, edited(withLogs, loaded.policies().getFirst().assignedTests())), user);

        // The answer shows the policies of the saved commit, not the ones before the save.
        assertThat(pushedHead()).isEqualTo(headBefore);
        assertThat(result.policies().baseCommitHash()).isNotEqualTo(headBefore);
        assertThat(result.policies().policies().getFirst().document().files()).contains(LOGS);
    }

    @Test
    void rewritesATestClassWhoseFileNameContainsABackslash() throws Exception {
        // On this file system, a backslash is part of the file name, not a separator, so the annotation of the class is found and rewritten.
        String path = "test/de/example/Slash\\Test.java";
        pushToTests(path, STRESS_TEST.replace("class StressTest", "class SlashTest"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.policies().getFirst().assignedTests()).contains("de.example.SlashTest");

        policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), BOTH_CLASSES),
                added(withTestClasses(loadedPolicy(loaded), "Slash.yaml", List.of("de.example.SlashTest")), List.of("de.example.SlashTest"))), user);

        assertThat(readPushed(path)).hasValueSatisfying(content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy(value = \"Slash.yaml\")"));
        assertThat(policyService.getPolicies(exercise()).policies()).extracting(SandboxPoliciesDTO.PolicyDTO::policyPath).contains("Slash.yaml");
    }

    @Test
    void reportsAChangeThatWasSavedButCouldNotBeReadBackApartFromAFailedSave() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest")),
                added(withTestClasses(loadedPolicy(loaded), "StressTests.yaml", List.of("de.example.StressTest")), List.of("de.example.StressTest")));
        doAnswer(_ -> {
            testsReadFails = true;
            return null;
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        // The change is pushed and processed, so the editor must not report that nothing was saved.
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicySavedButNotRead"));
        testsReadFails = false;
        assertThat(readPushed("StressTests.yaml")).isPresent();
        verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(pushedHead()), any(), any());
    }

    @Test
    void aRetryAfterAFailedProcessingResumesItInsteadOfConflictingWithItself() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest")),
                added(withTestClasses(loadedPolicy(loaded), "StressTests.yaml", List.of("de.example.StressTest")), List.of("de.example.StressTest")));
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user));
        String pushed = pushedHead();

        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());
        policyService.save(exercise(), change, user);

        assertThat(pushedHead()).isEqualTo(pushed);
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(eq(pushed), any(), any());

        // Another change from the same base commit is still a conflict.
        SandboxPolicyChangeDTO other = change(loaded, edited(loadedPolicy(loaded), BOTH_CLASSES));
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), other, user));
    }

    @Test
    void aRetryResumesTheProcessingAtTheHeadThatAPushAfterItsCheckoutAdvanced() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest")),
                added(withTestClasses(loadedPolicy(loaded), "StressTests.yaml", List.of("de.example.StressTest")), List.of("de.example.StressTest")));
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxProcessingFailed"));
        String pushed = pushedHead();

        // Another push, e.g. one that adds a test, lands after the retry checked out the change; the older head of the checkout would build without it.
        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());
        afterNextCheckout = () -> pushToTests("test/de/example/LaterTest.java", STRESS_TEST.replace("class StressTest", "class LaterTest"));
        SandboxPolicySaveResultDTO saved = policyService.save(exercise(), change, user);

        String later = pushedHead();
        assertThat(later).isNotEqualTo(pushed);
        verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(later), any(), any());
        // Only the first, failed attempt processed the commit of the change.
        verify(localVCPushProcessingService, times(1)).processNewPushWithoutVersion(eq(pushed), any(), any());
        // The answer names the commit of the change, not the later one.
        assertThat(saved.policies().baseCommitHash()).isEqualTo(pushed);
        assertThat(saved.policies().policies()).extracting(SandboxPoliciesDTO.PolicyDTO::policyPath).contains("StressTests.yaml");
    }

    @Test
    void holdsTheLiveSaveBoundaryOnlyWhileItPushesAndCreatesTheVersionAndAdmitsTheBuildsAfterwards() throws Exception {
        when(mutationApi.isCoordinationEnabled()).thenReturn(true);
        when(mutationApi.claimExternalMutationSlot(1L)).thenReturn("save");
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest")),
                added(withTestClasses(loadedPolicy(loaded), "StressTests.yaml", List.of("de.example.StressTest")), List.of("de.example.StressTest")));

        policyService.save(exercise(), change, user);

        // The version is created while the save holds the boundary, which a competing writer could hold afterwards; a build result that arrived while it is
        // held would skip the discovery of its test cases, so the builds are admitted only after its release.
        String pushed = pushedHead();
        InOrder order = inOrder(mutationApi, localVCPushProcessingService);
        order.verify(mutationApi).claimExternalMutationSlot(1L);
        order.verify(localVCPushProcessingService).createExerciseVersionOfPush(eq(pushed), any(), eq(user));
        order.verify(mutationApi).clearExternalMutationSlot(1L, "save");
        order.verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(pushed), any(), any());

        // A retry of the processed change neither holds the boundary, during which a build result of the change would lose its test cases, nor builds again.
        policyService.save(exercise(), change, user);
        verify(mutationApi, times(1)).claimExternalMutationSlot(1L);
        verify(localVCPushProcessingService, times(1)).processNewPushWithoutVersion(anyString(), any(), any());
    }

    @Test
    void aSaveWhoseDeferredProcessingFailsIsResumedByARetry() throws Exception {
        when(mutationApi.isCoordinationEnabled()).thenReturn(true);
        when(mutationApi.claimExternalMutationSlot(1L)).thenReturn("save");
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest")),
                added(withTestClasses(loadedPolicy(loaded), "StressTests.yaml", List.of("de.example.StressTest")), List.of("de.example.StressTest")));
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        // The release of the boundary runs the processing and reports its failure, like the save itself did before.
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxProcessingFailed"));
        String pushed = pushedHead();

        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());
        // The retry creates the version while it holds the processing lease, so another request cannot complete the processing in between and admit builds
        // whose results would arrive while the retry holds the boundary.
        AtomicReference<Boolean> leaseFreeDuringVersion = new AtomicReference<>();
        doAnswer(_ -> {
            Thread other = Thread.ofVirtual().start(() -> {
                DistributedLock lease = distributedDataProvider.getLock("sandboxProcessing:1");
                boolean taken = lease.tryLock(Duration.ZERO);
                if (taken) {
                    lease.unlock();
                }
                leaseFreeDuringVersion.set(taken);
            });
            other.join();
            return null;
        }).when(localVCPushProcessingService).createExerciseVersionOfPush(anyString(), any(), any());
        policyService.save(exercise(), change, user);
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(eq(pushed), any(), any());
        // The retry held the boundary again while it created the version of the unprocessed change.
        verify(mutationApi, times(2)).clearExternalMutationSlot(1L, "save");
        assertThat(leaseFreeDuringVersion.get()).isFalse();
    }

    @Test
    void aRetryResumesTheProcessingAlsoAfterAnUnrelatedCommitBeforeTheChange() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        pushToTests("README.md", "An unrelated change\n");
        String unrelated = pushedHead();
        assertThat(unrelated).isNotEqualTo(loaded.baseCommitHash());
        SandboxPolicyChangeDTO change = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest")),
                added(withTestClasses(loadedPolicy(loaded), "StressTests.yaml", List.of("de.example.StressTest")), List.of("de.example.StressTest")));
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user));
        String pushed = pushedHead();
        // The change was saved on top of the unrelated commit, not on the commit the editor loaded.
        assertThat(parentOf(pushed)).isEqualTo(unrelated);
        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());
        policyService.save(exercise(), change, user);

        assertThat(pushedHead()).isEqualTo(pushed);
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(eq(pushed), any(), any());
    }

    @Test
    void aRetryAfterAFailedProcessingDoesNotApplyTheChangeAgainAfterALaterCommit() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES));
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user));
        String saved = pushedHead();
        // Someone pushes on top of the change, and the processing of that commit fails, too.
        pushToTests("README.md", "Edited in the online editor");
        String later = pushedHead();
        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        SandboxPolicySaveResultDTO result = policyService.save(exercise(), change, user);

        assertThat(pushedHead()).isEqualTo(later);
        // The answer describes the commit of the change, not the later one.
        assertThat(result.policies().baseCommitHash()).isEqualTo(saved);
        assertThat(loadedPolicy(result.policies()).files()).containsExactly(LOGS);
        // The retry resumes the processing at the head, which builds the change as well.
        verify(localVCPushProcessingService).processNewPushWithoutVersion(eq(later), any(), any());
    }

    @Test
    void keepsAnEntryThatGrantsNothingThatThePolicyHasAndRefusesANewOne() throws Exception {
        SandboxPolicyDocumentDTO.FilePermissionDTO noAccess = new SandboxPolicyDocumentDTO.FilePermissionDTO("tmp/", false, false, false, false, false);
        SandboxPoliciesDTO initial = policyService.getPolicies(exercise());
        pushToTests(TestRepositoryFiles.POLICY_FILE_NAME, PolicyDocuments.render(withFiles(loadedPolicy(initial), List.of(noAccess)), POLICY));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loadedPolicy(loaded).files()).containsExactly(noAccess);

        // An edit of something else keeps the entry, which Ares accepts.
        policyService.save(exercise(), change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(noAccess, LOGS)), BOTH_CLASSES)), user);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).hasValueSatisfying(content -> assertThat(content).contains("\"tmp/\"").contains("\"logs/\""));

        // A new entry that grants nothing is refused.
        SandboxPoliciesDTO saved = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO.FilePermissionDTO otherNoAccess = new SandboxPolicyDocumentDTO.FilePermissionDTO("cache/", false, false, false, false, false);
        SandboxPolicyChangeDTO newEmptyEntry = change(saved, edited(withFiles(loadedPolicy(saved), List.of(noAccess, LOGS, otherNoAccess)), BOTH_CLASSES));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.preview(exercise(), newEmptyEntry))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInvalid"));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), newEmptyEntry, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInvalid"));
    }

    @Test
    void aRetryDoesNotTrustACommitWhoseClassAnnotationStillNamesTheRemovedPolicy() throws Exception {
        // StressTest uses a policy of its own, which the change removes, moving StressTest to SecurityPolicy.yaml.
        pushToTests(Map.of("Stress.yaml", POLICY.replace("\"de.example.SortingTest\"\n    - ", ""), STRESS_TEST_PATH,
                STRESS_TEST.replace("value = \"SecurityPolicy.yaml\"", "value = \"Stress.yaml\"")));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO security = loaded.policies().stream().filter(policy -> policy.policyPath().equals("SecurityPolicy.yaml")).findFirst().orElseThrow().document();
        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO(loaded.baseCommitHash(), null, List.of(edited(security, BOTH_CLASSES)), List.of("Stress.yaml"));
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user));
        String trailer;
        try (var repository = new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().build(); RevWalk revWalk = new RevWalk(repository)) {
            trailer = revWalk.parseCommit(repository.resolve("refs/heads/main")).getFullMessage().lines().filter(line -> line.startsWith("Sandbox-Policy-Change: ")).findFirst()
                    .orElseThrow();
        }
        // A commit with the copied trailer points the class annotation to the deleted file again; its test method overrides it, so no entry shows that.
        pushToTests(Map.of(STRESS_TEST_PATH, STRESS_TEST.replace("value = \"SecurityPolicy.yaml\"", "value = \"Stress.yaml\"").replace("    @Test\n",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n    @Test\n")), "Point StressTest to its policy again\n\n" + trailer + "\n");
        String forged = pushedHead();
        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        // The commit does not hold the removal, and the commit of the change was changed since.
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(forged);
    }

    @Test
    void aRetryDoesNotTrustACommitThatKeepsThePolicyAtTheOldPathOfARename() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO policy = loadedPolicy(loaded);
        SandboxPolicyChangeDTO change = change(loaded,
                new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", withTestClasses(policy, "Renamed.yaml", policy.testClasses()), BOTH_CLASSES));
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user));
        String saved = pushedHead();
        String trailer;
        try (var repository = new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().build(); RevWalk revWalk = new RevWalk(repository)) {
            trailer = revWalk.parseCommit(repository.resolve("refs/heads/main")).getFullMessage().lines().filter(line -> line.startsWith("Sandbox-Policy-Change: ")).findFirst()
                    .orElseThrow();
        }
        // A commit with the copied trailer brings the policy back to its old path, which the rename vacated.
        pushToTests(Map.of(TestRepositoryFiles.POLICY_FILE_NAME, POLICY), "Restore the policy\n\n" + trailer + "\n");
        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        SandboxPolicySaveResultDTO result = policyService.save(exercise(), change, user);

        // The retry recognizes the commit of the rename, not the one that only copies its trailer.
        assertThat(result.policies().baseCommitHash()).isEqualTo(saved);
    }

    @Test
    void aRetryRecognizesTheSaveOfTestCasesThatItWroteAsTheirClass() throws Exception {
        // testMergeSort is overloaded, so it follows the class annotation, which the save points to its policy.
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testMergeSort() {\n    }",
                "    @Test\n    void testMergeSort() {\n    }\n\n    @org.junit.jupiter.params.ParameterizedTest\n    void testMergeSort(int size) {\n    }"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        // Each test case of SortingTest is listed on its own, which the save writes as the class annotation alone.
        SandboxPolicyChangeDTO change = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)),
                List.of("de.example.SortingTest#testBubbleSort", "de.example.SortingTest#testMergeSort", "de.example.StressTest")));
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user));
        String pushed = pushedHead();
        assertThat(readPushed(SORTING_TEST_PATH)).hasValueSatisfying(source -> assertThat(source).doesNotContain("    @de.tum.cit.ase.ares.api.Policy(")
                .contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\nclass SortingTest"));
        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        policyService.save(exercise(), change, user);

        assertThat(pushedHead()).isEqualTo(pushed);
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(eq(pushed), any(), any());
    }

    @Test
    void aRetryRecognizesTheSaveOfARemovedReferenceToAFileThatIsNoPolicy() throws Exception {
        pushToTests("build.gradle", "ext {\n    aresVersion = '2.3.0'\n}\n");
        pushToTests("notes.yaml", "notes:\n  - keep me\n");
        pushToTests(STRESS_TEST_PATH, STRESS_TEST.replace("value = \"SecurityPolicy.yaml\"", "value = \"notes.yaml\""));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO policy = loaded.policies().stream().filter(candidate -> candidate.policyPath().equals("SecurityPolicy.yaml")).findFirst().orElseThrow().document();
        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO(loaded.baseCommitHash(), null, List.of(edited(policy, BOTH_CLASSES)), List.of("notes.yaml"));
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user));
        String pushed = pushedHead();
        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        // The save kept notes.yaml, which holds no policy, so the retry recognizes it and resumes its processing.
        policyService.save(exercise(), change, user);

        assertThat(pushedHead()).isEqualTo(pushed);
        assertThat(readPushed("notes.yaml")).contains("notes:\n  - keep me\n");
        verify(localVCPushProcessingService, times(2)).processNewPushWithoutVersion(eq(pushed), any(), any());
    }

    @Test
    void aRetryDoesNotTrustACommitThatOnlyCopiesTheTrailerOfTheChange() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES));
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user));
        String trailer;
        try (var repository = new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().build(); RevWalk revWalk = new RevWalk(repository)) {
            trailer = revWalk.parseCommit(repository.resolve("refs/heads/main")).getFullMessage().lines().filter(line -> line.startsWith("Sandbox-Policy-Change: ")).findFirst()
                    .orElseThrow();
        }
        // Another instructor reverts the policy in a commit whose message carries the trailer of the change, e.g. copied from the reverted commit.
        pushToTests(Map.of(TestRepositoryFiles.POLICY_FILE_NAME, POLICY), "Revert the policy\n\n" + trailer + "\n");
        String revert = pushedHead();
        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        // The revert does not hold the change, so it is no commit of it, and the commit of the change was reverted since.
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(revert);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(POLICY);
    }

    @Test
    void aRetryDoesNotTrustACommitThatAssignsTheTestCasesOfARequestedClassOneByOne() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES));
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user));
        String trailer;
        try (var repository = new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().build(); RevWalk revWalk = new RevWalk(repository)) {
            trailer = revWalk.parseCommit(repository.resolve("refs/heads/main")).getFullMessage().lines().filter(line -> line.startsWith("Sandbox-Policy-Change: ")).findFirst()
                    .orElseThrow();
        }
        // A later commit with the copied trailer assigns every test case, but not the class, so a test case added to it would use the strict default policy.
        pushToTests(
                Map.of(SORTING_TEST_PATH, SORTING_TEST.replace("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")", "@de.tum.cit.ase.ares.api.Policy")
                        .replace("    @Test\n", "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n    @Test\n")),
                "Assign the test cases\n\n" + trailer + "\n");
        String later = pushedHead();
        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(later);
    }

    @Test
    void aRetryDoesNotTrustACommitThatAssignsTheClassOfTestCasesRequestedOneByOne() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)),
                List.of("de.example.SortingTest#testBubbleSort", "de.example.SortingTest#testMergeSort", "de.example.StressTest")));
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user));
        String trailer;
        try (var repository = new FileRepositoryBuilder().setGitDir(testsRemote.toFile()).setBare().build(); RevWalk revWalk = new RevWalk(repository)) {
            trailer = revWalk.parseCommit(repository.resolve("refs/heads/main")).getFullMessage().lines().filter(line -> line.startsWith("Sandbox-Policy-Change: ")).findFirst()
                    .orElseThrow();
        }
        // A later commit with the copied trailer assigns the class, so a test case added to it would use the policy instead of the strict default one.
        pushToTests(Map.of(SORTING_TEST_PATH, SORTING_TEST), "Assign the class\n\n" + trailer + "\n");
        String later = pushedHead();
        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(later);
    }

    @Test
    void aRetryConflictsIfALaterCommitRevertedTheChange() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES));
        doThrow(new VersionControlException("Build trigger failed")).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());
        assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user));
        // Another instructor reverts the policy before the retry.
        pushToTests(TestRepositoryFiles.POLICY_FILE_NAME, POLICY);
        String revert = pushedHead();
        doNothing().when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(revert);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(POLICY);
    }

    @Test
    void acceptsAnInPlaceEditWhosePreviousPathIsWrittenDifferently() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO changed = withFiles(loadedPolicy(loaded), List.of(LOGS));
        SandboxPolicyChangeDTO.PolicyChangeDTO policy = new SandboxPolicyChangeDTO.PolicyChangeDTO("./" + changed.policyPath(), changed, BOTH_CLASSES);

        policyService.save(exercise(), change(loaded, policy), user);

        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).hasValueSatisfying(content -> assertThat(content).contains("\"logs/\""));
    }

    @Test
    void refusesAPolicyThatOnlyAClassAnnotationOverriddenByAllItsTestCasesStillNames() {
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n", "    @de.tum.cit.ase.ares.api.Policy\n    @Test\n"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.policies().getFirst().assignedTests()).containsExactly("de.example.StressTest");
        SandboxPolicyChangeDTO releaseAll = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), List.of()));

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), releaseAll, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyUnused"));
    }

    @Test
    void refusesToKeepOnlyTheUniqueTestCaseOfAClassAssignedAsAWholeThatHasOverloads() {
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testMergeSort() {\n    }",
                "    @Test\n    void testMergeSort() {\n    }\n\n    @org.junit.jupiter.params.ParameterizedTest\n    void testMergeSort(int size) {\n    }"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.policies().getFirst().assignedTests()).containsExactlyElementsOf(BOTH_CLASSES);
        // Both testMergeSort methods would lose the policy of the class, although the review cannot show them.
        SandboxPolicyChangeDTO split = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testBubbleSort", "de.example.StressTest")));

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), split, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyOverloadsLosePolicy"));
    }

    @Test
    void refusesToSplitAClassWhoseTestWasReplacedUnderTheSameNameSinceThePoliciesWereLoaded() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO split = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testBubbleSort", "de.example.StressTest")));
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("void testMergeSort()", "void testMergeSort(org.junit.jupiter.api.RepetitionInfo repetition)"));
        String headBefore = pushedHead();

        // The names are the same, but the review never showed testMergeSort(RepetitionInfo), which the split would release.
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), split, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void refusesToSplitAClassWhoseTestGotAnotherParameterTypeThroughAWildcardImportSinceThePoliciesWereLoaded() throws Exception {
        String withDateTest = SORTING_TEST.replace("import org.junit.jupiter.api.Test;\n", "import java.sql.*;\n\nimport org.junit.jupiter.api.Test;\n").replace(
                "    @Test\n    void testMergeSort() {\n    }",
                "    @Test\n    void testMergeSort() {\n    }\n\n    @org.junit.jupiter.params.ParameterizedTest\n    @org.junit.jupiter.params.provider.NullSource\n    void runs(Date value) {\n    }");
        pushToTests(SORTING_TEST_PATH, withDateTest);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO split = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testBubbleSort", "de.example.StressTest")));
        // Only the wildcard import changes, so runs(Date) takes a java.util.Date now: another test, which the review never showed.
        pushToTests(SORTING_TEST_PATH, withDateTest.replace("import java.sql.*;", "import java.util.*;"));
        String headBefore = pushedHead();

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), split, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void refusesToSplitAClassWhoseImportedParameterTypeAMemberTypeOfItsSuperclassShadowsSinceThePoliciesWereLoaded() throws Exception {
        String base = "package de.example;\n\npublic class BaseTest {\n}\n";
        String withDateTest = SORTING_TEST.replace("import org.junit.jupiter.api.Test;\n", "import java.util.Date;\n\nimport org.junit.jupiter.api.Test;\n")
                .replace("class SortingTest {", "class SortingTest extends BaseTest {").replace("    @Test\n    void testMergeSort() {\n    }",
                        "    @Test\n    void testMergeSort() {\n    }\n\n    @org.junit.jupiter.params.ParameterizedTest\n    @org.junit.jupiter.params.provider.NullSource\n    void runs(Date value) {\n    }");
        pushToTests("test/de/example/BaseTest.java", base);
        pushToTests(SORTING_TEST_PATH, withDateTest);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO split = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testBubbleSort", "de.example.StressTest")));
        // The superclass gets a member type Date, which shadows the import, so runs(Date) takes a BaseTest.Date now: another test, which the review never showed.
        pushToTests("test/de/example/BaseTest.java", base.replace("public class BaseTest {\n", "public class BaseTest {\n\n    public static class Date {\n    }\n"));
        String headBefore = pushedHead();

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), split, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void refusesToSplitAClassWhoseImportedParameterTypeAnotherSuperclassShadowsSinceThePoliciesWereLoaded() throws Exception {
        for (String base : List.of("FirstBase", "SecondBase")) {
            pushToTests("test/de/example/" + base + ".java", "package de.example;\n\npublic class " + base + " {\n\n    public static class Date {\n    }\n}\n");
        }
        String withDateTest = SORTING_TEST.replace("import org.junit.jupiter.api.Test;\n", "import java.util.Date;\n\nimport org.junit.jupiter.api.Test;\n")
                .replace("class SortingTest {", "class SortingTest extends FirstBase {").replace("    @Test\n    void testMergeSort() {\n    }",
                        "    @Test\n    void testMergeSort() {\n    }\n\n    @org.junit.jupiter.params.ParameterizedTest\n    @org.junit.jupiter.params.provider.NullSource\n    void runs(Date value) {\n    }");
        pushToTests(SORTING_TEST_PATH, withDateTest);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO split = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testBubbleSort", "de.example.StressTest")));
        // Another superclass declares another member type Date, so runs(Date) takes a SecondBase.Date now: another test, which the review never showed.
        pushToTests(SORTING_TEST_PATH, withDateTest.replace("extends FirstBase", "extends SecondBase"));
        String headBefore = pushedHead();

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), split, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void aHelperInTheSameFileDoesNotHideATestThatWasReplacedUnderTheSameName() throws Exception {
        // A helper in the file with a method of the signature that later replaces a test of SortingTest.
        String helper = "\nclass Helper {\n\n    @net.jqwik.api.Example\n    void testMergeSort(org.junit.jupiter.api.RepetitionInfo repetition) {\n    }\n}\n";
        pushToTests(SORTING_TEST_PATH, SORTING_TEST + helper);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO split = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testBubbleSort", "de.example.StressTest")));
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("void testMergeSort()", "void testMergeSort(org.junit.jupiter.api.RepetitionInfo repetition)") + helper);
        String headBefore = pushedHead();

        // The helper had that signature before, but the test class did not, so the review never showed the test the split would release.
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), split, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void refusesToReleaseATestOfAClassAssignedCaseByCaseThatWasReplacedUnderTheSameNameSinceThePoliciesWereLoaded() throws Exception {
        SandboxPoliciesDTO first = policyService.getPolicies(exercise());
        policyService.save(exercise(), change(first, edited(loadedPolicy(first), List.of("de.example.SortingTest#testBubbleSort", "de.example.StressTest"))), user);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO release = change(loaded, edited(loadedPolicy(loaded), List.of("de.example.StressTest")));
        pushToTests(SORTING_TEST_PATH,
                readPushed(SORTING_TEST_PATH).orElseThrow().replace("void testBubbleSort()", "void testBubbleSort(org.junit.jupiter.api.RepetitionInfo repetition)"));
        String headBefore = pushedHead();

        // The class is already assigned case by case, and the change would release testBubbleSort(RepetitionInfo), which the review never showed.
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), release, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void acceptsAPolicyChangeIfOnlyTheSpacingOfTheVersionPinChangedSinceThePoliciesWereLoaded() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES));
        pushToTests("build.gradle", "ext {\n    aresVersion  =  '2.2.1'\n}\n");

        policyService.save(exercise(), change, user);

        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).hasValueSatisfying(content -> assertThat(content).contains("logs"));
    }

    @Test
    void theAnswerOfASaveDescribesItsCommitAlsoIfSomeonePushedRightAfterIt() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES));
        // Right after the change is processed, someone pushes a commit that reverts the policy and pins another version.
        doAnswer(_ -> {
            pushToTests(TestRepositoryFiles.POLICY_FILE_NAME, POLICY);
            pushToTests("build.gradle", "ext {\n    aresVersion = '2.3.0'\n}\n");
            return null;
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        SandboxPolicySaveResultDTO result = policyService.save(exercise(), change, user);

        assertThat(loadedPolicy(result.policies()).files()).containsExactly(LOGS);
        assertThat(result.policies().baseCommitHash()).isNotEqualTo(pushedHead());
        // The configuration is read from the same commit, not from the later head.
        assertThat(result.configuration().frameworkVersion()).isEqualTo("2.2.1");
    }

    @Test
    void aSaveWhoseRepositoryCannotBeOpenedAgainAfterwardsReportsThatItWasSaved() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES));
        doAnswer(_ -> {
            testsOpenFails = true;
            return null;
        }).when(localVCPushProcessingService).processNewPushWithoutVersion(anyString(), any(), any());

        try {
            assertThatExceptionOfType(InternalServerErrorAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                    .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicySavedButNotRead"));
        }
        finally {
            testsOpenFails = false;
        }
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).hasValueSatisfying(content -> assertThat(content).contains("logs"));
    }

    @Test
    void previewRefusesToRewriteAPolicyTheEditorShowsReadOnly() throws Exception {
        pushToTests("build.gradle", "ext {\n    aresVersion = '2.3.0'\n}\n");
        pushToTests(TestRepositoryFiles.POLICY_FILE_NAME,
                POLICY.replace("  theFollowingResourceAccessesArePermitted:", "  aFieldAresDoesNotKnow: 1\n  theFollowingResourceAccessesArePermitted:"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO document = withFiles(PolicyDocuments.parse("SecurityPolicy.yaml", POLICY, null).document(), List.of(LOGS));

        // Like the save, so the review never shows a rewrite that drops the field.
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.preview(exercise(), change(loaded, edited(document, BOTH_CLASSES))))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyReadOnly"));
    }

    @Test
    void previewRefusesToRemoveAPolicyThatNoTestUsesLikeTheSave() throws Exception {
        pushToTests("Old.yaml", POLICY);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO renamed = withTestClasses(loadedPolicy(loaded), "Old.yaml/New.yaml", List.of("de.example.StressTest"));
        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO(loaded.baseCommitHash(), null,
                List.of(edited(loadedPolicy(loaded), List.of("de.example.SortingTest")), added(renamed, List.of("de.example.StressTest"))), List.of("Old.yaml"));

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.preview(exercise(), change))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyNotFound"));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyNotFound"));
    }

    @Test
    void refusesAPolicyChangeIfAnotherVersionWasPinnedSinceThePoliciesWereLoaded() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES));
        pushToTests("build.gradle", "ext {\n    aresVersion = '2.1.0'\n}\n");
        String headBefore = pushedHead();

        // The review checked the policies against the version of the loaded commit, so the change has to be reviewed again.
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(headBefore);
        assertThat(readPushed(TestRepositoryFiles.POLICY_FILE_NAME)).contains(POLICY);
    }

    @Test
    void refusesAChangeWhoseLoadedCommitIsNoCommit() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        String fileId = pushedObjectId(SORTING_TEST_PATH);
        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO(fileId, null, List.of(edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES)), List.of());
        String headBefore = pushedHead();

        // Nothing was pushed, so the id of a file conflicts like a commit that no longer exists, instead of failing like a push.
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void refusesToAssignTheTestCasesOfAClassThatAnotherTestClassExtendsOneByOne() {
        pushToTests("test/de/example/ChildTest.java", """
                package de.example;

                import org.junit.jupiter.api.Test;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
                class ChildTest extends SortingTest {

                    @Test
                    void testOwn() {
                    }
                }
                """);
        List<String> withChild = List.of("de.example.ChildTest", "de.example.SortingTest", "de.example.StressTest");
        SandboxPoliciesDTO initial = policyService.getPolicies(exercise());
        policyService.save(exercise(), change(initial, edited(withTestClasses(loadedPolicy(initial), "SecurityPolicy.yaml", withChild), withChild)), user);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        // ChildTest runs testMergeSort as well, with the annotation of the method, so its policy would change without being shown.
        List<String> splitParent = List.of("de.example.ChildTest", "de.example.SortingTest#testMergeSort", "de.example.StressTest");
        SandboxPolicyChangeDTO split = change(loaded, edited(loadedPolicy(loaded), splitParent));

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), split, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyTestsOfSubclassesChange"));
    }

    @Test
    void renamesThePolicyOfAClassWhoseSubclassOverridesTheTestMethodWithTheRedundantAnnotation() throws Exception {
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testMergeSort()",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n    @Test\n    void testMergeSort()"));
        pushToTests("test/de/example/ChildTest.java", """
                package de.example;

                import org.junit.jupiter.api.Test;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
                class ChildTest extends SortingTest {

                    @Test
                    void testBubbleSort() {
                    }

                    @Test
                    void testMergeSort() {
                    }
                }
                """);
        List<String> withChild = List.of("de.example.ChildTest", "de.example.SortingTest", "de.example.StressTest");
        SandboxPoliciesDTO initial = policyService.getPolicies(exercise());
        policyService.save(exercise(), change(initial, edited(withTestClasses(loadedPolicy(initial), "SecurityPolicy.yaml", withChild), withChild)), user);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO.PolicyChangeDTO renamed = new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml",
                withTestClasses(loadedPolicy(loaded), "Renamed.yaml", withChild), withChild);

        // ChildTest overrides testMergeSort, so it runs none of the methods of SortingTest, and the redundant annotation of the method may lose its path.
        policyService.save(exercise(), change(loaded, renamed), user);

        assertThat(readPushed(SORTING_TEST_PATH)).hasValueSatisfying(
                source -> assertThat(source).contains("@de.tum.cit.ase.ares.api.Policy(value = \"Renamed.yaml\")\nclass SortingTest {").doesNotContain("SecurityPolicy.yaml"));
        assertThat(readPushed("test/de/example/ChildTest.java"))
                .hasValueSatisfying(source -> assertThat(source).contains("@de.tum.cit.ase.ares.api.Policy(value = \"Renamed.yaml\")"));
    }

    @Test
    void splitsASubclassThatOverridesEveryTestItInherits() throws Exception {
        pushToTests("test/de/example/ChildTest.java", """
                package de.example;

                import org.junit.jupiter.api.Test;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
                class ChildTest extends SortingTest {

                    @Test
                    void testBubbleSort() {
                    }

                    @Test
                    void testMergeSort() {
                    }

                    @Test
                    void testOwn() {
                    }
                }
                """);
        List<String> withChild = List.of("de.example.ChildTest", "de.example.SortingTest", "de.example.StressTest");
        SandboxPoliciesDTO initial = policyService.getPolicies(exercise());
        policyService.save(exercise(), change(initial, edited(withTestClasses(loadedPolicy(initial), "SecurityPolicy.yaml", withChild), withChild)), user);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        List<String> splitChild = List.of("de.example.ChildTest#testOwn", "de.example.SortingTest", "de.example.StressTest");

        // ChildTest runs only tests it declares itself, so each of them can be assigned on its own.
        policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), splitChild)), user);

        assertThat(readPushed("test/de/example/ChildTest.java"))
                .hasValueSatisfying(source -> assertThat(source).contains("    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n    @Test\n    void testOwn()"));
    }

    @Test
    void previewRefusesAPolicyAtThePathOfAnotherFile() {
        pushToTests("notes.yaml", "notes:\n  - keep me\n");
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO notes = withTestClasses(loadedPolicy(loaded), "notes.yaml", List.of("de.example.StressTest"));
        SandboxPolicyChangeDTO change = change(loaded,
                edited(withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml", List.of("de.example.SortingTest")), List.of("de.example.SortingTest")),
                added(notes, List.of("de.example.StressTest")));

        // The commit would refuse to overwrite notes.yaml, so the review does not show it as a new policy either.
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.preview(exercise(), change))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyFileExists"));
    }

    @Test
    void refusesToAssignOneOfSeveralTestMethodsWithTheSameName() {
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testMergeSort() {\n    }",
                "    @Test\n    void testMergeSort() {\n    }\n\n    @org.junit.jupiter.params.ParameterizedTest\n    void testMergeSort(int size) {\n    }"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());

        SandboxTestStructureDTO.TestClassDTO structure = policyService.getTestStructure(exercise(), null).testClasses().getFirst();
        assertThat(structure.overloadedCases()).containsExactly("testMergeSort");
        assertThat(structure.fixedCases()).isEmpty();
        // Both testMergeSort methods use the class annotation, which would keep giving its policy to testBubbleSort as well.
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(
                () -> policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testMergeSort", "de.example.StressTest"))), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyTestKeepsClassPolicy"));
    }

    @Test
    void refusesARenameThatWouldDropThePolicyOfOverloadedTestMethodsUnnoticed() {
        pushToTests(SORTING_TEST_PATH,
                SORTING_TEST.replace("    @Test\n    void testBubbleSort()", "    @de.tum.cit.ase.ares.api.Policy\n    @Test\n    void testBubbleSort()").replace(
                        "    @Test\n    void testMergeSort() {\n    }",
                        "    @Test\n    void testMergeSort() {\n    }\n\n    @org.junit.jupiter.params.ParameterizedTest\n    void testMergeSort(int size) {\n    }"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO renamed = withTestClasses(loadedPolicy(loaded), "SortingPolicy.yaml", BOTH_CLASSES);

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> policyService.save(exercise(),
                        change(loaded, new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", renamed, List.of("de.example.StressTest"))), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyOverloadsLosePolicy"));
    }

    @Test
    void renamesAPolicyAndPointsItsTestsToTheNewFile() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO renamed = withTestClasses(loadedPolicy(loaded), "SortingPolicy.yaml", BOTH_CLASSES);

        SandboxPolicySaveResultDTO result = policyService.save(exercise(), change(loaded, new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", renamed, BOTH_CLASSES)),
                user);

        assertThat(readPushed("SecurityPolicy.yaml")).isEmpty();
        assertThat(readPushed("SortingPolicy.yaml")).hasValueSatisfying(content -> assertThat(content).startsWith("# The policy of the sorting exercise\n"));
        assertThat(readPushed(SORTING_TEST_PATH)).hasValueSatisfying(content -> assertThat(content).contains("Policy(value = \"SortingPolicy.yaml\")"));
        assertThat(result.policies().policies()).extracting(SandboxPoliciesDTO.PolicyDTO::policyPath).containsExactly("SortingPolicy.yaml");
    }

    @Test
    void renamingAPolicyKeepsTheOtherArgumentsOfAMethodAnnotation() throws Exception {
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testBubbleSort()",
                "    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", withinPath = \"test\")\n    @Test\n    void testBubbleSort()"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.policies().getFirst().assignedTests()).containsExactlyElementsOf(BOTH_CLASSES);
        SandboxPolicyDocumentDTO renamed = withTestClasses(loadedPolicy(loaded), "SortingPolicy.yaml", BOTH_CLASSES);

        policyService.save(exercise(), change(loaded, new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", renamed, BOTH_CLASSES)), user);

        assertThat(readPushed(SORTING_TEST_PATH)).hasValueSatisfying(content -> assertThat(content).contains("Policy(value = \"SortingPolicy.yaml\")\nclass SortingTest")
                .contains("@de.tum.cit.ase.ares.api.Policy(value = \"SortingPolicy.yaml\", withinPath = \"test\")\n    @Test\n    void testBubbleSort()"));
        assertThat(policyService.getPolicies(exercise()).policies().getFirst().assignedTests()).containsExactlyElementsOf(BOTH_CLASSES);
    }

    @Test
    void renamingAPolicyKeepsAMethodAnnotationThatLeavesOutAnArgumentOfTheClass() throws Exception {
        pushToTests(SORTING_TEST_PATH,
                SORTING_TEST
                        .replace("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\nclass SortingTest",
                                "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", withinPath = \"test\")\nclass SortingTest")
                        .replace("    @Test\n    void testBubbleSort()", "    @de.tum.cit.ase.ares.api.Policy(\"SecurityPolicy.yaml\")\n    @Test\n    void testBubbleSort()"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.policies().getFirst().assignedTests()).containsExactlyElementsOf(BOTH_CLASSES);
        SandboxPolicyDocumentDTO renamed = withTestClasses(loadedPolicy(loaded), "SortingPolicy.yaml", BOTH_CLASSES);

        policyService.save(exercise(), change(loaded, new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", renamed, BOTH_CLASSES)), user);

        assertThat(readPushed(SORTING_TEST_PATH))
                .hasValueSatisfying(content -> assertThat(content).contains("Policy(value = \"SortingPolicy.yaml\", withinPath = \"test\")\nclass SortingTest")
                        .contains("    @de.tum.cit.ase.ares.api.Policy(\"SortingPolicy.yaml\")\n    @Test\n    void testBubbleSort()"));
    }

    @Test
    void refusesToAssignTheOwnTestCasesOfAClassThatInheritsTestsOneByOne() {
        pushToTests("test/de/example/ChildTest.java", """
                package de.example;

                import org.junit.jupiter.api.Test;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
                class ChildTest extends SortingTest {

                    @Test
                    void testOwnB() {
                    }

                    @Test
                    void testOwnC() {
                    }
                }
                """);
        List<String> withChild = List.of("de.example.ChildTest", "de.example.SortingTest", "de.example.StressTest");
        SandboxPoliciesDTO initial = policyService.getPolicies(exercise());
        policyService.save(exercise(), change(initial, edited(withTestClasses(loadedPolicy(initial), "SecurityPolicy.yaml", withChild), withChild)), user);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.policies().getFirst().assignedTests()).containsExactlyElementsOf(withChild);

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> policyService.save(exercise(),
                        change(loaded, edited(loadedPolicy(loaded), List.of("de.example.ChildTest#testOwnC", "de.example.SortingTest", "de.example.StressTest"))), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInheritedTestsLosePolicy"));
    }

    @Test
    void refusesToReleaseTheLastShownTestCaseOfAClassThatInheritsTestsAndIsAssignedCaseByCase() {
        pushToTests("test/de/example/ChildTest.java", """
                package de.example;

                import org.junit.jupiter.api.Test;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
                class ChildTest extends SortingTest {

                    @de.tum.cit.ase.ares.api.Policy
                    @Test
                    void testOwnB() {
                    }

                    @Test
                    void testOwnC() {
                    }
                }
                """);
        // The inherited test methods use the policy of the class annotation, so they are listed with it.
        List<String> withChild = List.of("de.example.ChildTest#testBubbleSort", "de.example.ChildTest#testMergeSort", "de.example.ChildTest#testOwnC", "de.example.SortingTest",
                "de.example.StressTest");
        SandboxPoliciesDTO initial = policyService.getPolicies(exercise());
        assertThat(initial.policies().getFirst().assignedTests()).containsExactlyElementsOf(withChild);
        policyService.save(exercise(),
                change(initial,
                        edited(withTestClasses(loadedPolicy(initial), "SecurityPolicy.yaml", List.of("de.example.ChildTest", "de.example.SortingTest", "de.example.StressTest")),
                                withChild)),
                user);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.policies().getFirst().assignedTests()).containsExactlyElementsOf(withChild);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), BOTH_CLASSES)), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInheritedTestsLosePolicy"));
    }

    @Test
    void renamingAPolicyKeepsTheOverridesOfTestCasesWithoutAPolicyFile() throws Exception {
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testBubbleSort()", "    @de.tum.cit.ase.ares.api.Policy\n    @Test\n    void testBubbleSort()")
                .replace("    @Test\n    void testMergeSort()", "    @de.tum.cit.ase.ares.api.Policy(activated = false)\n    @Test\n    void testMergeSort()"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxTestStructureDTO structure = policyService.getTestStructure(exercise(), null);

        // Neither test case uses the policy file, so the class is not assigned as a whole and only the switched-off test case cannot be assigned.
        assertThat(loaded.policies().getFirst().assignedTests()).containsExactly("de.example.StressTest");
        assertThat(structure.testClasses().getFirst().fixedCases()).containsExactly("testMergeSort");

        SandboxPolicyDocumentDTO renamed = withTestClasses(loadedPolicy(loaded), "SortingPolicy.yaml", BOTH_CLASSES);
        policyService.save(exercise(), change(loaded, new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", renamed, List.of("de.example.StressTest"))), user);

        assertThat(readPushed(SORTING_TEST_PATH))
                .hasValueSatisfying(content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy\n    @Test\n    void testBubbleSort()")
                        .contains("@de.tum.cit.ase.ares.api.Policy(activated = false)\n    @Test\n    void testMergeSort()"));
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> {
            SandboxPoliciesDTO reloaded = policyService.getPolicies(exercise());
            policyService.save(exercise(),
                    change(reloaded, edited(reloaded.policies().getFirst().document(), List.of("de.example.StressTest", "de.example.SortingTest#testMergeSort"))), user);
        }).satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyTestCaseSwitchedOff"));
    }

    @Test
    void assigningAWholeClassRemovesTheOverridesWithoutAPolicyFileOfItsTestCases() throws Exception {
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testBubbleSort()", "    @de.tum.cit.ase.ares.api.Policy\n    @Test\n    void testBubbleSort()"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.policies().getFirst().assignedTests()).containsExactly("de.example.SortingTest#testMergeSort", "de.example.StressTest");

        policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), BOTH_CLASSES)), user);

        assertThat(readPushed(SORTING_TEST_PATH)).hasValueSatisfying(content -> assertThat(content).doesNotContain("@de.tum.cit.ase.ares.api.Policy\n    @Test"));
        assertThat(policyService.getPolicies(exercise()).policies().getFirst().assignedTests()).containsExactlyElementsOf(BOTH_CLASSES);
    }

    @Test
    void assignsAClassWhoseAnnotationNamesNoPolicyFile() throws Exception {
        pushToTests(STRESS_TEST_PATH, STRESS_TEST.replace("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")", "@de.tum.cit.ase.ares.api.Policy(value = \"\")"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.policies().getFirst().assignedTests()).containsExactly("de.example.SortingTest");

        policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), BOTH_CLASSES)), user);

        assertThat(readPushed(STRESS_TEST_PATH)).hasValueSatisfying(content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")"));
        assertThat(policyService.getPolicies(exercise()).policies().getFirst().assignedTests()).containsExactlyElementsOf(BOTH_CLASSES);
    }

    @Test
    void deletingAPolicyLetsItsTestsUseTheDefaultPolicy() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());

        SandboxPolicySaveResultDTO result = policyService.save(exercise(), new SandboxPolicyChangeDTO(loaded.baseCommitHash(), null, List.of(), List.of("SecurityPolicy.yaml")),
                user);

        assertThat(readPushed("SecurityPolicy.yaml")).isEmpty();
        assertThat(readPushed(STRESS_TEST_PATH)).hasValueSatisfying(content -> assertThat(content).contains("@de.tum.cit.ase.ares.api.Policy\nclass StressTest"));
        assertThat(result.configuration().status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(result.policies().policies()).isEmpty();
        // Without a policy to copy them from, a new policy starts with the supervised code of a generated one.
        assertThat(result.policies().newPolicyTemplate()).isNotNull().satisfies(template -> {
            assertThat(template.languageConfiguration()).isEqualTo("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ");
            assertThat(template.supervisedPackage()).isEqualTo("de.example");
        });
    }

    @Test
    void refusesATestWhoseClassThePolicyDoesNotDeclare() {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO stress = withTestClasses(loadedPolicy(loaded), "StressTests.yaml", List.of());

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> policyService.save(exercise(),
                        change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest")), added(stress, List.of("de.example.StressTest"))), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyTestClassNotDeclared"));
    }

    @Test
    void previewChecksThePathsOfTheChangedPoliciesLikeASave() throws Exception {
        pushToTests("notes.txt", "notes\n");
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO belowAFile = withTestClasses(loadedPolicy(loaded), "notes.txt/Stress.yaml", List.of("de.example.StressTest"));
        SandboxPolicyDocumentDTO renamedBelowItself = withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml/Sorting.yaml", BOTH_CLASSES);
        SandboxPolicyDocumentDTO inANewDirectory = withTestClasses(loadedPolicy(loaded), "policies/Stress.yaml", List.of("de.example.StressTest"));

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> policyService.preview(exercise(), change(loaded, added(belowAFile, List.of("de.example.StressTest")))))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyInvalidPath"));
        // The renamed policy file is deleted before the new one is written, so its path may become the directory of the new one.
        SandboxPolicyPreviewDTO renamed = policyService.preview(exercise(),
                change(loaded, new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", renamedBelowItself, BOTH_CLASSES)));
        assertThat(renamed.files()).extracting(SandboxPolicyPreviewDTO.FileDTO::path).containsExactly("SecurityPolicy.yaml/Sorting.yaml", SORTING_TEST_PATH, STRESS_TEST_PATH);
        assertThat(renamed.files().getFirst()).satisfies(file -> {
            assertThat(file.previousPath()).isEqualTo("SecurityPolicy.yaml");
            assertThat(file.before()).isEqualTo(POLICY);
        });
        assertThat(renamed.files().get(1).after()).contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml/Sorting.yaml\")");
        SandboxPolicyPreviewDTO nested = policyService.preview(exercise(),
                change(loaded, edited(withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml", List.of("de.example.SortingTest")), List.of("de.example.SortingTest")),
                        added(inANewDirectory, List.of("de.example.StressTest"))));
        assertThat(nested.files()).extracting(SandboxPolicyPreviewDTO.FileDTO::path).contains("policies/Stress.yaml");
        assertThat(pushedHead()).isEqualTo(loaded.baseCommitHash());
    }

    @Test
    void previewRefusesAChangeOfPoliciesThatChangedSinceTheyWereLoadedLikeTheSave() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyChangeDTO change = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES));
        // Someone edits the policy, so the review would show a change of the edited policy, which the save refuses.
        pushToTests(TestRepositoryFiles.POLICY_FILE_NAME, POLICY + "\n# Edited in the online editor\n");

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.preview(exercise(), change))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        // Changed back, the preview and the save render the change from the same policy again.
        pushToTests(TestRepositoryFiles.POLICY_FILE_NAME, POLICY);
        assertThat(policyService.preview(exercise(), change).files()).isNotEmpty();
    }

    @Test
    void previewCannotVerifyThePoliciesIfTheTestsRepositoryPinsNoVersion() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        // The preview checks the policies against the head commit, whose build file no longer pins Ares. A change that names no loaded commit is not
        // checked against one, see previewRefusesAChangeOfPoliciesThatChangedSinceTheyWereLoadedLikeTheSave.
        pushToTests("build.gradle", "plugins {\n    id 'java'\n}\n");
        SandboxPolicyChangeDTO change = change(loaded, edited(withFiles(loadedPolicy(loaded), List.of(LOGS)), BOTH_CLASSES));

        SandboxPolicyPreviewDTO preview = policyService.preview(exercise(), new SandboxPolicyChangeDTO(null, null, change.policies(), change.removedPolicyPaths()));

        assertThat(preview.frameworkVersion()).isNull();
        assertThat(preview.verdict()).isEqualTo(CompatibilityVerdict.UNVERIFIED);
        assertThat(preview.problems()).isEmpty();
    }

    @Test
    void refusesToSaveANewPolicyAtThePathOfAnotherFile() throws Exception {
        pushToTests("notes.yaml", "notes:\n  - keep me\n");
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO notes = withTestClasses(loadedPolicy(loaded), "notes.yaml", List.of("de.example.StressTest"));
        SandboxPolicyChangeDTO change = change(loaded,
                edited(withTestClasses(loadedPolicy(loaded), "SecurityPolicy.yaml", List.of("de.example.SortingTest")), List.of("de.example.SortingTest")),
                added(notes, List.of("de.example.StressTest")));
        String headBefore = pushedHead();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyFileExists"));
        // Nothing of the change is committed, also not the edit of SecurityPolicy.yaml before the refused policy.
        assertThat(pushedHead()).isEqualTo(headBefore);
        assertThat(readPushed("notes.yaml")).contains("notes:\n  - keep me\n");
    }

    @Test
    void refusesTwoPoliciesThatReplaceTheSameFile() throws Exception {
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO sorting = withTestClasses(loadedPolicy(loaded), "Sorting.yaml", List.of("de.example.SortingTest"));
        SandboxPolicyDocumentDTO stress = withTestClasses(loadedPolicy(loaded), "Stress.yaml", List.of("de.example.StressTest"));
        SandboxPolicyChangeDTO change = change(loaded, new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", sorting, List.of("de.example.SortingTest")),
                new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", stress, List.of("de.example.StressTest")));

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyDuplicate"));
        assertThat(pushedHead()).isEqualTo(loaded.baseCommitHash());
    }

    private static final String CHILD_TEST = """
            package de.example;

            import org.junit.jupiter.api.Test;

            @de.tum.cit.ase.ares.api.jupiter.Public
            @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
            class ChildTest extends SortingTest {

                @Test
                void testOwnB() {
                }

                @Test
                void testOwnC() {
                }
            }
            """;

    private static final String CHILD_TEST_PATH = "test/de/example/ChildTest.java";

    private static final List<String> CHILD_INHERITED = List.of("de.example.ChildTest#testBubbleSort", "de.example.ChildTest#testMergeSort");

    /**
     * @return the policies after declaring ChildTest in the default policy, which assigns it as a whole
     */
    private SandboxPoliciesDTO withChildTest() {
        pushToTests(CHILD_TEST_PATH, CHILD_TEST);
        List<String> withChild = List.of("de.example.ChildTest", "de.example.SortingTest", "de.example.StressTest");
        SandboxPoliciesDTO initial = policyService.getPolicies(exercise());
        policyService.save(exercise(), change(initial, edited(withTestClasses(loadedPolicy(initial), "SecurityPolicy.yaml", withChild), withChild)), user);
        return policyService.getPolicies(exercise());
    }

    @Test
    void assignsTheOwnTestCasesOfAClassThatInheritsTestsOneByOneIfTheInheritedOnesKeepTheClassPolicy() throws Exception {
        SandboxPoliciesDTO loaded = withChildTest();
        SandboxPolicyDocumentDTO own = withTestClasses(loadedPolicy(loaded), "OwnTests.yaml", List.of("de.example.ChildTest"));
        List<String> kept = new ArrayList<>(CHILD_INHERITED);
        kept.addAll(List.of("de.example.ChildTest#testOwnC", "de.example.SortingTest", "de.example.StressTest"));

        SandboxPolicySaveResultDTO result = policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), kept), added(own, List.of("de.example.ChildTest#testOwnB"))),
                user);

        // The class annotation keeps the policy for the inherited test methods and testOwnC, and only testOwnB gets an annotation of its own.
        assertThat(readPushed(CHILD_TEST_PATH)).hasValueSatisfying(source -> assertThat(source).contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\nclass")
                .contains("    @de.tum.cit.ase.ares.api.Policy(value = \"OwnTests.yaml\")\n    @Test\n    void testOwnB()").contains("    }\n\n    @Test\n    void testOwnC()"));
        assertThat(result.policies().policies()).extracting(SandboxPoliciesDTO.PolicyDTO::assignedTests).containsExactly(List.of("de.example.ChildTest#testOwnB"), kept);
        assertThat(result.configuration().status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(policyService.getTestStructure(exercise(), null).testClasses()).filteredOn(testClass -> testClass.qualifiedName().equals("de.example.ChildTest")).singleElement()
                .satisfies(testClass -> assertThat(testClass.inheritedCases()).containsExactly("testBubbleSort", "testMergeSort"));
    }

    @Test
    void renamesThePolicyOfTheInheritedTestsOfAClassAssignedCaseByCase() throws Exception {
        SandboxPoliciesDTO initial = withChildTest();
        SandboxPolicyDocumentDTO own = withTestClasses(loadedPolicy(initial), "OwnTests.yaml", List.of("de.example.ChildTest"));
        List<String> kept = new ArrayList<>(CHILD_INHERITED);
        kept.addAll(List.of("de.example.ChildTest#testOwnC", "de.example.SortingTest", "de.example.StressTest"));
        policyService.save(exercise(), change(initial, edited(loadedPolicy(initial), kept), added(own, List.of("de.example.ChildTest#testOwnB"))), user);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        assertThat(loaded.policies()).extracting(SandboxPoliciesDTO.PolicyDTO::policyPath).containsExactly("OwnTests.yaml", "SecurityPolicy.yaml");
        SandboxPolicyDocumentDTO policy = loaded.policies().getLast().document();
        SandboxPolicyDocumentDTO renamed = withTestClasses(policy, "Renamed.yaml", policy.testClasses());

        policyService.save(exercise(), change(loaded, new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", renamed, kept)), user);

        // The inherited test methods move to the renamed file through the class annotation.
        assertThat(readPushed(CHILD_TEST_PATH)).hasValueSatisfying(source -> assertThat(source).contains("@de.tum.cit.ase.ares.api.Policy(value = \"Renamed.yaml\")\nclass")
                .contains("@de.tum.cit.ase.ares.api.Policy(value = \"OwnTests.yaml\")"));
        assertThat(policyService.getPolicies(exercise()).policies()).extracting(SandboxPoliciesDTO.PolicyDTO::policyPath).containsExactly("OwnTests.yaml", "Renamed.yaml");
    }

    @Test
    void refusesARenameOnceAnInheritedTestOfAClassAssignedCaseByCaseWasReplacedUnderTheSameName() throws Exception {
        SandboxPoliciesDTO initial = withChildTest();
        SandboxPolicyDocumentDTO own = withTestClasses(loadedPolicy(initial), "OwnTests.yaml", List.of("de.example.ChildTest"));
        List<String> kept = new ArrayList<>(CHILD_INHERITED);
        kept.addAll(List.of("de.example.ChildTest#testOwnC", "de.example.SortingTest", "de.example.StressTest"));
        policyService.save(exercise(), change(initial, edited(loadedPolicy(initial), kept), added(own, List.of("de.example.ChildTest#testOwnB"))), user);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO policy = loaded.policies().getLast().document();
        SandboxPolicyChangeDTO rename = change(loaded,
                new SandboxPolicyChangeDTO.PolicyChangeDTO("SecurityPolicy.yaml", withTestClasses(policy, "Renamed.yaml", policy.testClasses()), kept));
        // Meanwhile, the superclass replaces testMergeSort() by testMergeSort(RepetitionInfo), which ChildTest inherits under the same name.
        pushToTests(SORTING_TEST_PATH,
                readPushed(SORTING_TEST_PATH).orElseThrow().replace("void testMergeSort()", "void testMergeSort(org.junit.jupiter.api.RepetitionInfo repetition)"));
        String headBefore = pushedHead();

        // The rename would move the replaced test of ChildTest to the renamed policy, which the review never showed.
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> policyService.save(exercise(), rename, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyChanged"));
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    void refusesToRenameThePolicyOfATestThatSharesTheNameOfAnInheritedTest() throws Exception {
        SandboxPoliciesDTO initial = withChildTest();
        SandboxPolicyDocumentDTO own = withTestClasses(loadedPolicy(initial), "OwnTests.yaml", List.of("de.example.ChildTest"));
        List<String> kept = new ArrayList<>(CHILD_INHERITED);
        kept.addAll(List.of("de.example.ChildTest#testOwnC", "de.example.SortingTest", "de.example.StressTest"));
        policyService.save(exercise(), change(initial, edited(loadedPolicy(initial), kept), added(own, List.of("de.example.ChildTest#testOwnB"))), user);
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPoliciesDTO.PolicyDTO ownPolicy = loaded.policies().getFirst();
        assertThat(ownPolicy.policyPath()).isEqualTo("OwnTests.yaml");
        // Meanwhile, the annotated test was changed to share the name of the inherited testBubbleSort(), which ChildTest runs as well under the policy of its
        // class annotation.
        String child = readPushed(CHILD_TEST_PATH).orElseThrow();
        pushToTests(CHILD_TEST_PATH, child.replace("    @Test\n    void testOwnB()", "    @org.junit.jupiter.params.ParameterizedTest\n    void testBubbleSort(int size)"));
        String head = pushedHead();
        assertThat(policyService.getPolicies(exercise()).policies()).isEmpty();
        SandboxPolicyDocumentDTO renamed = withTestClasses(ownPolicy.document(), "Renamed.yaml", ownPolicy.document().testClasses());

        SandboxPolicyChangeDTO rename = new SandboxPolicyChangeDTO(head, null,
                List.of(new SandboxPolicyChangeDTO.PolicyChangeDTO("OwnTests.yaml", renamed, ownPolicy.assignedTests())), List.of());

        // Renaming the policy of the annotation would rewrite the class annotation that the inherited test still uses, so the repository is not edited, also
        // for a request based on the new commit.
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), rename, user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxUnsupportedRepository"));
        assertThat(pushedHead()).isEqualTo(head);
        assertThat(readPushed(CHILD_TEST_PATH)).hasValueSatisfying(source -> assertThat(source).contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\nclass")
                .contains("@de.tum.cit.ase.ares.api.Policy(value = \"OwnTests.yaml\")"));
    }

    @Test
    void refusesToAssignTheInheritedTestsOfAClassToTwoPolicies() {
        SandboxPoliciesDTO loaded = withChildTest();
        SandboxPolicyDocumentDTO other = withTestClasses(loadedPolicy(loaded), "Other.yaml", List.of("de.example.ChildTest"));
        List<String> rest = List.of("de.example.ChildTest#testBubbleSort", "de.example.ChildTest#testOwnB", "de.example.ChildTest#testOwnC", "de.example.SortingTest",
                "de.example.StressTest");

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(
                        () -> policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), rest), added(other, List.of("de.example.ChildTest#testMergeSort"))), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyClassBoundTestsSplit"));
    }

    @Test
    void refusesToReleaseATestCaseThatTheClassPolicyOfItsInheritedTestsWouldKeep() {
        SandboxPoliciesDTO loaded = withChildTest();
        List<String> withoutOwnB = new ArrayList<>(CHILD_INHERITED);
        withoutOwnB.addAll(List.of("de.example.ChildTest#testOwnC", "de.example.SortingTest", "de.example.StressTest"));

        // The class annotation keeps its policy for the inherited test methods, so testOwnB would keep it, too.
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), withoutOwnB)), user))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyTestKeepsClassPolicy"));
    }

    @Test
    void assignsTheOtherTestCasesOfAClassWithOverloadsOneByOneIfTheOverloadsKeepTheClassPolicy() throws Exception {
        pushToTests(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testMergeSort() {\n    }",
                "    @Test\n    void testMergeSort() {\n    }\n\n    @org.junit.jupiter.params.ParameterizedTest\n    void testMergeSort(int size) {\n    }"));
        SandboxPoliciesDTO loaded = policyService.getPolicies(exercise());
        SandboxPolicyDocumentDTO bubble = withTestClasses(loadedPolicy(loaded), "Bubble.yaml", List.of("de.example.SortingTest"));

        policyService.save(exercise(), change(loaded, edited(loadedPolicy(loaded), List.of("de.example.SortingTest#testMergeSort", "de.example.StressTest")),
                added(bubble, List.of("de.example.SortingTest#testBubbleSort"))), user);

        assertThat(readPushed(SORTING_TEST_PATH))
                .hasValueSatisfying(source -> assertThat(source).contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\nclass")
                        .contains("    @de.tum.cit.ase.ares.api.Policy(value = \"Bubble.yaml\")\n    @Test\n    void testBubbleSort()"));
        assertThat(policyService.getPolicies(exercise()).policies()).extracting(SandboxPoliciesDTO.PolicyDTO::assignedTests)
                .containsExactly(List.of("de.example.SortingTest#testBubbleSort"), List.of("de.example.SortingTest#testMergeSort", "de.example.StressTest"));
    }
}
