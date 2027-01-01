package de.tum.cit.aet.artemis.sandbox.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import org.eclipse.jgit.revwalk.RevWalk;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.localvc.util.LocalVCTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;
import de.tum.cit.aet.artemis.sandbox.AbstractSandboxIntegrationTest;
import de.tum.cit.aet.artemis.sandbox.domain.CompatibilityVerdict;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyReadOnlyReason;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxStatus;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyImportDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyPreviewDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySaveResultDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;

/**
 * Tests the endpoints of the policy editor against real LocalVC repositories: who may read, preview and save the policies, what they report for the tests
 * repository, and that a save is one commit whose push is processed like any other.
 */
class SandboxPolicyResourceIntegrationTest extends AbstractSandboxIntegrationTest {

    private static final String TEST_PREFIX = "sandboxpolicyint";

    private static final String POLICY = """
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
                regardingThreadCreations: [ ]
                regardingPackageImports: [ ]
                regardingTimeouts: [ ]
            """;

    private static final String TEST_CLASS = """
            package de.example;

            import org.junit.jupiter.api.Test;

            @de.tum.cit.ase.ares.api.jupiter.Public
            @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
            class SortingTest {

                @Test
                void sorts() {
                }

                @de.tum.cit.ase.ares.api.Policy(value = "Stress.yaml")
                @Test
                void sortsManyElements() {
                }
            }
            """;

    private static final SandboxPolicyDocumentDTO.FilePermissionDTO LOGS = new SandboxPolicyDocumentDTO.FilePermissionDTO("logs/", false, true, true, false, false);

    private LocalVCTestRepository testsRepository;

    private String basePath;

    @Override
    protected String getTestPrefix() {
        return TEST_PREFIX;
    }

    @BeforeEach
    void initRepositories() throws Exception {
        userUtilService.addEditorToCourse(TEST_PREFIX + "editor1", course);
        programmingExercise.setProgrammingLanguage(ProgrammingLanguage.JAVA);
        programmingExercise = programmingExerciseRepository.save(programmingExercise);
        basePath = "/api/sandbox/programming-exercises/" + programmingExercise.getId();

        testsRepository = RepositoryExportTestUtil.trackRepository(localVCLocalCITestService.createRepositoryWithWorkingCopy(projectKey1, testsRepositorySlug));
        RepositoryExportTestUtil.writeFilesAndPush(testsRepository,
                Map.of("build.gradle", "ext {\n    aresVersion = '2.2.1'\n}\n", "SecurityPolicy.yaml", POLICY, "Stress.yaml",
                        POLICY + "  theFollowingTestBehaviorIsConfigured:\n    regardingStrictTimeouts:\n      theTimeoutIs: 2\n", "test/de/example/SortingTest.java", TEST_CLASS),
                "Set up the tests repository");
    }

    @AfterEach
    void cleanUpRepositories() throws Exception {
        RepositoryExportTestUtil.cleanupTrackedRepositories();
    }

    private String pushedHead() throws Exception {
        return testsRepository.bareRepository().getRepository().resolve("HEAD").name();
    }

    /**
     * Lets every test case use the policy of the class, so the sandbox is configured for the pinned version: Ares 2.2.1 offers no test behavior settings, so
     * the policy of sortsManyElements leaves it unconfigured, and only a configured sandbox can be saved.
     */
    private void useTheClassPolicyOnly() throws Exception {
        testsRepository.workingCopy().pull().call();
        RepositoryExportTestUtil.writeFilesAndPush(testsRepository,
                Map.of("test/de/example/SortingTest.java", TEST_CLASS.replace("    @de.tum.cit.ase.ares.api.Policy(value = \"Stress.yaml\")\n", "")),
                "Use the policy of the class for every test case");
    }

    /**
     * @return a change that lets the tests of the first policy write logs, based on the commit the policies were loaded from
     */
    private static SandboxPolicyChangeDTO addLogsPermission(SandboxPoliciesDTO policies) {
        SandboxPoliciesDTO.PolicyDTO policy = policies.policies().getFirst();
        SandboxPolicyDocumentDTO document = policy.document();
        SandboxPolicyDocumentDTO changed = new SandboxPolicyDocumentDTO(document.policyPath(), document.languageConfiguration(), document.supervisedPackage(), document.mainClass(),
                document.testClasses(), List.of(LOGS), document.network(), document.commands(), document.threads(), document.packages(), document.timeouts(),
                document.testBehavior());
        return new SandboxPolicyChangeDTO(policies.baseCommitHash(), "Allow writing logs",
                List.of(new SandboxPolicyChangeDTO.PolicyChangeDTO(document.policyPath(), changed, policy.assignedTests())), List.of());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void editorsCanReadThePoliciesAndTheTestCases() throws Exception {
        SandboxPoliciesDTO policies = request.get(basePath + "/policies", HttpStatus.OK, SandboxPoliciesDTO.class);

        assertThat(policies.baseCommitHash()).isEqualTo(testsRepository.workingCopy().getRepository().resolve("HEAD").name());
        assertThat(policies.frameworkVersion()).isEqualTo("2.2.1");
        assertThat(policies.policies()).extracting(SandboxPoliciesDTO.PolicyDTO::policyPath).containsExactly("SecurityPolicy.yaml", "Stress.yaml");
        assertThat(policies.policies().getFirst().assignedTests()).containsExactly("de.example.SortingTest#sorts");
        assertThat(policies.policies().getFirst().document()).isNotNull();
        assertThat(policies.policies().getLast().assignedTests()).containsExactly("de.example.SortingTest#sortsManyElements");
        // Ares 2.2.1 offers no test behavior settings yet, so the editor keeps such a policy as it is.
        assertThat(policies.policies().getLast().readOnlyReason()).isEqualTo(PolicyReadOnlyReason.UNSUPPORTED_CONTENT);

        SandboxTestStructureDTO structure = request.get(basePath + "/test-structure?commit=" + policies.baseCommitHash(), HttpStatus.OK, SandboxTestStructureDTO.class);
        assertThat(structure.testClasses()).containsExactly(
                new SandboxTestStructureDTO.TestClassDTO("de.example.SortingTest", List.of("sorts", "sortsManyElements"), true, false, List.of(), List.of(), List.of()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void anImportedPolicyIsReadWithoutSavingIt() throws Exception {
        String headBefore = pushedHead();

        SandboxPoliciesDTO.PolicyDTO read = request.queryWithResponseBody(basePath + "/policies/read",
                new SandboxPolicyImportDTO(POLICY.replace("regardingPackageImports: [ ]", "regardingPackageImports:\n      - importTheFollowingPackage: \"java.util\"")),
                SandboxPoliciesDTO.PolicyDTO.class, HttpStatus.OK);
        assertThat(read.readOnlyReason()).isNull();
        assertThat(read.document().packages()).containsExactly(new SandboxPolicyDocumentDTO.PackagePermissionDTO("java.util"));

        SandboxPoliciesDTO.PolicyDTO broken = request.queryWithResponseBody(basePath + "/policies/read", new SandboxPolicyImportDTO("a: 1\nb: ["),
                SandboxPoliciesDTO.PolicyDTO.class, HttpStatus.OK);
        assertThat(broken.document()).isNull();
        assertThat(broken.readOnlyReason()).isEqualTo(PolicyReadOnlyReason.YAML_ERROR);
        assertThat(broken.errorLine()).isEqualTo(2);

        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void aCommitTheTestsRepositoryDoesNotHaveIsAConflict() throws Exception {
        request.get(basePath + "/test-structure?commit=" + "0".repeat(40), HttpStatus.CONFLICT, SandboxTestStructureDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void theEditorIsOnlyForJavaExercises() throws Exception {
        // A valid change of a configured sandbox, so that only the language of the exercise can refuse it, not e.g. an empty change or a policy of Stress.yaml
        // that the editor cannot save.
        useTheClassPolicyOnly();
        SandboxPolicyChangeDTO change = addLogsPermission(request.get(basePath + "/policies", HttpStatus.OK, SandboxPoliciesDTO.class));
        String headBefore = pushedHead();
        programmingExercise.setProgrammingLanguage(ProgrammingLanguage.PYTHON);
        programmingExerciseRepository.save(programmingExercise);

        request.get(basePath + "/policies", HttpStatus.BAD_REQUEST, SandboxPoliciesDTO.class);
        request.get(basePath + "/test-structure", HttpStatus.BAD_REQUEST, SandboxTestStructureDTO.class);
        request.queryWithResponseBody(basePath + "/policies/preview", change, SandboxPolicyPreviewDTO.class, HttpStatus.BAD_REQUEST);
        request.queryWithResponseBody(basePath + "/policies/read", new SandboxPolicyImportDTO(POLICY), SandboxPoliciesDTO.PolicyDTO.class, HttpStatus.BAD_REQUEST);
        request.putAndExpectError(basePath + "/policies", change, HttpStatus.BAD_REQUEST, "onlyJavaSupported");
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorsCannotReadOrChangeThePolicies() throws Exception {
        String headBefore = pushedHead();
        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO(headBefore, null, List.of(), List.of());

        request.get(basePath + "/policies", HttpStatus.FORBIDDEN, SandboxPoliciesDTO.class);
        request.get(basePath + "/test-structure", HttpStatus.FORBIDDEN, SandboxTestStructureDTO.class);
        request.queryWithResponseBody(basePath + "/policies/preview", change, SandboxPolicyPreviewDTO.class, HttpStatus.FORBIDDEN);
        request.queryWithResponseBody(basePath + "/policies/read", new SandboxPolicyImportDTO(POLICY), SandboxPoliciesDTO.PolicyDTO.class, HttpStatus.FORBIDDEN);
        request.putWithResponseBody(basePath + "/policies", change, SandboxPolicySaveResultDTO.class, HttpStatus.FORBIDDEN);

        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentsCannotReadOrChangeThePolicies() throws Exception {
        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO(pushedHead(), null, List.of(), List.of());

        request.get(basePath + "/policies", HttpStatus.FORBIDDEN, SandboxPoliciesDTO.class);
        request.get(basePath + "/test-structure", HttpStatus.FORBIDDEN, SandboxTestStructureDTO.class);
        request.queryWithResponseBody(basePath + "/policies/preview", change, SandboxPolicyPreviewDTO.class, HttpStatus.FORBIDDEN);
        request.queryWithResponseBody(basePath + "/policies/read", new SandboxPolicyImportDTO(POLICY), SandboxPoliciesDTO.PolicyDTO.class, HttpStatus.FORBIDDEN);
        request.putWithResponseBody(basePath + "/policies", change, SandboxPolicySaveResultDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor2", roles = "USER")
    void instructorsOfAnotherCourseCannotReadOrChangeThePolicies() throws Exception {
        userUtilService.addInstructorToCourse(TEST_PREFIX + "instructor2", courseUtilService.addEmptyCourse());
        String headBefore = pushedHead();
        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO(headBefore, null, List.of(), List.of());

        request.get(basePath + "/policies", HttpStatus.FORBIDDEN, SandboxPoliciesDTO.class);
        request.get(basePath + "/test-structure", HttpStatus.FORBIDDEN, SandboxTestStructureDTO.class);
        request.queryWithResponseBody(basePath + "/policies/preview", change, SandboxPolicyPreviewDTO.class, HttpStatus.FORBIDDEN);
        request.queryWithResponseBody(basePath + "/policies/read", new SandboxPolicyImportDTO(POLICY), SandboxPoliciesDTO.PolicyDTO.class, HttpStatus.FORBIDDEN);
        request.putWithResponseBody(basePath + "/policies", change, SandboxPolicySaveResultDTO.class, HttpStatus.FORBIDDEN);

        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void everyEndpointReportsANonexistentExerciseToAdministrators() throws Exception {
        String missingExercisePath = "/api/sandbox/programming-exercises/" + (programmingExercise.getId() + 1_000_000);
        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO(pushedHead(), null, List.of(), List.of());

        request.get(missingExercisePath + "/policies", HttpStatus.NOT_FOUND, SandboxPoliciesDTO.class);
        request.get(missingExercisePath + "/test-structure", HttpStatus.NOT_FOUND, SandboxTestStructureDTO.class);
        request.queryWithResponseBody(missingExercisePath + "/policies/preview", change, SandboxPolicyPreviewDTO.class, HttpStatus.NOT_FOUND);
        request.putWithResponseBody(missingExercisePath + "/policies", change, SandboxPolicySaveResultDTO.class, HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void editorsCanPreviewAndSaveAChange() throws Exception {
        useTheClassPolicyOnly();
        SandboxPoliciesDTO policies = request.get(basePath + "/policies", HttpStatus.OK, SandboxPoliciesDTO.class);
        String headBefore = pushedHead();

        SandboxPolicyPreviewDTO preview = request.queryWithResponseBody(basePath + "/policies/preview", addLogsPermission(policies), SandboxPolicyPreviewDTO.class, HttpStatus.OK);

        assertThat(preview.verdict()).isEqualTo(CompatibilityVerdict.COMPATIBLE);
        assertThat(preview.files()).singleElement().satisfies(file -> {
            assertThat(file.path()).isEqualTo("SecurityPolicy.yaml");
            assertThat(file.before()).isEqualTo(POLICY);
            assertThat(file.after()).contains("onThisPathAndAllPathsBelow: \"logs/\"");
        });
        SandboxPolicySaveResultDTO result = request.putWithResponseBody(basePath + "/policies", addLogsPermission(policies), SandboxPolicySaveResultDTO.class, HttpStatus.OK);
        assertThat(pushedHead()).isNotEqualTo(headBefore).isEqualTo(result.policies().baseCommitHash());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void instructorsSaveAChangeInOneCommitWhosePushIsProcessed() throws Exception {
        useTheClassPolicyOnly();
        SandboxPoliciesDTO policies = request.get(basePath + "/policies", HttpStatus.OK, SandboxPoliciesDTO.class);
        String expected = request.queryWithResponseBody(basePath + "/policies/preview", addLogsPermission(policies), SandboxPolicyPreviewDTO.class, HttpStatus.OK).files()
                .getFirst().after();

        SandboxPolicySaveResultDTO result = request.putWithResponseBody(basePath + "/policies", addLogsPermission(policies), SandboxPolicySaveResultDTO.class, HttpStatus.OK);

        String commit = pushedHead();
        try (RevWalk revWalk = new RevWalk(testsRepository.bareRepository().getRepository())) {
            assertThat(revWalk.parseCommit(testsRepository.bareRepository().getRepository().resolve(commit)).getParent(0).name()).isEqualTo(policies.baseCommitHash());
        }
        testsRepository.workingCopy().pull().call();
        assertThat(Files.readString(testsRepository.workingCopyPath().resolve("SecurityPolicy.yaml"))).isEqualTo(expected);
        assertThat(result.configuration().status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(result.policies().baseCommitHash()).isEqualTo(commit);
        assertThat(result.policies().policies().getFirst().document().files()).containsExactly(LOGS);
        // The save is processed like any push to the tests repository: the solution participation gets a submission for it.
        assertThat(programmingSubmissionRepository.existsByParticipationIdAndCommitHash(solutionParticipation.getId(), commit)).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aTimeoutBeyondTheExactJavaScriptNumbersTravelsAsTextAndStaysUnchanged() throws Exception {
        useTheClassPolicyOnly();
        testsRepository.workingCopy().pull().call();
        RepositoryExportTestUtil.writeFilesAndPush(testsRepository,
                Map.of("SecurityPolicy.yaml", POLICY.replace("regardingTimeouts: [ ]", "regardingTimeouts:\n      - timeout: 9223372036854775807")), "Use the largest timeout");

        // A JSON number would be rounded by the client to 9223372036854776000, which is no long any more, and sent back with the next change.
        assertThat(request.get(basePath + "/policies", HttpStatus.OK, String.class)).contains("\"timeouts\":[\"9223372036854775807\"]");
        SandboxPoliciesDTO policies = request.get(basePath + "/policies", HttpStatus.OK, SandboxPoliciesDTO.class);
        SandboxPolicyPreviewDTO preview = request.queryWithResponseBody(basePath + "/policies/preview", addLogsPermission(policies), SandboxPolicyPreviewDTO.class, HttpStatus.OK);

        assertThat(preview.files()).singleElement().satisfies(file -> assertThat(file.after()).contains("- timeout: 9223372036854775807\n"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aSaveBasedOnAnOutdatedPolicyIsAConflict() throws Exception {
        useTheClassPolicyOnly();
        SandboxPoliciesDTO policies = request.get(basePath + "/policies", HttpStatus.OK, SandboxPoliciesDTO.class);
        testsRepository.workingCopy().pull().call();
        RepositoryExportTestUtil.writeFilesAndPush(testsRepository,
                Map.of("SecurityPolicy.yaml", POLICY.replace("regardingTimeouts: [ ]", "regardingTimeouts:\n      - timeout: 1000")), "Change the policy by hand");
        String headBefore = pushedHead();

        request.putWithResponseBody(basePath + "/policies", addLogsPermission(policies), SandboxPolicySaveResultDTO.class, HttpStatus.CONFLICT);

        assertThat(pushedHead()).isEqualTo(headBefore);
    }
}
