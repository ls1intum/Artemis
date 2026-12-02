package de.tum.cit.aet.artemis.sandbox.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.localvc.util.LocalVCTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;
import de.tum.cit.aet.artemis.sandbox.AbstractSandboxIntegrationTest;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyReadOnlyReason;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;

/**
 * Tests the read endpoints of the policy editor against real LocalVC repositories: who may read the policies and the test cases, and what they report for
 * the tests repository.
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
    void aCommitTheTestsRepositoryDoesNotHaveIsAConflict() throws Exception {
        request.get(basePath + "/test-structure?commit=" + "0".repeat(40), HttpStatus.CONFLICT, SandboxTestStructureDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void theEditorIsOnlyForJavaExercises() throws Exception {
        programmingExercise.setProgrammingLanguage(ProgrammingLanguage.PYTHON);
        programmingExerciseRepository.save(programmingExercise);

        request.get(basePath + "/policies", HttpStatus.BAD_REQUEST, SandboxPoliciesDTO.class);
        request.get(basePath + "/test-structure", HttpStatus.BAD_REQUEST, SandboxTestStructureDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorsCannotReadThePolicies() throws Exception {
        request.get(basePath + "/policies", HttpStatus.FORBIDDEN, SandboxPoliciesDTO.class);
        request.get(basePath + "/test-structure", HttpStatus.FORBIDDEN, SandboxTestStructureDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentsCannotReadThePolicies() throws Exception {
        request.get(basePath + "/policies", HttpStatus.FORBIDDEN, SandboxPoliciesDTO.class);
        request.get(basePath + "/test-structure", HttpStatus.FORBIDDEN, SandboxTestStructureDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor2", roles = "USER")
    void instructorsOfAnotherCourseCannotReadThePolicies() throws Exception {
        userUtilService.addInstructorToCourse(TEST_PREFIX + "instructor2", courseUtilService.addEmptyCourse());

        request.get(basePath + "/policies", HttpStatus.FORBIDDEN, SandboxPoliciesDTO.class);
        request.get(basePath + "/test-structure", HttpStatus.FORBIDDEN, SandboxTestStructureDTO.class);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void bothEndpointsReportANonexistentExerciseToAdministrators() throws Exception {
        String missingExercisePath = "/api/sandbox/programming-exercises/" + (programmingExercise.getId() + 1_000_000);

        request.get(missingExercisePath + "/policies", HttpStatus.NOT_FOUND, SandboxPoliciesDTO.class);
        request.get(missingExercisePath + "/test-structure", HttpStatus.NOT_FOUND, SandboxTestStructureDTO.class);
    }
}
