package de.tum.cit.aet.artemis.sandbox.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.domain.LLMTokenUsageRequest;
import de.tum.cit.aet.artemis.admin.domain.LLMTokenUsageTrace;
import de.tum.cit.aet.artemis.admin.repository.LLMTokenUsageTraceRepository;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.localvc.util.LocalVCTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.build.BuildLogEntry;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;
import de.tum.cit.aet.artemis.sandbox.AbstractSandboxIntegrationTest;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.FindingVerdict;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionBuild;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionFailure;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopState;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopStep;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionState;
import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolationCategory;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.FilePermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyPreviewDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySaveResultDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.AccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.AssignmentChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.BuildDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.FindingDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.ViolationDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionLoopDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxSuggestionSaveResultDTO;
import de.tum.cit.aet.artemis.sandbox.service.SandboxPolicySuggestionLoopService;
import de.tum.cit.aet.artemis.sandbox.service.SandboxPolicySuggestionModelService;

/**
 * Tests the endpoints of the policy suggestion against real LocalVC repositories and build results in the database, with the chat model mocked: who may ask
 * for a suggestion, what the model is given, that its answer is checked before a change is built from it, and that the change can be saved through the policy
 * editor.
 */
class SandboxPolicySuggestionResourceIntegrationTest extends AbstractSandboxIntegrationTest {

    private static final String TEST_PREFIX = "sandboxsuggestint";

    private static final String SORTING_TEST = "de.example.SortingTest";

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
                    // UNIQUE_TEST_MARKER
                }

                @Test
                void sortsManyElements() {
                }
            }
            """;

    private static final String SOLUTION_CLASS = """
            package de.example;

            class Client {

                String load() throws java.io.IOException {
                    // UNIQUE_SOLUTION_MARKER
                    return java.nio.file.Files.readString(java.nio.file.Path.of("data/input.txt"));
                }
            }
            """;

    private static final String BLOCKED_READ = "java.lang.SecurityException: Ares Security Error (Reason: Student-Code; Stage: Execution): de.example.Client.load tried to illegally"
            + " read File /var/tmp/testing-dir/data/input.txt via java.nio.file.Files.readString(java.nio.file.Path) (called by de.example.SortingTest.sorts) | Reason: No allow"
            + " rule configured for this resource type. but was blocked by Ares.";

    /** When the builds of the fixtures completed; only their order matters, not their distance to now. */
    private static final ZonedDateTime BUILT_AT = ZonedDateTime.parse("2026-12-01T10:00:00Z");

    /** An answer that lets one test case read the input and names what no policy can permit. */
    private static final String ANSWER = """
            {
              "tests": [
                {
                  "test": "de.example.SortingTest#sorts",
                  "files": [ { "path": "./data/input.txt", "read": true, "overwrite": false, "create": false, "execute": false, "delete": false,
                               "reason": "The solution reads the numbers to sort from this file." } ]
                }
              ],
              "findings": [
                { "test": null, "access": "use reflection", "verdict": "CANNOT_BE_ALLOWED", "explanation": "Replace the reflective call in the helper." }
              ]
            }
            """;

    @Autowired
    private DistributedDataProvider distributedDataProvider;

    @Autowired
    private LLMTokenUsageTraceRepository tokenUsageTraceRepository;

    @Autowired
    private JsonMapper jsonMapper;

    private LocalVCTestRepository testsRepository;

    private String basePath;

    @Override
    protected String getTestPrefix() {
        return TEST_PREFIX;
    }

    @BeforeEach
    void initRepositoriesAndBuildResults() throws Exception {
        userUtilService.addEditorToCourse(TEST_PREFIX + "editor1", course);
        programmingExercise.setProgrammingLanguage(ProgrammingLanguage.JAVA);
        programmingExercise.setProblemStatement("Sort the numbers of the input file. UNIQUE_STATEMENT_MARKER");
        programmingExercise = programmingExerciseRepository.save(programmingExercise);
        basePath = "/api/sandbox/programming-exercises/" + programmingExercise.getId();

        testsRepository = RepositoryExportTestUtil.trackRepository(localVCLocalCITestService.createRepositoryWithWorkingCopy(projectKey1, testsRepositorySlug));
        RepositoryExportTestUtil.writeFilesAndPush(testsRepository,
                Map.of("build.gradle", "ext {\n    aresVersion = '2.2.1'\n}\n", "SecurityPolicy.yaml", POLICY, "test/de/example/SortingTest.java", TEST_CLASS),
                "Set up the tests repository");
        LocalVCTestRepository solutionRepository = RepositoryExportTestUtil
                .trackRepository(localVCLocalCITestService.createRepositoryWithWorkingCopy(projectKey1, solutionRepositorySlug));
        RepositoryExportTestUtil.writeFilesAndPush(solutionRepository, Map.of("src/de/example/Client.java", SOLUTION_CLASS), "Set up the solution repository");
        LocalVCTestRepository templateRepository = RepositoryExportTestUtil
                .trackRepository(localVCLocalCITestService.createRepositoryWithWorkingCopy(projectKey1, templateRepositorySlug));
        RepositoryExportTestUtil.writeFilesAndPush(templateRepository,
                Map.of("src/de/example/Client.java", "package de.example;\n\nclass Client {\n    // UNIQUE_TEMPLATE_MARKER\n}\n"), "Set up the template repository");

        testCaseRepository.deleteAll(testCaseRepository.findByExerciseId(programmingExercise.getId()));
        ProgrammingExerciseTestCase sorts = testCase("sorts()");
        ProgrammingExerciseTestCase sortsManyElements = testCase("sortsManyElements()");
        // The solution fails the test case that reads a file, because the policy permits nothing; the template fails both for lack of code.
        Result solutionResult = result(programmingExerciseUtilService.createProgrammingSubmission(solutionParticipation, false, "a".repeat(40)), 50);
        participationUtilService.addTestCaseFeedbackToResult(solutionResult, sorts, false, BLOCKED_READ);
        participationUtilService.addTestCaseFeedbackToResult(solutionResult, sortsManyElements, true, null);
        Result templateResult = result(programmingExerciseUtilService.createProgrammingSubmission(templateParticipation, false, "b".repeat(40)), 0);
        participationUtilService.addTestCaseFeedbackToResult(templateResult, sorts, false, "org.opentest4j.AssertionFailedError: expected: <[1, 2]> but was: <null>");
        participationUtilService.addTestCaseFeedbackToResult(templateResult, sortsManyElements, false, "org.opentest4j.AssertionFailedError: UNIQUE_ASSERTION_MARKER");
    }

    @AfterEach
    void cleanUp() throws Exception {
        suggestions().remove(String.valueOf(programmingExercise.getId()));
        loops().remove(String.valueOf(programmingExercise.getId()));
        RepositoryExportTestUtil.cleanupTrackedRepositories();
    }

    private ProgrammingExerciseTestCase testCase(String name) {
        ProgrammingExerciseTestCase testCase = new ProgrammingExerciseTestCase().testName(name).weight(1.0).active(true).exercise(programmingExercise).visibility(Visibility.ALWAYS)
                .bonusMultiplier(1D).bonusPoints(0D);
        testCase.setTestClass(SORTING_TEST);
        return testCaseRepository.save(testCase);
    }

    private Result result(ProgrammingSubmission submission, double score) {
        return participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, BUILT_AT, submission, score == 100, true, score);
    }

    private String pushedHead() throws Exception {
        return testsRepository.bareRepository().getRepository().resolve("HEAD").name();
    }

    private void theModelAnswers(String first, String... next) {
        ChatResponse[] following = new ChatResponse[next.length];
        for (int index = 0; index < next.length; index++) {
            following[index] = response(next[index]);
        }
        when(azureOpenAiChatModel.call(any(Prompt.class))).thenReturn(response(first), following);
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private static ChatResponse response(String text, int promptTokens, int completionTokens) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))),
                ChatResponseMetadata.builder().model("suggestion-model").usage(new DefaultUsage(promptTokens, completionTokens)).build());
    }

    /**
     * @return the requests the model got, each as its system message and its user message
     */
    private List<Map<MessageType, String>> requestsToTheModel(int expected) {
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(azureOpenAiChatModel, times(expected)).call(prompts.capture());
        return prompts.getAllValues().stream().map(prompt -> prompt.getInstructions().stream().collect(Collectors.toMap(Message::getMessageType, Message::getText))).toList();
    }

    private SandboxPolicySuggestionDTO startSuggestion(HttpStatus expectedStatus) throws Exception {
        return request.postWithResponseBody(basePath + "/policy-suggestion", null, SandboxPolicySuggestionDTO.class, expectedStatus);
    }

    /**
     * @return a change of the policies for the head commit, which a request sends that is refused for another reason than its change
     */
    private SandboxPolicyChangeDTO anyChange() throws Exception {
        return new SandboxPolicyChangeDTO(pushedHead(), "Change the policies", List.of(), List.of("SecurityPolicy.yaml"));
    }

    /**
     * @param reviewedBy the login of the user who reviewed the change, which the save names
     * @return the path that saves a suggested change of this exercise
     */
    private String savePath(String reviewedBy) {
        return savePath(basePath, reviewedBy);
    }

    private String savePath(String path, String reviewedBy) {
        return path + "/policy-suggestion/policies?reviewedBy=" + reviewedBy;
    }

    private DistributedMap<String, String> suggestions() {
        return distributedDataProvider.getExpiringMap("sandboxPolicySuggestions", Duration.ofHours(2));
    }

    private DistributedMap<String, String> loops() {
        return distributedDataProvider.getExpiringMap("sandboxPolicySuggestionLoops", SandboxPolicySuggestionLoopService.TIME_TO_LIVE);
    }

    private String loopPath(int maxRounds) {
        return basePath + "/policy-suggestion/loop?maxRounds=" + maxRounds;
    }

    /** An automatic application that is running, as one on another node is while its worker waits for builds. */
    private void anApplicationRuns() {
        ZonedDateTime now = ZonedDateTime.now();
        loops().put(String.valueOf(programmingExercise.getId()), jsonMapper.writeValueAsString(new SandboxPolicySuggestionLoopDTO(PolicySuggestionLoopState.RUNNING,
                PolicySuggestionLoopStep.WAITING_FOR_BUILDS, 1, 3, now, now, TEST_PREFIX + "instructor2", false, null, null, List.of())));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void theTokenUsageOfEveryRequestToTheModelIsRecordedForTheCourseTheExerciseAndTheInstructor() throws Exception {
        // The first answer cannot be read, so the model is asked twice; both requests used the model.
        when(azureOpenAiChatModel.call(any(Prompt.class))).thenReturn(response("No JSON here.", 1200, 300), response(ANSWER, 1500, 400));

        assertThat(startSuggestion(HttpStatus.OK).state()).isEqualTo(PolicySuggestionState.SUCCEEDED);

        long instructorId = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1").getId();
        List<LLMTokenUsageTrace> traces = tokenUsageTraceRepository.findAllWithRequestsByCourseId(course.getId()).stream()
                .filter(trace -> programmingExercise.getId().equals(trace.getExerciseId())).toList();
        assertThat(traces).hasSize(2).allSatisfy(trace -> {
            assertThat(trace.getServiceType()).isEqualTo(LLMServiceType.SANDBOX);
            assertThat(trace.getUserId()).isEqualTo(instructorId);
        });
        assertThat(traces).flatExtracting(LLMTokenUsageTrace::getLLMRequests)
                .extracting(LLMTokenUsageRequest::getServicePipelineId, LLMTokenUsageRequest::getModel, LLMTokenUsageRequest::getNumInputTokens,
                        LLMTokenUsageRequest::getNumOutputTokens)
                .containsExactlyInAnyOrder(tuple(SandboxPolicySuggestionModelService.PIPELINE_ID, "suggestion-model", 1200, 300),
                        tuple(SandboxPolicySuggestionModelService.PIPELINE_ID, "suggestion-model", 1500, 400));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void anAutomaticApplicationEndsWithTheFailureOfItsSuggestionAndSavesNothing() throws Exception {
        String wildcard = ANSWER.replace("./data/input.txt", "*");
        String headBefore = pushedHead();
        theModelAnswers(wildcard, wildcard);

        SandboxPolicySuggestionLoopDTO loop = request.postWithResponseBody(loopPath(2), null, SandboxPolicySuggestionLoopDTO.class, HttpStatus.OK);

        assertThat(loop.state()).isEqualTo(PolicySuggestionLoopState.FAILED);
        assertThat(loop.outcome()).isEqualTo(PolicySuggestionLoopOutcome.SUGGESTION_FAILED);
        assertThat(loop.failure()).isEqualTo(PolicySuggestionFailure.INVALID_ANSWER);
        assertThat(loop.maxRounds()).isEqualTo(2);
        assertThat(loop.startedBy()).isEqualTo(TEST_PREFIX + "instructor1");
        assertThat(pushedHead()).isEqualTo(headBefore);
        // The application and the suggestion it made can be read again, and an application that has ended is not stopped.
        assertThat(request.get(basePath + "/policy-suggestion/loop", HttpStatus.OK, SandboxPolicySuggestionLoopDTO.class)).isEqualTo(loop);
        assertThat(request.get(basePath + "/policy-suggestion", HttpStatus.OK, SandboxPolicySuggestionDTO.class).failure()).isEqualTo(PolicySuggestionFailure.INVALID_ANSWER);
        assertThat(request.delete(basePath + "/policy-suggestion/loop", new LinkedMultiValueMap<>(), null, SandboxPolicySuggestionLoopDTO.class, HttpStatus.OK).stopRequested())
                .isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void anAutomaticApplicationSavesFromOneToFiveChanges() throws Exception {
        request.postWithResponseBody(loopPath(0), null, SandboxPolicySuggestionLoopDTO.class, HttpStatus.BAD_REQUEST);
        request.postWithResponseBody(loopPath(6), null, SandboxPolicySuggestionLoopDTO.class, HttpStatus.BAD_REQUEST);

        request.get(basePath + "/policy-suggestion/loop", HttpStatus.NO_CONTENT, SandboxPolicySuggestionLoopDTO.class);
        request.delete(basePath + "/policy-suggestion/loop", HttpStatus.NO_CONTENT);
        verify(azureOpenAiChatModel, never()).call(any(Prompt.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void nobodyElseSuggestsOrSavesWhileAnAutomaticApplicationRunsAndItCanBeStopped() throws Exception {
        String headBefore = pushedHead();
        anApplicationRuns();

        startSuggestion(HttpStatus.CONFLICT);
        request.putWithResponseBody(savePath(TEST_PREFIX + "instructor1"), anyChange(), SandboxSuggestionSaveResultDTO.class, HttpStatus.CONFLICT);
        request.postWithResponseBody(loopPath(3), null, SandboxPolicySuggestionLoopDTO.class, HttpStatus.CONFLICT);
        verify(azureOpenAiChatModel, never()).call(any(Prompt.class));
        assertThat(pushedHead()).isEqualTo(headBefore);

        // Any instructor of the exercise may stop it; it stops before its next step.
        SandboxPolicySuggestionLoopDTO stopping = request.delete(basePath + "/policy-suggestion/loop", new LinkedMultiValueMap<>(), null, SandboxPolicySuggestionLoopDTO.class,
                HttpStatus.OK);
        assertThat(stopping.stopRequested()).isTrue();
        assertThat(stopping.state()).isEqualTo(PolicySuggestionLoopState.RUNNING);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void editorsCannotApplySuggestionsAutomatically() throws Exception {
        request.postWithResponseBody(loopPath(3), null, SandboxPolicySuggestionLoopDTO.class, HttpStatus.FORBIDDEN);
        request.get(basePath + "/policy-suggestion/loop", HttpStatus.FORBIDDEN, SandboxPolicySuggestionLoopDTO.class);
        request.delete(basePath + "/policy-suggestion/loop", HttpStatus.FORBIDDEN);
        verify(azureOpenAiChatModel, never()).call(any(Prompt.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void instructorsGetTheChangeThatArtemisBuildsFromTheAnswerOfTheModel() throws Exception {
        theModelAnswers(ANSWER);

        SandboxPolicySuggestionDTO suggestion = startSuggestion(HttpStatus.OK);

        assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.SUCCEEDED);
        assertThat(suggestion.failure()).isNull();
        assertThat(suggestion.baseCommitHash()).isEqualTo(pushedHead());
        assertThat(suggestion.outdated()).isFalse();
        assertThat(suggestion.inputTruncated()).isFalse();
        // The build results that were read, with the access Ares blocked in the solution.
        assertThat(suggestion.builds()).extracting(BuildDTO::build).containsExactly(PolicySuggestionBuild.TEMPLATE, PolicySuggestionBuild.SOLUTION);
        BuildDTO solutionBuild = suggestion.builds().getLast();
        assertThat(solutionBuild.available()).isTrue();
        assertThat(solutionBuild.buildFailed()).isFalse();
        assertThat(solutionBuild.commitHash()).isEqualTo("a".repeat(40));
        assertThat(solutionBuild.testCases()).isEqualTo(2);
        assertThat(solutionBuild.failedTestCases()).isEqualTo(1);
        assertThat(solutionBuild.blockedAccesses()).isEqualTo(1);
        assertThat(solutionBuild.violations()).containsExactly(new ViolationDTO(SORTING_TEST + "#sorts", SecurityViolationCategory.FILE, "read",
                "/var/tmp/testing-dir/data/input.txt", "de.example.Client.load", "java.nio.file.Files.readString(java.nio.file.Path)"));
        assertThat(suggestion.builds().getFirst().failedTestCases()).isEqualTo(2);
        assertThat(suggestion.builds().getFirst().violations()).isEmpty();
        // What the model said, with the path in its normalized form.
        assertThat(suggestion.tests()).singleElement().satisfies(test -> {
            assertThat(test.test()).isEqualTo(SORTING_TEST + "#sorts");
            assertThat(test.policyPaths()).containsExactly("SecurityPolicy2.yaml");
            assertThat(test.accesses()).containsExactly(
                    new AccessDTO(SecurityViolationCategory.FILE, "data/input.txt", List.of("read"), null, "The solution reads the numbers to sort from this file."));
        });
        assertThat(suggestion.findings()).containsExactly(new FindingDTO(null, "use reflection", FindingVerdict.CANNOT_BE_ALLOWED, "Replace the reflective call in the helper."));
        // The change Artemis built: the test case moves to a new policy, so that the other one gets no more than before.
        SandboxPolicyChangeDTO change = suggestion.change();
        assertThat(change.baseCommitHash()).isEqualTo(pushedHead());
        assertThat(change.policies()).hasSize(2);
        assertThat(change.policies().getFirst().assignedTests()).containsExactly(SORTING_TEST + "#sortsManyElements");
        assertThat(change.policies().getLast().document().policyPath()).isEqualTo("SecurityPolicy2.yaml");
        assertThat(change.policies().getLast().document().files()).containsExactly(new FilePermissionDTO("data/input.txt", true, false, false, false, false));
        assertThat(suggestion.assignmentChanges()).containsExactly(new AssignmentChangeDTO(SORTING_TEST, "SecurityPolicy.yaml", false),
                new AssignmentChangeDTO(SORTING_TEST + "#sortsManyElements", "SecurityPolicy.yaml", true),
                new AssignmentChangeDTO(SORTING_TEST + "#sorts", "SecurityPolicy2.yaml", true));

        // The suggestion can be read again, and it wrote nothing.
        assertThat(request.get(basePath + "/policy-suggestion", HttpStatus.OK, SandboxPolicySuggestionDTO.class)).isEqualTo(suggestion);
        assertThat(pushedHead()).isEqualTo(suggestion.baseCommitHash());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aNewPolicyGetsAPathThatNeitherAFileNorADirectoryOfTheRepositoryHas() throws Exception {
        RepositoryExportTestUtil.writeFilesAndPush(testsRepository, Map.of("SecurityPolicy2.yaml/keep.txt", "a directory with the name of a policy file\n"), "Add a directory");
        theModelAnswers(ANSWER);

        SandboxPolicySuggestionDTO suggestion = startSuggestion(HttpStatus.OK);

        assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.SUCCEEDED);
        assertThat(suggestion.tests()).singleElement().satisfies(test -> assertThat(test.policyPaths()).containsExactly("SecurityPolicy3.yaml"));
        assertThat(suggestion.change().policies().getLast().document().policyPath()).isEqualTo("SecurityPolicy3.yaml");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void theModelIsGivenTheExerciseAsMarkedDataAndTheBlockedAccesses() throws Exception {
        theModelAnswers(ANSWER);

        startSuggestion(HttpStatus.OK);

        Map<MessageType, String> request = requestsToTheModel(1).getFirst();
        String system = request.get(MessageType.SYSTEM);
        String user = request.get(MessageType.USER);
        assertThat(system).contains("TRUST BOUNDARY").doesNotContain("{{");
        String sentinel = system.substring(system.indexOf("---BEGIN DATA ") + "---BEGIN DATA ".length(), system.indexOf("---", system.indexOf("---BEGIN DATA ") + 3));
        assertThat(sentinel).matches("[0-9a-f]{32}");
        assertThat(user).doesNotContain("{{").contains("---BEGIN DATA " + sentinel + "---", "---END DATA " + sentinel + "---");
        String data = user.substring(user.indexOf("---BEGIN DATA"), user.indexOf("---END DATA"));
        // The tests the model may name, the policy, the build results, the statement and the three repositories lie inside the data.
        assertThat(data).contains(SORTING_TEST + "  [policy SecurityPolicy.yaml]", "  " + SORTING_TEST + "#sorts\n", "theSupervisedCodeUsesTheFollowingPackage",
                "FAILED " + SORTING_TEST + "#sorts\n  blocked by Ares: FILE read /var/tmp/testing-dir/data/input.txt (by de.example.Client.load via"
                        + " java.nio.file.Files.readString(java.nio.file.Path))",
                "UNIQUE_ASSERTION_MARKER", "UNIQUE_STATEMENT_MARKER", "UNIQUE_TEST_MARKER", "UNIQUE_SOLUTION_MARKER", "UNIQUE_TEMPLATE_MARKER", "aresVersion = '2.2.1'");
        // The format the answer has to follow comes after the data.
        assertThat(user.substring(user.indexOf("---END DATA"))).contains("JSON", "SHOULD_NOT_BE_ALLOWED", "maxThreads");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void theSuggestedChangeIsSavedThroughThePolicyEditor() throws Exception {
        theModelAnswers(ANSWER);
        SandboxPolicyChangeDTO suggested = startSuggestion(HttpStatus.OK).change();
        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO(suggested.baseCommitHash(), "Let the sorting test read its input", suggested.policies(),
                suggested.removedPolicyPaths());

        SandboxPolicySaveResultDTO saved = request.putWithResponseBody(basePath + "/policies", change, SandboxPolicySaveResultDTO.class, HttpStatus.OK);

        assertThat(saved.policies().policies()).extracting(SandboxPoliciesDTO.PolicyDTO::policyPath).containsExactly("SecurityPolicy.yaml", "SecurityPolicy2.yaml");
        assertThat(saved.policies().policies().getFirst().assignedTests()).containsExactly(SORTING_TEST + "#sortsManyElements");
        assertThat(saved.policies().policies().getLast().assignedTests()).containsExactly(SORTING_TEST + "#sorts");
        assertThat(saved.policies().policies().getLast().document().files()).containsExactly(new FilePermissionDTO("data/input.txt", true, false, false, false, false));
        assertThat(pushedHead()).isNotEqualTo(suggested.baseCommitHash());
        // The suggestion was made for the commit before the save, so it is reported as outdated from now on.
        SandboxPolicySuggestionDTO afterSave = request.get(basePath + "/policy-suggestion", HttpStatus.OK, SandboxPolicySuggestionDTO.class);
        assertThat(afterSave.outdated()).isTrue();
        assertThat(afterSave.change()).isEqualTo(suggested);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void thePreviewRefusesAnAssignmentOfATestThatDoesNotExistAsTheSaveDoes() throws Exception {
        theModelAnswers(ANSWER);
        SandboxPolicyChangeDTO suggested = startSuggestion(HttpStatus.OK).change();
        String head = pushedHead();
        SandboxPolicyChangeDTO.PolicyChangeDTO first = suggested.policies().getFirst();
        List<String> assigned = Stream.concat(first.assignedTests().stream(), Stream.of("de.example.SortingTest#doesNotExist")).toList();
        List<SandboxPolicyChangeDTO.PolicyChangeDTO> policies = Stream
                .concat(Stream.of(new SandboxPolicyChangeDTO.PolicyChangeDTO(first.previousPolicyPath(), first.document(), assigned)), suggested.policies().stream().skip(1))
                .toList();
        SandboxPolicyChangeDTO invalid = new SandboxPolicyChangeDTO(suggested.baseCommitHash(), "Assign a test that does not exist", policies, suggested.removedPolicyPaths());

        request.postWithResponseBody(basePath + "/policy-suggestion/preview", invalid, SandboxPolicyPreviewDTO.class, HttpStatus.BAD_REQUEST);
        request.putWithResponseBody(savePath(TEST_PREFIX + "instructor1"), invalid, SandboxSuggestionSaveResultDTO.class, HttpStatus.BAD_REQUEST);
        assertThat(pushedHead()).isEqualTo(head);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aSavedChangeThatWritesWhatTheFilesHoldAlreadyNamesTheCommitItWasMadeFor() throws Exception {
        theModelAnswers(ANSWER);
        SandboxPolicyChangeDTO suggested = startSuggestion(HttpStatus.OK).change();
        request.putWithResponseBody(savePath(TEST_PREFIX + "instructor1"), suggested, SandboxSuggestionSaveResultDTO.class, HttpStatus.OK);
        String savedHead = pushedHead();
        // The same policies once more, now as the files of the saved commit: nothing changes, so no commit is made.
        List<SandboxPolicyChangeDTO.PolicyChangeDTO> unchanged = suggested.policies().stream()
                .map(policy -> new SandboxPolicyChangeDTO.PolicyChangeDTO(policy.document().policyPath(), policy.document(), policy.assignedTests())).toList();
        SandboxPolicyChangeDTO noChange = new SandboxPolicyChangeDTO(savedHead, "Save the same policies", unchanged, List.of());

        SandboxSuggestionSaveResultDTO saved = request.putWithResponseBody(savePath(TEST_PREFIX + "instructor1"), noChange, SandboxSuggestionSaveResultDTO.class, HttpStatus.OK);

        assertThat(saved.commitHash()).isEqualTo(savedHead);
        assertThat(pushedHead()).isEqualTo(savedHead);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aSuggestedChangeIsPreviewedAndSavedWhileTheTestsRepositoryHasTheCommitItWasMadeFor() throws Exception {
        theModelAnswers(ANSWER);
        SandboxPolicyChangeDTO suggested = startSuggestion(HttpStatus.OK).change();

        SandboxPolicyPreviewDTO preview = request.postWithResponseBody(basePath + "/policy-suggestion/preview", suggested, SandboxPolicyPreviewDTO.class, HttpStatus.OK);
        assertThat(preview.files()).extracting(SandboxPolicyPreviewDTO.FileDTO::path).contains("SecurityPolicy.yaml", "SecurityPolicy2.yaml");

        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO(suggested.baseCommitHash(), "Let the sorting test read its input", suggested.policies(),
                suggested.removedPolicyPaths());
        SandboxSuggestionSaveResultDTO saved = request.putWithResponseBody(savePath(TEST_PREFIX + "instructor1"), change, SandboxSuggestionSaveResultDTO.class, HttpStatus.OK);

        String savedHead = pushedHead();
        assertThat(savedHead).isNotEqualTo(suggested.baseCommitHash());
        assertThat(saved.commitHash()).isEqualTo(savedHead);
        SandboxPoliciesDTO policies = request.get(basePath + "/policies", HttpStatus.OK, SandboxPoliciesDTO.class);
        assertThat(policies.policies()).extracting(SandboxPoliciesDTO.PolicyDTO::policyPath).containsExactly("SecurityPolicy.yaml", "SecurityPolicy2.yaml");
        // The same request again is the one of a client that got no answer: the server recognizes its commit and saves nothing twice. It names that commit
        // also after someone pushed something else.
        testsRepository.workingCopy().pull().call();
        RepositoryExportTestUtil.writeFilesAndPush(testsRepository, Map.of("test/de/example/Notes.txt", "pushed after the save\n"), "Push something else");
        String laterHead = pushedHead();
        assertThat(request.putWithResponseBody(savePath(TEST_PREFIX + "instructor1"), change, SandboxSuggestionSaveResultDTO.class, HttpStatus.OK).commitHash())
                .isEqualTo(savedHead);
        assertThat(pushedHead()).isEqualTo(laterHead);
        // The change is saved, so the suggestion is outdated and cannot be shown or saved as another commit.
        request.postWithResponseBody(basePath + "/policy-suggestion/preview", suggested, SandboxPolicyPreviewDTO.class, HttpStatus.CONFLICT);
        SandboxPolicyChangeDTO again = new SandboxPolicyChangeDTO(suggested.baseCommitHash(), "Another message", suggested.policies(), suggested.removedPolicyPaths());
        request.putWithResponseBody(savePath(TEST_PREFIX + "instructor1"), again, SandboxSuggestionSaveResultDTO.class, HttpStatus.CONFLICT);
        assertThat(pushedHead()).isEqualTo(laterHead);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aSuggestedChangeIsOnlySavedByTheUserWhoReviewedIt() throws Exception {
        theModelAnswers(ANSWER);
        SandboxPolicyChangeDTO suggested = startSuggestion(HttpStatus.OK).change();
        String head = pushedHead();
        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO(suggested.baseCommitHash(), "Let the sorting test read its input", suggested.policies(),
                suggested.removedPolicyPaths());

        // A browser holds the session of one user for all its tabs, so a tab that kept this save may send it once another user is signed in; the commit
        // would name that user although they did not see the change. The refusal names its own error, so that the dialog can say who has to send it.
        request.performMvcRequest(put(savePath(TEST_PREFIX + "instructor2")).contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(change)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.message").value("error.sandboxReviewedByAnotherUser"));

        assertThat(pushedHead()).isEqualTo(head);
        assertThat(request.putWithResponseBody(savePath(TEST_PREFIX + "instructor1"), change, SandboxSuggestionSaveResultDTO.class, HttpStatus.OK).commitHash())
                .isEqualTo(pushedHead());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aSuggestedChangeIsRefusedOnceTheTestsChangedAlthoughThePolicyEditorCouldStillSaveIt() throws Exception {
        theModelAnswers(ANSWER);
        SandboxPolicyChangeDTO suggested = startSuggestion(HttpStatus.OK).change();
        // Only the body of a test changes. The policies and their tests are as before, so the policy editor merges its change into this commit; but the
        // suggestion was made for what the tests did before.
        RepositoryExportTestUtil.writeFilesAndPush(testsRepository,
                Map.of("test/de/example/SortingTest.java", TEST_CLASS.replace("// UNIQUE_TEST_MARKER", "new java.io.File(\"other.txt\").delete();")), "Change what a test does");
        String head = pushedHead();
        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO(suggested.baseCommitHash(), "Let the sorting test read its input", suggested.policies(),
                suggested.removedPolicyPaths());

        request.postWithResponseBody(basePath + "/policy-suggestion/preview", suggested, SandboxPolicyPreviewDTO.class, HttpStatus.CONFLICT);
        request.putWithResponseBody(savePath(TEST_PREFIX + "instructor1"), change, SandboxSuggestionSaveResultDTO.class, HttpStatus.CONFLICT);

        assertThat(pushedHead()).isEqualTo(head);
        assertThat(request.get(basePath + "/policy-suggestion", HttpStatus.OK, SandboxPolicySuggestionDTO.class).outdated()).isTrue();
        request.postWithResponseBody(basePath + "/policies/preview", suggested, SandboxPolicyPreviewDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aSuggestionThatPermitsAShellCarriesAWarningAlsoOnceTheTestsChanged() throws Exception {
        theModelAnswers(ANSWER.replace("\"reason\": \"The solution reads the numbers to sort from this file.\" } ]",
                "\"reason\": \"The solution reads the numbers to sort from this file.\" } ], \"commands\": [ { \"command\": \"bash\", \"arguments\": [ \"-c\", \"make\" ] } ]"));

        SandboxPolicySuggestionDTO suggestion = startSuggestion(HttpStatus.OK);

        assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.SUCCEEDED);
        assertThat(suggestion.warnings()).singleElement().asString().startsWith(SORTING_TEST + "#sorts: The command \"bash\" starts a shell");
        RepositoryExportTestUtil.writeFilesAndPush(testsRepository, Map.of("notes.txt", "a newer commit\n"), "Add notes");
        SandboxPolicySuggestionDTO outdated = request.get(basePath + "/policy-suggestion", HttpStatus.OK, SandboxPolicySuggestionDTO.class);
        assertThat(outdated.outdated()).isTrue();
        assertThat(outdated.warnings()).isEqualTo(suggestion.warnings());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aRefusedAnswerIsAskedForAgainWithItsProblems() throws Exception {
        String refused = ANSWER.replace(SORTING_TEST + "#sorts", "de.example.UnknownTest").replace("./data/input.txt", "*");
        theModelAnswers(refused, ANSWER);

        SandboxPolicySuggestionDTO suggestion = startSuggestion(HttpStatus.OK);

        assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.SUCCEEDED);
        assertThat(suggestion.change().policies()).hasSize(2);
        List<Map<MessageType, String>> requests = requestsToTheModel(2);
        assertThat(requests.getFirst().get(MessageType.USER)).doesNotContain("Your previous answer was refused");
        assertThat(requests.getLast().get(MessageType.USER)).contains("Your previous answer was refused for the reasons between the following markers.",
                "- The tests repository has no test \"de.example.UnknownTest\". Use only the tests that are listed.\n---END REFUSAL ");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void anObjectWithoutTheTwoListsIsAskedForAgainInsteadOfReadAsAnAnswerThatPermitsNothing() throws Exception {
        String headBefore = pushedHead();
        theModelAnswers("{ \"message\": \"unavailable\" }", "{ \"tests\": [] }");

        SandboxPolicySuggestionDTO suggestion = startSuggestion(HttpStatus.OK);

        assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.FAILED);
        assertThat(suggestion.failure()).isEqualTo(PolicySuggestionFailure.INVALID_ANSWER);
        assertThat(suggestion.change()).isNull();
        assertThat(requestsToTheModel(2).getLast().get(MessageType.USER)).contains("Your previous answer was refused");
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void anAnswerThatIsNoJsonObjectIsAskedForAgain() throws Exception {
        theModelAnswers("The test needs to read data/input.txt, so permit that.", "```json\n" + ANSWER + "```");

        SandboxPolicySuggestionDTO suggestion = startSuggestion(HttpStatus.OK);

        assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.SUCCEEDED);
        assertThat(requestsToTheModel(2).getLast().get(MessageType.USER)).contains("The answer was not a single JSON object in the requested format");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aSuggestionFailsWithTheProblemsIfTheSecondAnswerIsRefusedToo() throws Exception {
        String wildcard = ANSWER.replace("./data/input.txt", "*");
        String headBefore = pushedHead();
        theModelAnswers(wildcard, wildcard);

        SandboxPolicySuggestionDTO suggestion = startSuggestion(HttpStatus.OK);

        assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.FAILED);
        assertThat(suggestion.failure()).isEqualTo(PolicySuggestionFailure.INVALID_ANSWER);
        assertThat(suggestion.problems()).containsExactly(SORTING_TEST + "#sorts: A path must not be the wildcard *, which permits everything.");
        assertThat(suggestion.change()).isNull();
        assertThat(suggestion.tests()).isEmpty();
        // The build results that were read are still reported.
        assertThat(suggestion.builds()).hasSize(2);
        requestsToTheModel(2);
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void anAnswerThatStoppedAtTheOutputLimitIsNotUsed() throws Exception {
        String headBefore = pushedHead();
        // The object is complete, but the model stopped at its output limit, so tests or findings may be missing behind it.
        ChatResponse truncated = new ChatResponse(List.of(new Generation(new AssistantMessage(ANSWER), ChatGenerationMetadata.builder().finishReason("length").build())));
        when(azureOpenAiChatModel.call(any(Prompt.class))).thenReturn(truncated, truncated);

        SandboxPolicySuggestionDTO suggestion = startSuggestion(HttpStatus.OK);

        assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.FAILED);
        assertThat(suggestion.failure()).isEqualTo(PolicySuggestionFailure.INVALID_ANSWER);
        assertThat(suggestion.problems()).hasSize(1);
        assertThat(suggestion.change()).isNull();
        assertThat(suggestion.tests()).isEmpty();
        // The second request says that the first answer could not be read.
        assertThat(requestsToTheModel(2).getLast().get(MessageType.USER)).contains("Your previous answer was refused for the reasons between the following markers.",
                "---\n- " + suggestion.problems().getFirst() + "\n---END REFUSAL ");
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void anEmptyReplyCountsAsNoAnswer() throws Exception {
        String headBefore = pushedHead();
        when(azureOpenAiChatModel.call(any(Prompt.class))).thenReturn(response("  "));

        SandboxPolicySuggestionDTO suggestion = startSuggestion(HttpStatus.OK);

        // Like a request that fails, an empty reply is no answer to refuse, so the model is not asked again at once; an automatic application asks it later.
        assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.FAILED);
        assertThat(suggestion.failure()).isEqualTo(PolicySuggestionFailure.MODEL_FAILED);
        assertThat(suggestion.problems()).isEmpty();
        requestsToTheModel(1);
        assertThat(pushedHead()).isEqualTo(headBefore);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aSuggestionFailsIfTheModelCannotBeReached() throws Exception {
        when(azureOpenAiChatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("connection refused"));

        SandboxPolicySuggestionDTO suggestion = startSuggestion(HttpStatus.OK);

        assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.FAILED);
        assertThat(suggestion.failure()).isEqualTo(PolicySuggestionFailure.MODEL_FAILED);
        assertThat(suggestion.problems()).isEmpty();
        // A failed suggestion can be followed by another one.
        reset(azureOpenAiChatModel);
        theModelAnswers(ANSWER);
        assertThat(startSuggestion(HttpStatus.OK).state()).isEqualTo(PolicySuggestionState.SUCCEEDED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void nothingChangesIfThePoliciesAlreadyPermitWhatTheModelNames() throws Exception {
        theModelAnswers("{ \"tests\": [], \"findings\": [] }");

        SandboxPolicySuggestionDTO suggestion = startSuggestion(HttpStatus.OK);

        assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.SUCCEEDED);
        assertThat(suggestion.change()).isNull();
        assertThat(suggestion.tests()).isEmpty();
        assertThat(suggestion.assignmentChanges()).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void theEndOfTheBuildLogIsGivenToTheModelIfTheBuildFailedBeforeTheTests() throws Exception {
        ProgrammingSubmission failedBuild = programmingExerciseUtilService.createProgrammingSubmission(solutionParticipation, true, "c".repeat(40));
        Result failedResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, BUILT_AT.plusMinutes(1), failedBuild, false, true, 0);
        // The solution participation is no participation of the exercise in the database, so the logs are stored under the exercise of the result.
        failedBuild = programmingSubmissionRepository.findByResultId(failedResult.getId()).orElseThrow();
        buildLogEntryService.saveBuildLogs(List.of(new BuildLogEntry(BUILT_AT.plusMinutes(1), "error: UNIQUE_COMPILE_ERROR_MARKER", failedBuild)), failedBuild, failedResult);
        theModelAnswers("{ \"tests\": [], \"findings\": [] }");

        SandboxPolicySuggestionDTO suggestion = startSuggestion(HttpStatus.OK);

        // The latest result of the solution is the failed build, which ran no test case.
        BuildDTO solutionBuild = suggestion.builds().getLast();
        assertThat(solutionBuild.commitHash()).isEqualTo("c".repeat(40));
        assertThat(solutionBuild.buildFailed()).isTrue();
        assertThat(solutionBuild.testCases()).isZero();
        assertThat(requestsToTheModel(1).getFirst().get(MessageType.USER))
                .contains("The build failed before the tests ran, so it tells nothing about blocked accesses.\nEnd of the build log:\nerror: UNIQUE_COMPILE_ERROR_MARKER");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void anExerciseWithoutASuggestionHasNone() throws Exception {
        assertThat(request.get(basePath + "/policy-suggestion", HttpStatus.NO_CONTENT, SandboxPolicySuggestionDTO.class)).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aSecondSuggestionIsRefusedWhileOneRunsAndAnInterruptedOneIsReplaced() throws Exception {
        String key = String.valueOf(programmingExercise.getId());
        SandboxPolicySuggestionDTO running = new SandboxPolicySuggestionDTO(PolicySuggestionState.ASKING_MODEL, ZonedDateTime.now().minusMinutes(1), pushedHead(), false, List.of(),
                false, List.of(), List.of(), null, List.of(), null, List.of(), List.of());
        suggestions().put(key, jsonMapper.writeValueAsString(running));

        startSuggestion(HttpStatus.CONFLICT);
        assertThat(request.get(basePath + "/policy-suggestion", HttpStatus.OK, SandboxPolicySuggestionDTO.class).state()).isEqualTo(PolicySuggestionState.ASKING_MODEL);
        verify(azureOpenAiChatModel, never()).call(any(Prompt.class));

        // A suggestion whose node went away never ends, so after a while it counts as failed and no longer blocks the next one.
        SandboxPolicySuggestionDTO stale = new SandboxPolicySuggestionDTO(PolicySuggestionState.ASKING_MODEL, ZonedDateTime.now().minusMinutes(31), pushedHead(), false, List.of(),
                false, List.of(), List.of(), null, List.of(), null, List.of(), List.of());
        suggestions().put(key, jsonMapper.writeValueAsString(stale));
        SandboxPolicySuggestionDTO interrupted = request.get(basePath + "/policy-suggestion", HttpStatus.OK, SandboxPolicySuggestionDTO.class);
        assertThat(interrupted.state()).isEqualTo(PolicySuggestionState.FAILED);
        assertThat(interrupted.failure()).isEqualTo(PolicySuggestionFailure.INTERRUPTED);
        theModelAnswers(ANSWER);
        assertThat(startSuggestion(HttpStatus.OK).state()).isEqualTo(PolicySuggestionState.SUCCEEDED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aStoredSuggestionThatCannotBeReadCountsAsNone() throws Exception {
        suggestions().put(String.valueOf(programmingExercise.getId()), "{ \"state\": \"A_STATE_OF_ANOTHER_RELEASE\" }");

        request.get(basePath + "/policy-suggestion", HttpStatus.NO_CONTENT, SandboxPolicySuggestionDTO.class);
        theModelAnswers(ANSWER);
        assertThat(startSuggestion(HttpStatus.OK).state()).isEqualTo(PolicySuggestionState.SUCCEEDED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aSuggestionNeedsAJavaExerciseWithAnActiveSandbox() throws Exception {
        testsRepository.workingCopy().pull().call();
        RepositoryExportTestUtil.writeFilesAndPush(testsRepository,
                Map.of("test/de/example/SortingTest.java", TEST_CLASS.replace("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n", "")), "Switch the sandbox off");
        startSuggestion(HttpStatus.BAD_REQUEST);

        programmingExercise.setProgrammingLanguage(ProgrammingLanguage.PYTHON);
        programmingExerciseRepository.save(programmingExercise);
        startSuggestion(HttpStatus.BAD_REQUEST);

        request.get(basePath + "/policy-suggestion", HttpStatus.NO_CONTENT, SandboxPolicySuggestionDTO.class);
        verify(azureOpenAiChatModel, never()).call(any(Prompt.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void editorsCannotAskForASuggestionOrReadOne() throws Exception {
        String head = pushedHead();
        SandboxPolicyChangeDTO change = anyChange();

        startSuggestion(HttpStatus.FORBIDDEN);
        request.get(basePath + "/policy-suggestion", HttpStatus.FORBIDDEN, SandboxPolicySuggestionDTO.class);
        verify(azureOpenAiChatModel, never()).call(any(Prompt.class));
        // An editor previews a change in the policy editor, but neither previews nor saves a suggested one.
        request.postWithResponseBody(basePath + "/policy-suggestion/preview", change, SandboxPolicyPreviewDTO.class, HttpStatus.FORBIDDEN);
        request.putWithResponseBody(savePath(TEST_PREFIX + "editor1"), change, SandboxSuggestionSaveResultDTO.class, HttpStatus.FORBIDDEN);
        assertThat(pushedHead()).isEqualTo(head);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentsCannotAskForASuggestionOrReadOne() throws Exception {
        startSuggestion(HttpStatus.FORBIDDEN);
        request.get(basePath + "/policy-suggestion", HttpStatus.FORBIDDEN, SandboxPolicySuggestionDTO.class);
        request.postWithResponseBody(basePath + "/policy-suggestion/preview", anyChange(), SandboxPolicyPreviewDTO.class, HttpStatus.FORBIDDEN);
        request.putWithResponseBody(savePath(TEST_PREFIX + "student1"), anyChange(), SandboxSuggestionSaveResultDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor2", roles = "USER")
    void instructorsOfAnotherCourseCannotAskForASuggestionOrReadOne() throws Exception {
        userUtilService.addInstructorToCourse(TEST_PREFIX + "instructor2", courseUtilService.addEmptyCourse());

        startSuggestion(HttpStatus.FORBIDDEN);
        request.get(basePath + "/policy-suggestion", HttpStatus.FORBIDDEN, SandboxPolicySuggestionDTO.class);
        verify(azureOpenAiChatModel, never()).call(any(Prompt.class));
        request.postWithResponseBody(basePath + "/policy-suggestion/preview", anyChange(), SandboxPolicyPreviewDTO.class, HttpStatus.FORBIDDEN);
        request.putWithResponseBody(savePath(TEST_PREFIX + "instructor2"), anyChange(), SandboxSuggestionSaveResultDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void theEndpointsReportANonexistentExerciseToAdministrators() throws Exception {
        String missingExercisePath = "/api/sandbox/programming-exercises/" + (programmingExercise.getId() + 1_000_000);

        request.postWithResponseBody(missingExercisePath + "/policy-suggestion", null, SandboxPolicySuggestionDTO.class, HttpStatus.NOT_FOUND);
        request.get(missingExercisePath + "/policy-suggestion", HttpStatus.NOT_FOUND, SandboxPolicySuggestionDTO.class);
        request.postWithResponseBody(missingExercisePath + "/policy-suggestion/preview", anyChange(), SandboxPolicyPreviewDTO.class, HttpStatus.NOT_FOUND);
        request.putWithResponseBody(savePath(missingExercisePath, "admin"), anyChange(), SandboxSuggestionSaveResultDTO.class, HttpStatus.NOT_FOUND);
    }
}
