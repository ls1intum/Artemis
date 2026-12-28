package de.tum.cit.aet.artemis.sandbox.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.service.ResourceLoaderService;
import de.tum.cit.aet.artemis.localvc.service.BareGitRepositoryService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyReadOnlyReason;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;
import de.tum.cit.aet.artemis.sandbox.util.TestRepositoryFiles;

/**
 * Tests that {@link SandboxPolicyService} reads the policies and the test cases of an exercise from one commit of its bare tests repository.
 */
class SandboxPolicyServiceTest {

    private static final Path MAIN_RESOURCES = Path.of("src", "main", "resources");

    private static final String SORTING_TEST_PATH = "test/de/example/SortingTest.java";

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

    @TempDir
    private Path root;

    private Path remote;

    private Path checkout;

    private SandboxPolicyService policyService;

    @BeforeEach
    void setUp() throws Exception {
        checkout = root.resolve("checkout");
        remote = root.resolve("remote.git");
        writeToCheckout("build.gradle", "ext {\n    aresVersion = '2.2.1'\n}\n");
        writeToCheckout(TestRepositoryFiles.POLICY_FILE_NAME, POLICY);
        writeToCheckout(SORTING_TEST_PATH, SORTING_TEST);
        writeToCheckout("test/de/example/StressTest.java", STRESS_TEST);
        writeToCheckout("test/de/example/SortingTestUtils.java", HELPER);
        try (Git git = Git.init().setDirectory(checkout.toFile()).setInitialBranch("main").call()) {
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Set up the tests repository").setAuthor("Artemis", "artemis@example.org").call();
        }
        Git.cloneRepository().setURI(checkout.toUri().toString()).setDirectory(remote.toFile()).setBare(true).call().close();
        try (Git git = Git.open(checkout.toFile())) {
            git.remoteAdd().setName("origin").setUri(new URIish(remote.toUri().toString())).call();
        }

        BareGitRepositoryService bareGitRepositoryService = mock(BareGitRepositoryService.class);
        when(bareGitRepositoryService.getBareRepository(any(LocalVCRepositoryUri.class), anyString(), anyBoolean()))
                .thenAnswer(_ -> new Repository(new FileRepositoryBuilder().setGitDir(remote.toFile()).setBare().setup(), remote, mock(LocalVCRepositoryUri.class)));
        ProgrammingExerciseBuildConfigRepository buildConfigRepository = mock(ProgrammingExerciseBuildConfigRepository.class);
        when(buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(anyLong())).thenReturn(new ProgrammingExerciseBuildConfig());
        ResourceLoaderService resourceLoaderService = mock(ResourceLoaderService.class);
        when(resourceLoaderService.getResource(any(Path.class))).thenAnswer(call -> new FileSystemResource(MAIN_RESOURCES.resolve(call.getArgument(0, Path.class))));
        SandboxConfigurationService configurationService = new SandboxConfigurationService(bareGitRepositoryService, buildConfigRepository, resourceLoaderService, "main",
                new String[] { "2.2.1" });
        policyService = new SandboxPolicyService(configurationService, bareGitRepositoryService);
    }

    private void writeToCheckout(String path, String content) throws IOException {
        FileUtils.writeStringToFile(checkout.resolve(path).toFile(), content, StandardCharsets.UTF_8);
    }

    /**
     * Commits files of the checkout and pushes them to the tests repository, like an instructor who edits the repository directly.
     */
    private void push(Map<String, String> files) throws Exception {
        for (Map.Entry<String, String> file : files.entrySet()) {
            writeToCheckout(file.getKey(), file.getValue());
        }
        try (Git git = Git.open(checkout.toFile())) {
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Edit the tests").setAuthor("Instructor", "instructor@example.org").call();
            git.push().setRemote("origin").setRefSpecs(new RefSpec("main:main")).call();
        }
    }

    private static ProgrammingExercise exercise(ProgrammingLanguage language) {
        ProgrammingExercise exercise = mock(ProgrammingExercise.class);
        when(exercise.getId()).thenReturn(1L);
        when(exercise.getProgrammingLanguage()).thenReturn(language);
        when(exercise.getPackageName()).thenReturn("de.example");
        when(exercise.getVcsTestRepositoryUri()).thenReturn(mock(LocalVCRepositoryUri.class));
        return exercise;
    }

    private String pushedHead() throws IOException {
        try (var repository = new FileRepositoryBuilder().setGitDir(remote.toFile()).setBare().build()) {
            return repository.resolve("refs/heads/main").name();
        }
    }

    private String pushedObjectId(String path) throws IOException {
        try (var repository = new FileRepositoryBuilder().setGitDir(remote.toFile()).setBare().build(); RevWalk revWalk = new RevWalk(repository)) {
            ObjectId head = repository.resolve("refs/heads/main");
            try (TreeWalk treeWalk = TreeWalk.forPath(repository, path, revWalk.parseCommit(head).getTree())) {
                return treeWalk.getObjectId(0).name();
            }
        }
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
        push(Map.of(TestRepositoryFiles.POLICY_FILE_NAME, POLICY + "  theFollowingTestBehaviorIsConfigured:\n    regardingStrictTimeouts:\n      theTimeoutIs: 2\n"));

        SandboxPoliciesDTO.PolicyDTO policy = policyService.getPolicies(exercise(ProgrammingLanguage.JAVA)).policies().getFirst();

        assertThat(policy.document()).isNull();
        assertThat(policy.readOnlyReason()).isEqualTo(PolicyReadOnlyReason.UNSUPPORTED_CONTENT);
        assertThat(policy.content()).contains("regardingStrictTimeouts");
        assertThat(policy.assignedTests()).containsExactly("de.example.SortingTest", "de.example.StressTest");
    }

    @Test
    void showsAPolicyThatATestMethodUsesWithItsTestCase() throws Exception {
        String stressPolicy = POLICY.replace("# The policy of the sorting exercise", "# The policy of the stress tests");
        push(Map.of("policies/Stress.yaml", stressPolicy, SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testMergeSort()",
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
        push(Map.of(SORTING_TEST_PATH, SORTING_TEST.replace("value = \"SecurityPolicy.yaml\"", "value = \"Missing.yaml\"")));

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
        push(Map.of(SORTING_TEST_PATH, SORTING_TEST.replace("    @Test\n    void testMergeSort() {\n    }",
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
        FileUtils.deleteDirectory(remote.toFile());
        Git.init().setDirectory(remote.toFile()).setBare(true).setInitialBranch("main").call().close();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> policyService.getPolicies(exercise(ProgrammingLanguage.JAVA)))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyEmptyRepository"));
    }
}
