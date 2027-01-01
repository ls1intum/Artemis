package de.tum.cit.aet.artemis.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.List;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.core.connector.MockRestClientServers;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.exercise.dto.ProblemStatementRenderRequestDTO;
import de.tum.cit.aet.artemis.exercise.dto.RenderedProblemStatementDTO;
import de.tum.cit.aet.artemis.exercise.dto.ResultSummaryInputDTO;
import de.tum.cit.aet.artemis.exercise.dto.TestFeedbackInputDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

class ProblemStatementRenderingIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "psrendering";

    private static final String RENDER_URL = "/api/exercise/problem-statement/render";

    private static final String FIXTURE_IMAGE_NAME = "test-fixture.png";

    @Autowired
    private JsonMapper objectMapper;

    @Autowired
    private MockRestClientServers servers;

    private MockRestServiceServer renderer;

    @BeforeEach
    void setUp() {
        renderer = servers.serverOf("plantUmlRestClient");
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 1, 1);
    }

    @AfterEach
    void cleanUpFixtureImage() throws IOException {
        Path fixturePath = FilePathConverter.getMarkdownFilePath().resolve(FIXTURE_IMAGE_NAME);
        Files.deleteIfExists(fixturePath);
    }

    @AfterEach
    void verifyRendererCalls() {
        try {
            renderer.verify();
        }
        finally {
            renderer.reset();
        }
    }

    private void expectDiagram(String source, boolean dark) {
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><text>Rendered diagram</text><script>alert(1)</script></svg>";
        renderer.expect(requestTo("http://plantuml.invalid/render/svg")).andExpect(jsonPath("$.source").value(source)).andExpect(jsonPath("$.dark").value(dark))
                .andRespond(withSuccess(svg, MediaType.parseMediaType("image/svg+xml")));
    }

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    private ProgrammingExercise createExercise() {
        var course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndTestCases(TEST_PREFIX);
        var exercise = (ProgrammingExercise) course.getExercises().iterator().next();
        exercise.setReleaseDate(ZonedDateTime.now().minusDays(1));
        exercise.setProblemStatement("Saved statement");
        return exerciseRepository.save(exercise);
    }

    private static String statementUrl(ProgrammingExercise exercise) {
        return "/api/exercise/exercises/" + exercise.getId() + "/problem-statement";
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void savedStatementUsesOnlyTheVisibleResultsOfTheRequestedParticipation() throws Exception {
        var exercise = createExercise();
        var test = programmingExerciseUtilService.addTestCaseToProgrammingExercise(exercise, "testSort");
        exercise.setProblemStatement("[task][Sort](<testid>" + test.getId() + "</testid>)\n\n@startuml\nclass A #testsColor(<testid>" + test.getId() + "</testid>)\n@enduml");
        exerciseRepository.save(exercise);
        var result = participationUtilService.addProgrammingParticipationWithResultForExercise(exercise, TEST_PREFIX + "student1");
        result.setAssessmentType(AssessmentType.AUTOMATIC);
        result.setCompletionDate(ZonedDateTime.now().minusMinutes(1));
        resultRepository.save(result);
        participationUtilService.addTestCaseFeedbackToResult(result, test, false, "do not embed the feedback detail");
        expectDiagram("@startuml\nclass A #red\n@enduml", false);
        var html = request.get(statementUrl(exercise) + "?participationId=" + result.getSubmission().getParticipation().getId(), HttpStatus.OK, RenderedProblemStatementDTO.class)
                .html();
        assertThat(html).contains("artemis-task-fail", "Rendered diagram").doesNotContain("do not embed", "<script", "testsColor");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void savedStatementChecksReleaseOwnershipAndExerciseBinding() throws Exception {
        var exercise = createExercise();
        var other = createExercise();
        var peer = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student2");
        var mine = participationUtilService.addStudentParticipationForProgrammingExercise(other, TEST_PREFIX + "student1");
        assertThat(request.get(statementUrl(exercise), HttpStatus.OK, RenderedProblemStatementDTO.class).html()).contains("Saved statement");
        for (Long id : List.of(peer.getId(), mine.getId())) {
            request.get(statementUrl(exercise) + "?participationId=" + id, HttpStatus.FORBIDDEN, RenderedProblemStatementDTO.class);
        }
        exercise.setReleaseDate(ZonedDateTime.now().plusDays(2));
        exerciseRepository.save(exercise);
        request.get(statementUrl(exercise), HttpStatus.FORBIDDEN, RenderedProblemStatementDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void savedStatementDoesNotExposeExamContentOrStaffPreview() throws Exception {
        var exercise = programmingExerciseUtilService.addEnrolledCourseExamExerciseGroupWithOneProgrammingExerciseAndTestCases(TEST_PREFIX);
        request.get(statementUrl(exercise), HttpStatus.FORBIDDEN, RenderedProblemStatementDTO.class);
        var body = new ProblemStatementRenderRequestDTO("preview", null, null, "en", false, false, false, false);
        request.queryWithResponseBody(statementUrl(createExercise()) + "/preview", body, RenderedProblemStatementDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void instructorPreviewResolvesTaskAndDiagramWithoutSavingTheDraft() throws Exception {
        var exercise = createExercise();
        var test = programmingExerciseUtilService.addTestCaseToProgrammingExercise(exercise, "testSort");
        var results = List.of(new TestFeedbackInputDTO(test.getId(), "masked", true, null, null));
        var body = new ProblemStatementRenderRequestDTO("[task][Sort](testSort)\n\n@startuml\nclass A #testsColor(testSort)\n@enduml\n\n`[task][Literal](testSort)`", results, null,
                "en", false, false, false, false);
        expectDiagram("@startuml\nclass A #green\n@enduml", false);
        var response = request.queryWithResponseBody(statementUrl(exercise) + "/preview", body, RenderedProblemStatementDTO.class, HttpStatus.OK);
        assertThat(response.html()).contains("artemis-task-success", "Rendered diagram", "[task][Literal](testSort)").doesNotContain("testsColor");
        assertThat(exerciseRepository.findByIdElseThrow(exercise.getId()).getProblemStatement()).isEqualTo("Saved statement");
    }

    // --- Basic rendering ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldRenderPlainMarkdown() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("# Hello\n\nThis is **bold** text.", null, null, "en", false, true, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).startsWith("<!DOCTYPE html>");
        assertThat(result.html()).contains("<html lang=\"en\">");
        assertThat(result.html()).contains("<meta charset=\"UTF-8\">");
        assertThat(result.html()).contains("<h1>Hello</h1>");
        assertThat(result.html()).contains("<strong>bold</strong>");
        assertThat(result.html()).contains("artemis-problem-statement");
        assertThat(result.rendererVersion()).isEqualTo("1.0.0");
        assertThat(result.contentHash()).isNotBlank();
        assertThat(result.interactiveScript()).isNotNull();
    }

    /** Released versions of the apps and the VS Code extension send POST. */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldAcceptPostFromOlderApps() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("# Hello", null, null, "en", false, true, null, null);

        RenderedProblemStatementDTO queried = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);
        RenderedProblemStatementDTO posted = request.postWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(posted).isEqualTo(queried);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldRenderMarkdownTables() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("| Col A | Col B |\n|-------|-------|\n| 1     | 2     |", null, null, "en", false, true, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("<table");
        assertThat(result.html()).contains("<th>Col A</th>");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldReturnEmptyForBlankMarkdown() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("   \n  \t  ", null, null, "en", false, true, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).isEmpty();
    }

    // --- XSS / Sanitization ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldStripScriptTags() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("<script>alert('xss')</script>\n\nSafe text", null, null, "en", false, true, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).doesNotContain("alert('xss')");
        assertThat(result.html()).contains("Safe text");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldStripEventHandlers() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("<img src=x onerror=alert('xss')>\n\n<a href=\"javascript:alert('xss')\">click</a>", null, null, "en", false, true, null,
                null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).doesNotContain("<img src=x onerror");
        assertThat(result.html()).doesNotContain("href=\"javascript:");
    }

    // --- Tasks with test results ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldRenderTasksWithTestResults() throws Exception {
        var testResults = List.of(new TestFeedbackInputDTO(1L, "testSort", true, null, 1.0), new TestFeedbackInputDTO(2L, "testEdge", false, "Array index out of bounds", 0.0));
        var body = new ProblemStatementRenderRequestDTO("[task][Sort Method](<testid>1</testid>,<testid>2</testid>)", testResults, null, "en", false, true, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("data-task-name");
        assertThat(result.html()).contains("Sort Method");
        assertThat(result.html()).contains("artemis-task-fail");
        assertThat(result.html()).contains("data-feedback");
        assertThat(result.html()).contains("Array index out of bounds");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldShowSuccessWhenAllTestsPass() throws Exception {
        var testResults = List.of(new TestFeedbackInputDTO(1L, "testA", true, null, 1.0));
        var body = new ProblemStatementRenderRequestDTO("[task][Task A](<testid>1</testid>)", testResults, null, "en", false, true, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("artemis-task-success");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldShowNotExecutedWhenTestMissing() throws Exception {
        var testResults = List.of(new TestFeedbackInputDTO(1L, "testA", true, null, 1.0));
        var body = new ProblemStatementRenderRequestDTO("[task][Task](<testid>1</testid>,<testid>999</testid>)", testResults, null, "en", false, false, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("artemis-task-not-executed");
        assertThat(result.html()).contains("artemis-icon-no-result");
        assertThat(result.html()).doesNotContain("artemis-icon-fail");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldShowNoResultWhenNoTestResults() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("[task][Sort](<testid>1</testid>)", null, null, "en", false, false, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).doesNotContain("data-feedback");
        assertThat(result.html()).contains("artemis-task-no-result");
        assertThat(result.html()).contains("data-test-status=\"no-result\"");
        assertThat(result.html()).contains("artemis-icon-no-result");
        assertThat(result.html()).contains("No results");
        assertThat(result.html()).doesNotContain("artemis-icon-fail");
        assertThat(result.html()).doesNotContain("artemis-icon-success");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldShowNoTestsWhenTaskHasNoTests() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("[task][Empty]()", null, null, "en", false, false, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("artemis-task-no-tests");
        assertThat(result.html()).contains("data-test-status=\"no-tests\"");
        assertThat(result.html()).contains("No tests");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldShowNoTestsEvenWithTestResults() throws Exception {
        var testResults = List.of(new TestFeedbackInputDTO(1L, "testA", true, null, 1.0));
        var body = new ProblemStatementRenderRequestDTO("[task][Empty]()", testResults, null, "en", false, false, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("artemis-task-no-tests");
        assertThat(result.html()).contains("No tests");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldShowNoResultForNamedTestRefWithoutSubmission() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("[task][Sort](testBubbleSort())", null, null, "en", false, false, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("artemis-task-no-result");
        assertThat(result.html()).contains("data-test-status=\"no-result\"");
        assertThat(result.html()).contains("No results");
        assertThat(result.html()).doesNotContain("artemis-task-no-tests");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldShowNotExecutedForNamedTestRefWithSubmission() throws Exception {
        var testResults = List.of(new TestFeedbackInputDTO(1L, "testA", true, null, 1.0));
        var body = new ProblemStatementRenderRequestDTO("[task][Sort](testBubbleSort())", testResults, null, "en", false, false, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("artemis-task-not-executed");
        assertThat(result.html()).doesNotContain("artemis-task-success");
        assertThat(result.html()).doesNotContain("artemis-icon-fail");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldShowNotExecutedForMixedRefsWithSubmission() throws Exception {
        var testResults = List.of(new TestFeedbackInputDTO(1L, "testA", true, null, 1.0));
        var body = new ProblemStatementRenderRequestDTO("[task][Sort](<testid>1</testid>,testB())", testResults, null, "en", false, false, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("artemis-task-not-executed");
        assertThat(result.html()).doesNotContain("artemis-task-success");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldShowNoTestsForWhitespaceOnlyRefs() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("[task][Sort]( )", null, null, "en", false, false, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("artemis-task-no-tests");
        assertThat(result.html()).contains("No tests");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldShowNoTestsForSeparatorOnlyRefsWithTestResults() throws Exception {
        // A list of separators names no test, so the task must not be reported as passing just because results exist.
        var testResults = List.of(new TestFeedbackInputDTO(1L, "testA", true, null, 1.0));
        var body = new ProblemStatementRenderRequestDTO("[task][Sort](,)", testResults, null, "en", false, false, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("artemis-task-no-tests");
        assertThat(result.html()).contains("data-test-status=\"no-tests\"");
        assertThat(result.html()).doesNotContain("artemis-task-success");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldShowNoTestsForSeparatorAndWhitespaceOnlyRefsWithTestResults() throws Exception {
        var testResults = List.of(new TestFeedbackInputDTO(1L, "testA", true, null, 1.0));
        var body = new ProblemStatementRenderRequestDTO("[task][Sort]( , , )", testResults, null, "en", false, false, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("artemis-task-no-tests");
        assertThat(result.html()).doesNotContain("artemis-task-success");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldLocalizeNoResultInGerman() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("[task][Sort](<testid>1</testid>)", null, null, "de", false, false, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("Keine Ergebnisse");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldEscapeHtmlInFeedbackMessage() throws Exception {
        var testResults = List.of(new TestFeedbackInputDTO(1L, "test", false, "Expected <div>hello</div> but got \"error\"", 0.0));
        var body = new ProblemStatementRenderRequestDTO("[task][T](<testid>1</testid>)", testResults, null, "en", false, true, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("&lt;div&gt;");
    }

    // --- Result summary ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldEmbedResultSummary() throws Exception {
        var testResults = List.of(new TestFeedbackInputDTO(1L, "test", true, null, 1.0));
        var resultSummary = new ResultSummaryInputDTO(92.3, 10.0, 2.0, "deadbeef123", "2025-12-01T10:00:00Z", "AUTOMATIC");
        var body = new ProblemStatementRenderRequestDTO("[task][T](<testid>1</testid>)", testResults, resultSummary, "en", false, true, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("data-result");
        assertThat(result.html()).contains("deadbeef123");
        assertThat(result.html()).contains("92.3");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotEmbedResultWhenNull() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("[task][T](<testid>1</testid>)", null, null, "en", false, false, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).doesNotContain("data-result");
    }

    // --- PlantUML ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldInlineSvg() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("@startuml\n!pragma layout smetana\nclass A\n@enduml", null, null, "en", false, true, null, null);
        expectDiagram(body.markdown(), false);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("<svg", "Rendered diagram");
        // Document contains legitimate <script> tags (interactive JS), so only check SVG doesn't contain scripts
        assertThat(result.html()).doesNotContain("<script>alert");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldResolveTestsColorInPlantUml() throws Exception {
        var testResults = List.of(new TestFeedbackInputDTO(42L, "testSort", true, null, 1.0));
        var body = new ProblemStatementRenderRequestDTO("@startuml\n!pragma layout smetana\nclass A\n<color:testsColor(<testid>42</testid>)>colored</color>\n@enduml", testResults,
                null, "en", false, true, null, null);
        expectDiagram(body.markdown().replace("testsColor(<testid>42</testid>)", "green"), false);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).doesNotContain("testsColor");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldResolveTestsColorByTestName() throws Exception {
        var testResults = List.of(new TestFeedbackInputDTO(1L, "testClass[Vehicle]", true, null, 1.0));
        var body = new ProblemStatementRenderRequestDTO("@startuml\n!pragma layout smetana\nabstract class Vehicle <<abstract>> #text:testsColor(testClass[Vehicle]) {\n}\n@enduml",
                testResults, null, "en", false, true, null, null);
        expectDiagram(body.markdown().replace("testsColor(testClass[Vehicle])", "green"), false);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).doesNotContain("testsColor");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldResolveTestsColorArrowByTestName() throws Exception {
        var testResults = List.of(new TestFeedbackInputDTO(1L, "testClass[Car]", false, null, 0.0));
        var body = new ProblemStatementRenderRequestDTO("@startuml\n!pragma layout smetana\nVehicle <|-- Car #testsColor(testClass[Car])\n@enduml", testResults, null, "en", false,
                true, null, null);
        expectDiagram(body.markdown().replace("testsColor(testClass[Car])", "red"), false);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).doesNotContain("testsColor");
    }

    // --- Locale ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldLocalizeTaskStats() throws Exception {
        var testResults = List.of(new TestFeedbackInputDTO(1L, "test", true, null, 1.0));
        var body = new ProblemStatementRenderRequestDTO("[task][T](<testid>1</testid>)", testResults, null, "de", false, true, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("von");
    }

    // --- Dark mode ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldRenderPlantUmlWithDarkTheme() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("@startuml\n!pragma layout smetana\nclass A\n@enduml", null, null, "en", true, true, null, null);
        expectDiagram(body.markdown(), true);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("<svg", "Rendered diagram");
        assertThat(result.html()).doesNotContain("#FFFFFF");
    }

    // --- KaTeX / LaTeX ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldRenderInlineAndDisplayMathFormulas() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("Inline $E = mc^2$ and display:\n$$\\int_0^1 x\\,dx$$", null, null, "en", false, true, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("class=\"katex-formula\"");
        assertThat(result.html()).contains("data-formula=\"E = mc^2\"");
        assertThat(result.html()).contains("data-display-mode=\"false\"");
        assertThat(result.html()).contains("data-display-mode=\"true\"");
        assertThat(result.html()).contains("/assets/katex/katex.min.css");
        assertThat(result.html()).contains("/assets/katex/katex.min.js");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldRenderPathologicalMarkdownQuickly() throws Exception {
        // The markdown patterns used to backtrack quadratically on a long single line: 100 KB took between eight and
        // twenty-eight seconds depending on how many dollar signs it held, and an unclosed $$ raised a StackOverflowError.
        // The request size limit is 100 KB, so these are the worst inputs the endpoint accepts.
        // Each of these hit a different part: the first four the inline-formula check, the fifth the display-math body, the
        // two alternating ones the display-math body again (one dollar sign per repetition used to recurse) together with
        // the placeholder substitution, which cost a pass over the document per formula, and the last two the task syntax,
        // whose list previously recursed once per comma and once per parenthesis pair.
        String[] pathological = { "a".repeat(90_000), "a".repeat(90_000) + "$$", "a".repeat(45_000) + "$$" + "b".repeat(45_000), "$".repeat(90_000), "$$" + "a".repeat(90_000),
                "$$" + "a$".repeat(30_000), "$$" + "a$".repeat(30_000) + "$$", "[task][n](" + "a,".repeat(20_000), "[task][n](" + "a(),".repeat(20_000) };

        // Measured as CPU time of this thread, not wall time. MockMvc runs the request synchronously on the calling
        // thread and this endpoint dispatches nothing asynchronously, so the render's cost is this thread's cost. The
        // regression being guarded - quadratic backtracking that cost between eight and twenty-eight seconds - is
        // entirely CPU, so CPU time catches it just as well while being immune to a contended runner. Wall time was
        // not: one run measured 3546 ms against the 2000 ms budget on a runner that was demonstrably starved, with
        // the render itself no slower than usual. If this endpoint ever renders off-thread, this measurement has to
        // change with it.
        ThreadMXBean threadCpu = ManagementFactory.getThreadMXBean();
        assertThat(threadCpu.isCurrentThreadCpuTimeSupported()).as("this JVM must expose per-thread CPU time for this test to mean anything").isTrue();
        // Supported is not the same as switched on. While it is off getCurrentThreadCpuTime returns -1, so both samples
        // below would read -1, their difference would be 0, and the budget would pass without measuring anything.
        assertThat(threadCpu.isThreadCpuTimeEnabled()).as("per-thread CPU time must be enabled, or the measurement below reads -1 and always passes").isTrue();

        for (String markdown : pathological) {
            var body = new ProblemStatementRenderRequestDTO(markdown, null, null, "en", false, false, false, null);
            long startedAt = threadCpu.getCurrentThreadCpuTime();
            request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);
            long elapsedMillis = (threadCpu.getCurrentThreadCpuTime() - startedAt) / 1_000_000;

            // The limit sits between the two: an order of magnitude below the regression it has to catch, and an order of
            // magnitude above the slowest of these inputs today (about 170 ms for the alternating dollars, under 10 ms for
            // every other one), so a slow CI machine does not turn it red.
            assertThat(elapsedMillis).as("rendering pathological markdown must not cost seconds of CPU").isLessThan(2_000);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldRenderADisplayFormulaThatEscapesManyDollarSigns() throws Exception {
        // A legitimate formula, not crafted input: the body escapes a dollar sign per term. The display-math pattern
        // recursed once per escaped dollar, so a few thousand of them ended the request with a StackOverflowError rather
        // than a rendered formula.
        String formula = "a$".repeat(5_000) + "b";
        var body = new ProblemStatementRenderRequestDTO("$$" + formula + "$$", null, null, "en", false, false, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("data-display-mode=\"true\"");
        assertThat(result.html()).contains(formula);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldLeaveTheFormulaPlaceholderEmptyWithJavaScript() throws Exception {
        // With KaTeX in the document it overwrites the element as soon as it runs, so putting the source inside would only
        // show raw LaTeX until then. The source is the fallback for a document without script, not an addition to both.
        var body = new ProblemStatementRenderRequestDTO("Area is $$\\int_0^1 x\\,dx$$ today", null, null, "en", false, true, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("data-formula=\"\\int_0^1 x\\,dx\"");
        assertThat(result.html()).contains("></span>");
        assertThat(result.html()).doesNotContain("\\,dx</span>");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotShipKatexWhenTheCallerAsksForNoJavaScript() throws Exception {
        // KaTeX is JavaScript, so includeJs=false has to exclude it too. Before, the scripts were emitted whenever the
        // statement contained math, whatever the caller asked for.
        var body = new ProblemStatementRenderRequestDTO("Display:\n$$\\int_0^1 x\\,dx$$", null, null, "en", false, false, true, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).doesNotContain("<script");
        assertThat(result.html()).doesNotContain("katex.min.js");
        // The stylesheet is a separate switch and stays, so the formula is still styled if the caller wants CSS.
        assertThat(result.html()).contains("/assets/katex/katex.min.css");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldKeepTheFormulaSourceVisibleWithoutJavaScript() throws Exception {
        // Without a script nothing replaces the placeholder, so its own text is all the reader gets. An empty span showed
        // nothing at all; the source is at least readable.
        var body = new ProblemStatementRenderRequestDTO("Area is $$\\int_0^1 x\\,dx$$ today", null, null, "en", false, false, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("class=\"katex-formula\"");
        assertThat(result.html()).doesNotContain("></span>");
        assertThat(result.html()).contains("\\int_0^1 x\\,dx</span>");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotIncludeKatexResourcesWhenNoFormulas() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("# No math here", null, null, "en", false, true, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        // Unrelated mentions of the word "katex" in source comments are fine; only the stylesheet/script
        // loads are what this test is about.
        assertThat(result.html()).doesNotContain("katex.min.css").doesNotContain("katex.min.js").doesNotContain("katex-formula");
    }

    @Test
    void shouldServeKatexResourcesAnonymously() throws Exception {
        // The rendered document is loaded in a WebView that does not authenticate for the asset requests, so this path has
        // to stay outside the security rules.
        //
        // Only that is asserted here, not that the file exists: KaTeX now comes from the client's own copy, which the
        // Angular build copies out of node_modules, and server tests run with the client build skipped. So 404 ("not built
        // in this run") is an acceptable outcome while 401 or 403 ("behind authentication") is not.
        int status = request.performMvcRequest(get("/assets/katex/katex.min.css")).andReturn().getResponse().getStatus();

        assertThat(status).as("the KaTeX assets must not be behind authentication").isIn(HttpStatus.OK.value(), HttpStatus.NOT_FOUND.value());
    }

    // --- Interactive toggle ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldExcludeScriptWhenNotInteractive() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("# Hello", null, null, "en", false, false, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.interactiveScript()).isNull();
        assertThat(result.html()).contains("<h1>Hello</h1>");
    }

    // --- Duplicate test ID rejection ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldRejectDuplicateTestIdsWithProblemDetail() throws Exception {
        var testResults = List.of(new TestFeedbackInputDTO(1L, "testA", true, null, 1.0), new TestFeedbackInputDTO(1L, "testB", false, null, 0.0));
        var body = new ProblemStatementRenderRequestDTO("[task][T](<testid>1</testid>)", testResults, null, "en", false, true, null, null);

        // Body is not asserted because the shared test helper returns null for non-2xx responses.
        // The behavior under test here is that the status is 422 (i.e. validation-stage errors map to
        // Unprocessable Content rather than Bad Request), which MockMvc enforces via the expected status.
        request.queryWithResponseBody(RENDER_URL, body, String.class, HttpStatus.UNPROCESSABLE_CONTENT);
    }

    // --- PlantUML diagram limit ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldLimitPlantUmlDiagrams() throws Exception {
        StringBuilder markdown = new StringBuilder();
        for (int i = 0; i < 11; i++) {
            String source = "@startuml\n!pragma layout smetana\nclass C" + i + "\n@enduml";
            markdown.append(source).append("\n\n");
            if (i < 10) {
                expectDiagram(source, false);
            }
        }
        var body = new ProblemStatementRenderRequestDTO(markdown.toString(), null, null, "en", false, true, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("Diagram limit exceeded");
    }

    // --- Code block masking ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotProcessTaskInsideCodeBlock() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("```\n[task][Sneaky](<testid>1</testid>)\n```", null, null, "en", false, true, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        // Check that "Sneaky" was not processed as a task — it should appear as code, not as a task span
        assertThat(result.html()).doesNotContain("data-task-name=\"Sneaky\"");
        assertThat(result.html()).contains("<code>");
    }

    // --- CSS toggle ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldExcludeCssWhenFlagIsFalse() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("# Hello", null, null, "en", false, true, false, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).doesNotContain("<style>");
        assertThat(result.html()).doesNotContain("<link rel=\"stylesheet\"");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldDefaultIncludeFlagsToTrueWhenOmittedInJson() throws Exception {
        // Deliberately omit includeJs and includeCss so Jackson deserializes them as null.
        String rawBody = "{\"markdown\":\"# Hello\",\"locale\":\"en\",\"darkMode\":false}";

        var mvcResult = request.performMvcRequest(MockMvcRequestBuilders.request(HttpMethod.QUERY, new URI(RENDER_URL)).contentType(MediaType.APPLICATION_JSON).content(rawBody))
                .andExpect(status().isOk()).andReturn();
        var result = objectMapper.readValue(mvcResult.getResponse().getContentAsString(), RenderedProblemStatementDTO.class);

        assertThat(result.interactiveScript()).isNotNull();
        assertThat(result.html()).contains("<style>");
    }

    // --- Authentication ---

    @Test
    void shouldRejectUnauthenticated() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("# Hello", null, null, "en", false, true, null, null);
        request.queryWithResponseBody(RENDER_URL, body, String.class, HttpStatus.UNAUTHORIZED);
    }

    // --- Markdown validation ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldRejectNullByteInMarkdown() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("hello\u0000world", null, null, "en", false, true, null, null);
        request.queryWithResponseBody(RENDER_URL, body, String.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldAcceptMarkdownAtSizeLimit() throws Exception {
        String markdown = "a".repeat(100_000);
        var body = new ProblemStatementRenderRequestDTO(markdown, null, null, "en", false, false, null, null);
        request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldRejectMarkdownOverSizeLimit() throws Exception {
        String markdown = "a".repeat(100_001);
        var body = new ProblemStatementRenderRequestDTO(markdown, null, null, "en", false, false, null, null);
        request.queryWithResponseBody(RENDER_URL, body, String.class, HttpStatus.BAD_REQUEST);
    }

    // --- testid preservation inside code blocks ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldPreserveTestidInsideCodeBlock() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("`<testid>42</testid>`", null, null, "en", false, false, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("<code>").contains("&lt;testid&gt;42&lt;/testid&gt;");
    }

    // --- Dark mode container marker ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldAddDarkModeClassOnContainer() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("# Hi", null, null, "en", true, false, null, null);
        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);
        assertThat(result.html()).contains("artemis-problem-statement--dark");
    }

    // --- Body layout symmetry between light and dark ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldRenderSymmetricBodyLayoutAcrossLightAndDarkMode() throws Exception {
        var lightReq = new ProblemStatementRenderRequestDTO("# Hi", null, null, "en", false, true, null, null);
        var darkReq = new ProblemStatementRenderRequestDTO("# Hi", null, null, "en", true, true, null, null);

        RenderedProblemStatementDTO lightResult = request.queryWithResponseBody(RENDER_URL, lightReq, RenderedProblemStatementDTO.class, HttpStatus.OK);
        RenderedProblemStatementDTO darkResult = request.queryWithResponseBody(RENDER_URL, darkReq, RenderedProblemStatementDTO.class, HttpStatus.OK);

        // Both modes emit the shared base class; only dark adds the --dark modifier.
        assertThat(lightResult.html()).contains("<body class=\"artemis-ssr-body\">").doesNotContain("artemis-ssr-body--dark");
        assertThat(darkResult.html()).contains("<body class=\"artemis-ssr-body artemis-ssr-body--dark\">");

        // The shared layout rule lives in embedded.css and fires in both modes. This locks the
        // invariant "light and dark differ in colors only, never in body layout".
        assertThat(lightResult.html()).contains("body.artemis-ssr-body {").contains("padding: var(--artemis-ssr-body-padding, 16px);");
        assertThat(darkResult.html()).contains("body.artemis-ssr-body {").contains("padding: var(--artemis-ssr-body-padding, 16px);");

        // Dark-mode CSS keeps a body rule for the backdrop color, but the old layout properties
        // have moved to the base rule in embedded.css.
        assertThat(darkResult.html()).contains("body.artemis-ssr-body--dark {").contains("background: var(--body-bg, #1e1e1e);");
    }

    // --- Interactive script shape ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldEmitInteractiveScriptWithExpectedStructure() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("# Hello", null, null, "en", false, true, null, null);
        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);
        // Verify the rewritten interactive.js is what actually shipped. These identifiers are the
        // contract between the server (class names, ids) and the rewrite — a regression in the JS
        // that renames any of them will surface here.
        assertThat(result.interactiveScript()).isNotNull().contains("artemis-feedback-modal").contains("artemis-modal").contains("artemis-modal-backdrop").contains("aria-modal")
                .contains("artemis-problem-statement--dark").contains("WeakMap").doesNotContain("setStyles").doesNotContain("isDarkBackground");
    }

    // --- Renderer version stability ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldReturnStableRendererVersion() throws Exception {
        var body1 = new ProblemStatementRenderRequestDTO("# First", null, null, "en", false, true, null, null);
        var body2 = new ProblemStatementRenderRequestDTO("# Second", null, null, "en", false, true, null, null);

        RenderedProblemStatementDTO result1 = request.queryWithResponseBody(RENDER_URL, body1, RenderedProblemStatementDTO.class, HttpStatus.OK);
        RenderedProblemStatementDTO result2 = request.queryWithResponseBody(RENDER_URL, body2, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result1.rendererVersion()).isEqualTo("1.0.0");
        assertThat(result2.rendererVersion()).isEqualTo(result1.rendererVersion());
    }

    // --- Image inlining ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldLeaveAbsoluteUrlsWhenNotInlining() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("![img](/api/core/files/markdown/test.png)", null, null, "en", false, false, null, false);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("/api/core/files/markdown/test.png");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldDefaultToNotInlining() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("![img](/api/core/files/markdown/test.png)", null, null, "en", false, false, null, null);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("/api/core/files/markdown/test.png");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldProduceDifferentHashesForDifferentInliningSetting() throws Exception {
        var inlineBody = new ProblemStatementRenderRequestDTO("# Hello", null, null, "en", false, false, null, true);
        var urlBody = new ProblemStatementRenderRequestDTO("# Hello", null, null, "en", false, false, null, false);

        RenderedProblemStatementDTO inlineResult = request.queryWithResponseBody(RENDER_URL, inlineBody, RenderedProblemStatementDTO.class, HttpStatus.OK);
        RenderedProblemStatementDTO urlResult = request.queryWithResponseBody(RENDER_URL, urlBody, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(inlineResult.contentHash()).isNotEqualTo(urlResult.contentHash());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldLeaveOriginalUrlForUnresolvableImage() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("![img](/api/core/files/markdown/nonexistent.png)", null, null, "en", false, false, null, false);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("/api/core/files/markdown/nonexistent.png");
    }

    // --- Image inlining (inlineImages=true) ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldInlineMarkdownImageAsBase64DataUri() throws Exception {
        byte[] pngBytes = createMinimalPng();
        Path markdownDir = FilePathConverter.getMarkdownFilePath();
        Files.createDirectories(markdownDir);
        FileUtils.writeByteArrayToFile(markdownDir.resolve(FIXTURE_IMAGE_NAME).toFile(), pngBytes);

        var body = new ProblemStatementRenderRequestDTO("![img](/api/core/files/markdown/" + FIXTURE_IMAGE_NAME + ")", null, null, "en", false, false, null, true);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).contains("data:image/png;base64,");
        assertThat(result.html()).doesNotContain("/api/core/files/markdown/" + FIXTURE_IMAGE_NAME);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotInlineImageWithPathTraversal() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("![img](/api/core/files/markdown/..%2Fpasswd.png)", null, null, "en", false, false, null, true);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).doesNotContain("data:image/png;base64,");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotInlineNonAllowedExtension() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("![doc](/api/core/files/markdown/readme.txt)", null, null, "en", false, false, null, true);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).doesNotContain("data:image/png;base64,");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotInlineNonexistentImage() throws Exception {
        var body = new ProblemStatementRenderRequestDTO("![img](/api/core/files/markdown/doesnotexist.png)", null, null, "en", false, false, null, true);

        RenderedProblemStatementDTO result = request.queryWithResponseBody(RENDER_URL, body, RenderedProblemStatementDTO.class, HttpStatus.OK);

        assertThat(result.html()).doesNotContain("data:image/png;base64,");
    }

    private static byte[] createMinimalPng() {
        return new byte[] { (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, // PNG signature
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52, // IHDR chunk
                0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, // 1x1 pixel
                0x08, 0x02, 0x00, 0x00, 0x00, (byte) 0x90, 0x77, 0x53, // 8-bit RGB
                (byte) 0xDE, 0x00, 0x00, 0x00, 0x0C, 0x49, 0x44, 0x41, // IDAT chunk
                0x54, 0x08, (byte) 0xD7, 0x63, (byte) 0xF8, (byte) 0xCF, (byte) 0xC0, 0x00, 0x00, 0x00, 0x02, 0x00, 0x01, (byte) 0xE2, 0x21, (byte) 0xBC, 0x33, // CRC
                0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, // IEND chunk
                (byte) 0xAE, 0x42, 0x60, (byte) 0x82 };
    }
}
