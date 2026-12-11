package de.tum.cit.aet.artemis.hyperion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties.Api;
import de.tum.cit.aet.artemis.core.config.llm.LlmTestCatalog;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionFailureMode;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionFilterDecisionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionFilterVerdictDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionFilterService.Candidate;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionFilterService.Outcome;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionFilterService.Verdict;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.PoolOptionOutput;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput;

class HyperionQuizQuestionFilterServiceTest {

    private static final String MATERIAL = "-----BEGIN UNTRUSTED INPUT-----\n[p3.1] PUT is idempotent.\n-----END UNTRUSTED INPUT-----";

    private static final String COMPETENCIES = "[C1] Competency: HTTP\nIntended cognitive level: UNDERSTAND";

    @Mock
    private ChatModel chatModel;

    @Mock
    private LLMTokenUsageService llmTokenUsageService;

    private HyperionQuizQuestionFilterService service;

    private AutoCloseable mocks;

    private Course course;

    @BeforeEach
    void setup() {
        mocks = MockitoAnnotations.openMocks(this);
        lenient().when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        service = new HyperionQuizQuestionFilterService(configuredModels(ChatClient.create(chatModel), "judge-x"), new HyperionPromptTemplateService(), llmTokenUsageService,
                JsonObjectMapper.get());
        course = new Course();
        course.setId(42L);
        course.setTitle("Software Engineering");
    }

    @AfterEach
    void tearDown() throws Exception {
        mocks.close();
    }

    @Test
    void judge_showsEveryQuestionWithLetteredOptionsTheKeyAndTheExplanations() {
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        when(chatModel.call(prompt.capture())).thenReturn(response("{ \"results\": [] }"));

        service.judge(course, 7L, COMPETENCIES, MATERIAL, List.of(candidate(), candidate()), () -> true);

        assertThat(prompt.getValue().getSystemMessage().getText()).startsWith("You check generated exam questions");
        assertThat(prompt.getValue().getUserMessage().getText()).contains("Course: Software Engineering").contains(COMPETENCIES).contains(MATERIAL).contains("## Questions (2)")
                .contains("### Q1: single-choice, requested difficulty MEDIUM; about page 3").contains("### Q2: single-choice").contains("A) PUT\nB) POST\nC) PATCH\nD) GET")
                .contains("**Keyed correct:** A").contains("- A: Repeating PUT leaves the same state.").contains("- B: (none)").contains("- Question: PUT is idempotent.");
        verify(llmTokenUsageService).trackModelCallTokenUsage(any(ChatResponse.class), eq(LLMServiceType.HYPERION), eq("HYPERION_QUIZ_QUESTION_FILTER"), any());
    }

    @Test
    void judge_readsAcceptRepairAndRejectByTheQuestionsIds() {
        when(chatModel.call(any(Prompt.class))).thenReturn(response(
                """
                        { "results": [
                          { "id": "Q3", "solved": "A", "verdict": "REJECT", "issues": ["KEY", "UNKNOWN"], "reason": "Two options are correct.", "repaired": null },
                          { "id": "Q1", "solved": "A", "verdict": "ACCEPT", "issues": [], "reason": "", "repaired": null },
                          { "id": "Q2", "solved": "A", "verdict": "repair", "issues": ["EXPLANATIONS", "STANDALONE"], "reason": "The code is missing.",
                            "repaired": { "title": "Idempotent methods", "questionText": "Which method is idempotent?",
                                          "options": [ { "text": "A) PUT", "correct": true, "explanation": "Same state." }, { "text": "B) POST", "correct": false, "explanation": "New resource." },
                                                       { "text": "C) PATCH", "correct": false, "explanation": "Relative change." }, { "text": "D) GET", "correct": false, "explanation": "Reads only." } ],
                                          "explanation": "Repeat it." } }
                        ] }"""));

        List<Verdict> verdicts = service.judge(course, 7L, COMPETENCIES, MATERIAL, List.of(candidate(), candidate(), candidate()), () -> true);

        assertThat(verdicts).extracting(Verdict::outcome).containsExactly(Outcome.ACCEPT, Outcome.REPAIR, Outcome.REJECT);
        assertThat(verdicts.get(0).reason()).isEmpty();
        assertThat(verdicts.get(1).failures()).containsExactlyInAnyOrder(QuizQuestionFailureMode.EXPLANATION, QuizQuestionFailureMode.STANDALONE);
        assertThat(verdicts.get(1).repaired()).isNotNull();
        assertThat(HyperionQuizQuestionPoolQuestionMapper.mapRepair(verdicts.get(1).repaired(), QuizQuestionGenerationType.SINGLE_CHOICE, 1, 3).question())
                .satisfies(repaired -> assertThat(repaired.options()).extracting(GeneratedQuizAnswerOptionDTO::text).containsExactly("PUT", "POST", "PATCH", "GET"));
        assertThat(verdicts.get(2).failures()).containsExactly(QuizQuestionFailureMode.FACTUAL_ERROR);
        assertThat(verdicts.get(2).reason()).isEqualTo("Two options are correct.");
    }

    @Test
    void judge_leavesAQuestionWithoutAUsableVerdictEmpty() {
        when(chatModel.call(any(Prompt.class))).thenReturn(response("""
                { "results": [
                  { "id": "Q1", "solved": "A", "verdict": "MAYBE", "issues": [], "reason": "" },
                  { "id": "Q2", "solved": "A", "verdict": "REPAIR", "issues": ["KEY"], "reason": "Wrong key." }
                ] }"""));

        assertThat(service.judge(course, 7L, COMPETENCIES, MATERIAL, List.of(candidate(), candidate(), candidate()), () -> true)).containsExactly(null, null, null);
    }

    @Test
    void judge_ignoresAResultWhoseIdNamesNoQuestion() {
        when(chatModel.call(any(Prompt.class))).thenReturn(response("""
                { "results": [
                  { "id": "Q0", "solved": "A", "verdict": "ACCEPT", "issues": [], "reason": "" },
                  { "id": "Q9", "solved": "A", "verdict": "ACCEPT", "issues": [], "reason": "" },
                  { "id": "Q2", "solved": "B", "verdict": "REJECT", "issues": ["AMBIGUOUS"], "reason": "Unclear." }
                ] }"""));

        List<Verdict> verdicts = service.judge(course, 7L, COMPETENCIES, MATERIAL, List.of(candidate(), candidate()), () -> true);

        assertThat(verdicts.getFirst()).isNull();
        assertThat(verdicts.get(1).outcome()).isEqualTo(Outcome.REJECT);
    }

    @Test
    void judge_doesNotTakeAResultWhoseIdIsNoQuestionIdForItsPosition() {
        // "Q100" and "first" name no question; were they taken for their positions, the acceptance would fill the first question's verdict before its rejection
        when(chatModel.call(any(Prompt.class))).thenReturn(response("""
                { "results": [
                  { "id": "Q100", "solved": "A", "verdict": "ACCEPT", "issues": [], "reason": "" },
                  { "id": "first", "solved": "A", "verdict": "ACCEPT", "issues": [], "reason": "" },
                  { "id": "Q1", "solved": "B", "verdict": "REJECT", "issues": ["AMBIGUOUS"], "reason": "Unclear." }
                ] }"""));

        List<Verdict> verdicts = service.judge(course, 7L, COMPETENCIES, MATERIAL, List.of(candidate(), candidate()), () -> true);

        assertThat(verdicts.getFirst().outcome()).isEqualTo(Outcome.REJECT);
        assertThat(verdicts.get(1)).isNull();
        assertThat(HyperionQuizQuestionFilterService.indexOf(" ", 1)).isEqualTo(1);
        assertThat(HyperionQuizQuestionFilterService.indexOf("q 2", 0)).isEqualTo(1);
    }

    @Test
    void judge_givesAResultWithAnIdPriorityOverOneWithoutAnIdAtTheSamePosition() {
        // the result without an ID stands at the position of Q1, which a later result names; it takes no question's place
        when(chatModel.call(any(Prompt.class))).thenReturn(response("""
                [ { "solved": "A", "verdict": "ACCEPT", "issues": [], "reason": "" },
                  { "id": "Q1", "solved": "B", "verdict": "REJECT", "issues": ["KEY"], "reason": "The key is wrong." } ]"""));

        List<Verdict> verdicts = service.judge(course, 7L, COMPETENCIES, MATERIAL, List.of(candidate(), candidate()), () -> true);

        assertThat(verdicts.getFirst().outcome()).isEqualTo(Outcome.REJECT);
        assertThat(verdicts.get(1)).isNull();
    }

    @Test
    void judge_givesNoVerdictForAnAcceptanceWhoseSolutionIsNotTheKey() {
        when(chatModel.call(any(Prompt.class))).thenReturn(response("""
                { "results": [
                  { "id": "Q1", "solved": "B", "verdict": "ACCEPT", "issues": [], "reason": "" },
                  { "id": "Q2", "solved": "", "verdict": "ACCEPT", "issues": [], "reason": "" },
                  { "id": "Q3", "solved": "a", "verdict": "ACCEPT", "issues": [], "reason": "" }
                ] }"""));

        List<Verdict> verdicts = service.judge(course, 7L, COMPETENCIES, MATERIAL, List.of(candidate(), candidate(), candidate()), () -> true);

        // the questions are keyed A: an acceptance of B or of no readable solution is judged again
        assertThat(verdicts.get(0)).isNull();
        assertThat(verdicts.get(1)).isNull();
        assertThat(verdicts.get(2).outcome()).isEqualTo(Outcome.ACCEPT);
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void solvesAsKeyed_comparesTheLettersOfTheSolutionWithTheKeyedOptions() {
        GeneratedQuizQuestionDTO keyedAAndC = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, "HTTP Methods", "Which methods are idempotent?",
                List.of(new GeneratedQuizAnswerOptionDTO("PUT", true, null, null), new GeneratedQuizAnswerOptionDTO("POST", false, null, null),
                        new GeneratedQuizAnswerOptionDTO("DELETE", true, null, null), new GeneratedQuizAnswerOptionDTO("PATCH", false, null, null)),
                null, null);

        assertThat(HyperionQuizQuestionFilterService.solvesAsKeyed("A, C", keyedAAndC)).isTrue();
        assertThat(HyperionQuizQuestionFilterService.solvesAsKeyed("C and A", keyedAAndC)).isTrue();
        // a solution with anything besides option letters is not taken as one
        assertThat(HyperionQuizQuestionFilterService.solvesAsKeyed("neither A nor C", keyedAAndC)).isFalse();
        assertThat(HyperionQuizQuestionFilterService.solvesAsKeyed("Options A and C", keyedAAndC)).isFalse();
        // each gap between letters is read in one way only, so a long answer that is no solution is rejected at once
        assertThat(HyperionQuizQuestionFilterService.solvesAsKeyed("a" + "\t\ta".repeat(40) + "!", keyedAAndC)).isFalse();
        assertThat(HyperionQuizQuestionFilterService.solvesAsKeyed("A", keyedAAndC)).isFalse();
        assertThat(HyperionQuizQuestionFilterService.solvesAsKeyed("A, B, C", keyedAAndC)).isFalse();
        assertThat(HyperionQuizQuestionFilterService.solvesAsKeyed("none", keyedAAndC)).isFalse();
        assertThat(HyperionQuizQuestionFilterService.solvesAsKeyed(null, keyedAAndC)).isFalse();
    }

    @Test
    void judge_leavesAQuestionWhoseNamedResultIsUnusableToTheNextCallAndTakesNoAcceptanceThatNamesAFailingCriterion() {
        when(chatModel.call(any(Prompt.class))).thenReturn(response("""
                [ { "solved": "A", "verdict": "ACCEPT", "issues": [], "reason": "" }, { "id": "Q1", "solved": "B", "verdict": "ACCEPT", "issues": [], "reason": "" },
                  { "id": "Q2", "solved": "A", "verdict": "ACCEPT", "issues": ["EXPLANATIONS"], "reason": "" } ]"""));

        List<Verdict> verdicts = service.judge(course, 7L, COMPETENCIES, MATERIAL, List.of(candidate(), candidate()), () -> true);

        assertThat(verdicts).hasSize(2).containsOnlyNulls();
    }

    @Test
    void judge_takesAResultWithoutAnIdForItsPosition() {
        when(chatModel.call(any(Prompt.class))).thenReturn(response(
                """
                        [ { "solved": "A", "verdict": "ACCEPT", "issues": [], "reason": "" }, { "id": "", "solved": "B", "verdict": "REJECT", "issues": ["AMBIGUOUS"], "reason": "Unclear." } ]"""));

        List<Verdict> verdicts = service.judge(course, 7L, COMPETENCIES, MATERIAL, List.of(candidate(), candidate()), () -> true);

        assertThat(verdicts).extracting(Verdict::outcome).containsExactly(Outcome.ACCEPT, Outcome.REJECT);
    }

    @Test
    void judge_givesNoVerdictWhenTheCallFailsOrTheAnswerCannotBeRead() {
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("judge unavailable")).thenReturn(response("not json at all"));

        assertThat(service.judge(course, 7L, COMPETENCIES, MATERIAL, List.of(candidate()), () -> true)).containsExactly((Verdict) null);
        assertThat(service.judge(course, 7L, COMPETENCIES, MATERIAL, List.of(candidate()), () -> true)).containsExactly((Verdict) null);
    }

    @Test
    void judge_failsWithoutAJudgePreset() {
        HyperionQuizQuestionFilterService unconfigured = new HyperionQuizQuestionFilterService(
                new HyperionQuizQuestionPoolModelService(mock(LlmClientService.class), new HyperionPromptTemplateService(), "", ""), new HyperionPromptTemplateService(),
                llmTokenUsageService, JsonObjectMapper.get());

        assertThatThrownBy(() -> unconfigured.judge(course, 7L, COMPETENCIES, MATERIAL, List.of(candidate()), () -> true)).isInstanceOf(ServiceUnavailableAlertException.class);
    }

    @Test
    void repairLength_namesTheLengthsOfEveryQuestionAndReadsTheRewrittenQuestionsInOrder() {
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        when(chatModel.call(prompt.capture())).thenReturn(response("""
                { "questions": [
                  { "title": "HTTP Methods", "questionText": "Which method is idempotent?",
                    "options": [ { "text": "PUT", "correct": true, "explanation": "Same state." },
                                 { "text": "POST, which the server applies once per request", "correct": false, "explanation": "New resource." },
                                 { "text": "PATCH", "correct": false, "explanation": "Relative change." }, { "text": "GET", "correct": false, "explanation": "Reads only." } ],
                    "explanation": "PUT is idempotent." }
                ] }"""));

        List<PoolQuestionOutput> rewritten = service.repairLength(course, 7L, MATERIAL, List.of(candidate().question(), candidate().question()), () -> true);

        assertThat(prompt.getValue().getSystemMessage().getText()).startsWith("You repair multiple-choice questions");
        assertThat(prompt.getValue().getUserMessage().getText()).contains(MATERIAL).contains("## Questions (2)")
                .contains("### Q1\nProblem: The correct option has 3 characters, the wrong options 3 to 5 characters.").contains("### Q2\nProblem:")
                .contains("\"text\" : \"PATCH\"");
        assertThat(rewritten).hasSize(2);
        assertThat(rewritten.get(0)).isNotNull();
        assertThat(rewritten.get(0).options()).extracting(PoolOptionOutput::text).containsExactly("PUT", "POST, which the server applies once per request", "PATCH", "GET");
        assertThat(rewritten.get(1)).isNull();
        verify(llmTokenUsageService).trackModelCallTokenUsage(any(ChatResponse.class), eq(LLMServiceType.HYPERION), eq("HYPERION_QUIZ_QUESTION_LENGTH_REPAIR"), any());
    }

    @Test
    void lengthProblem_namesTheLengthsAndWhetherTheCorrectOptionsAreLongerOrShorter() {
        GeneratedQuizQuestionDTO longer = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.SINGLE_CHOICE, "HTTP", "Which method is idempotent?",
                List.of(new GeneratedQuizAnswerOptionDTO("PUT, which replaces the resource", true, null, "a"), new GeneratedQuizAnswerOptionDTO("POST", false, null, "b"),
                        new GeneratedQuizAnswerOptionDTO("PATCH", false, null, "c"), new GeneratedQuizAnswerOptionDTO("CONNECT", false, null, "d")),
                null, "Because.");
        GeneratedQuizQuestionDTO shorter = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, "HTTP", "Which methods are idempotent?",
                List.of(new GeneratedQuizAnswerOptionDTO("GET", true, null, "a"), new GeneratedQuizAnswerOptionDTO("PUT", true, null, "b"),
                        new GeneratedQuizAnswerOptionDTO("POST, which creates a resource", false, null, "c"),
                        new GeneratedQuizAnswerOptionDTO("PATCH, which changes a part", false, null, "d")),
                null, "Because.");

        assertThat(HyperionQuizQuestionFilterService.lengthProblem(longer))
                .startsWith("The correct option has 32 characters, the wrong options 4 to 7 characters. Every correct option is longer than every wrong one.");
        assertThat(HyperionQuizQuestionFilterService.lengthProblem(shorter))
                .startsWith("The correct options have 3 characters, the wrong options 27 to 30 characters. Every correct option is shorter than every wrong one.");
    }

    @Test
    void repairLength_givesNoAnswerWhenTheCallFailsOrTheAnswerCannotBeRead() {
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("judge unavailable")).thenReturn(response("not json at all"));

        assertThat(service.repairLength(course, 7L, MATERIAL, List.of(candidate().question()), () -> true)).isNull();
        assertThat(service.repairLength(course, 7L, MATERIAL, List.of(candidate().question()), () -> true)).isNull();
    }

    @Test
    void decisionOf_rejectsWithTheFailingModesAndAcceptsOrRepairsWithoutAFlag() {
        QuizQuestionFilterDecisionDTO rejected = HyperionQuizQuestionFilterService.decisionOf(Outcome.REJECT, Set.of(QuizQuestionFailureMode.FACTUAL_ERROR), "Wrong key.");
        QuizQuestionFilterDecisionDTO repaired = HyperionQuizQuestionFilterService.decisionOf(Outcome.REPAIR, Set.of(QuizQuestionFailureMode.EXPLANATION), "Wrong numbers.");
        QuizQuestionFilterDecisionDTO accepted = HyperionQuizQuestionFilterService.decisionOf(Outcome.ACCEPT, Set.of(), "");

        assertThat(rejected.accepted()).isFalse();
        assertThat(rejected.aggregateScore()).isZero();
        assertThat(rejected.verdicts()).extracting(QuizQuestionFilterVerdictDTO::mode).containsExactlyElementsOf(HyperionQuizQuestionFilterService.JUDGED_MODES);
        assertThat(rejected.verdicts()).filteredOn(QuizQuestionFilterVerdictDTO::triggered).singleElement().satisfies(verdict -> {
            assertThat(verdict.mode()).isEqualTo(QuizQuestionFailureMode.FACTUAL_ERROR);
            assertThat(verdict.severity()).isEqualTo(1.0);
            assertThat(verdict.justification()).isEqualTo("Wrong key.");
        });
        assertThat(repaired.accepted()).isTrue();
        assertThat(repaired.repaired()).isTrue();
        assertThat(repaired.verdicts()).allSatisfy(verdict -> assertThat(verdict.severity()).isZero());
        assertThat(repaired.verdicts()).filteredOn(verdict -> verdict.mode() == QuizQuestionFailureMode.EXPLANATION).singleElement()
                .satisfies(verdict -> assertThat(verdict.justification()).isEqualTo("Repaired: Wrong numbers."));
        assertThat(accepted.accepted()).isTrue();
        assertThat(accepted.repaired()).isFalse();
        assertThat(accepted.aggregateScore()).isEqualTo(1.0);
    }

    @Test
    void rejectedRepair_keepsTheFailuresAndSaysWhyTheRepairWasDiscarded() {
        Verdict verdict = new Verdict(Outcome.REPAIR, Set.of(QuizQuestionFailureMode.STANDALONE), "The data is missing.", null);

        QuizQuestionFilterDecisionDTO decision = verdict.rejectedRepair("The repaired question was discarded: CORRECT_COUNT.");

        assertThat(decision.accepted()).isFalse();
        assertThat(decision.repaired()).isFalse();
        assertThat(decision.rationale()).isEqualTo("The data is missing. The repaired question was discarded: CORRECT_COUNT.");
        assertThat(decision.verdicts()).filteredOn(QuizQuestionFilterVerdictDTO::triggered).extracting(QuizQuestionFilterVerdictDTO::mode)
                .containsExactly(QuizQuestionFailureMode.STANDALONE);
    }

    @Test
    void failureModeOf_mapsEveryCriterionOfThePrompt() {
        assertThat(List.of("KEY", "explanations", "Explanation", "AMBIGUOUS", "DISTRACTORS", "STANDALONE", "COMPETENCY", "DIFFICULTY"))
                .extracting(issue -> HyperionQuizQuestionFilterService.failureModeOf(issue).orElseThrow()).containsExactly(QuizQuestionFailureMode.FACTUAL_ERROR,
                        QuizQuestionFailureMode.EXPLANATION, QuizQuestionFailureMode.EXPLANATION, QuizQuestionFailureMode.AMBIGUOUS_CORRECT_ANSWER,
                        QuizQuestionFailureMode.ILL_FORMED_DISTRACTORS, QuizQuestionFailureMode.STANDALONE, QuizQuestionFailureMode.OFF_TOPIC, QuizQuestionFailureMode.DIFFICULTY);
        assertThat(HyperionQuizQuestionFilterService.failureModeOf("STYLE")).isEmpty();
    }

    @Test
    void outputSchemaLetsTheModelLeaveOutTheRepairedQuestion() {
        assertThat(HyperionQuizQuestionFilterService.OUTPUT.jsonSchema()).contains("\"repaired\"")
                .containsPattern("\"required\" : \\[ \"id\", \"solved\", \"verdict\", \"issues\", \"reason\" \\]");
    }

    @Test
    void judgeModelIsTheModelOfTheJudgePreset() {
        assertThat(service.getJudgeModel()).isEqualTo("judge-x");
    }

    private static HyperionQuizQuestionPoolModelService configuredModels(ChatClient chatClient, String judgeModel) {
        LlmClientService llmClientService = mock(LlmClientService.class);
        lenient().when(llmClientService.chatClient("judge")).thenReturn(chatClient);
        lenient().when(llmClientService.structuredOutputOptions(eq("judge"), anyString())).thenAnswer(_ -> ChatOptions.builder());
        lenient().when(llmClientService.preset("judge")).thenReturn(LlmTestCatalog.preset("logos", judgeModel, Api.RESPONSES));
        return new HyperionQuizQuestionPoolModelService(llmClientService, new HyperionPromptTemplateService(), "generator", "judge");
    }

    private static ChatResponse response(String content) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(content))));
    }

    private static Candidate candidate() {
        List<GeneratedQuizAnswerOptionDTO> options = List.of(new GeneratedQuizAnswerOptionDTO("PUT", true, null, "Repeating PUT leaves the same state."),
                new GeneratedQuizAnswerOptionDTO("POST", false, null, null), new GeneratedQuizAnswerOptionDTO("PATCH", false, null, null),
                new GeneratedQuizAnswerOptionDTO("GET", false, null, null));
        return new Candidate(
                new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.SINGLE_CHOICE, "HTTP Methods", "Which method is idempotent?", options, null, "PUT is idempotent."),
                QuizQuestionDifficulty.MEDIUM, "page 3");
    }
}
