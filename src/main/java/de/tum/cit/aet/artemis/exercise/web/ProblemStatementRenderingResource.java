package de.tum.cit.aet.artemis.exercise.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;

import jakarta.validation.Valid;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.security.RateLimitType;
import de.tum.cit.aet.artemis.core.security.allowedTools.AllowedTools;
import de.tum.cit.aet.artemis.core.security.allowedTools.ToolTokenType;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.LimitRequestsPerMinute;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastStudentInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exercise.dto.ProblemStatementRenderRequestDTO;
import de.tum.cit.aet.artemis.exercise.dto.RenderedProblemStatementDTO;
import de.tum.cit.aet.artemis.exercise.dto.ResultSummaryInputDTO;
import de.tum.cit.aet.artemis.exercise.dto.TestFeedbackInputDTO;
import de.tum.cit.aet.artemis.exercise.service.CourseProblemStatementService;
import de.tum.cit.aet.artemis.exercise.service.ProblemStatementRenderingService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseTaskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.EXERCISE_DETAILS)
@RestController
@RequestMapping("api/exercise/")
public class ProblemStatementRenderingResource {

    private final ProblemStatementRenderingService renderingService;

    private final CourseProblemStatementService courseStatementService;

    private final ProgrammingExerciseTaskService taskService;

    public ProblemStatementRenderingResource(ProblemStatementRenderingService renderingService, CourseProblemStatementService courseStatementService,
            ProgrammingExerciseTaskService taskService) {
        this.renderingService = renderingService;
        this.courseStatementService = courseStatementService;
        this.taskService = taskService;
    }

    /**
     * Read a saved course statement. An exam statement must come from the authorized exam delivery path.
     *
     * @param exerciseId      course exercise to render
     * @param participationId optional participation whose visible tests should color tasks and diagrams
     * @param locale          language tag for labels
     * @param darkMode        whether to use the dark theme
     * @param includeCss      include the standalone stylesheet for embedded readers
     * @return the statement with no executable scripts or shared HTTP cache entry
     */
    @Operation(summary = "Render the saved problem statement of a course exercise", description = "The HTML has no scripts, and the answer must not be cached.")
    @ApiResponse(responseCode = "200", description = "The rendered problem statement")
    @ApiResponse(responseCode = "400", description = "A parameter is malformed.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller may not see the exercise or the participation yet, the exercise belongs to an exam, or the participation belongs to another exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The exercise or the participation does not exist.", content = @Content)
    @ApiResponse(responseCode = "429", description = "The caller sent too many requests. The Retry-After header names the seconds to wait.", content = @Content)
    @GetMapping("exercises/{exerciseId}/problem-statement")
    @EnforceAtLeastStudentInExercise
    @AllowedTools(ToolTokenType.SCORPIO)
    @LimitRequestsPerMinute(type = RateLimitType.PROBLEM_STATEMENT_RENDERING, perUser = true)
    public ResponseEntity<RenderedProblemStatementDTO> getProblemStatement(@PathVariable Long exerciseId, @RequestParam(required = false) Long participationId,
            @RequestParam(defaultValue = "en") String locale, @RequestParam(defaultValue = "false") boolean darkMode, @RequestParam(defaultValue = "true") boolean includeCss) {
        var result = courseStatementService.render(exerciseId, participationId, Locale.forLanguageTag(locale), darkMode, includeCss);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    /**
     * Resolve named tests in an unsaved instructor draft without updating the exercise.
     *
     * @param exerciseId    exercise providing the active test definitions
     * @param renderRequest draft and preview options
     * @return the rendered preview
     */
    @Operation(summary = "Render a draft of a problem statement for an exercise", description = "Tests that the draft names are looked up in the exercise. Nothing is saved.")
    @ApiResponse(responseCode = "200", description = "The rendered draft", headers = {
            @Header(name = "ETag", description = "The content hash in quotation marks. Left out if a formula could not be rendered for the moment.", schema = @Schema(type = "string")) }, content = @Content(schema = @Schema(implementation = RenderedProblemStatementDTO.class)))
    @ApiResponse(responseCode = "400", description = "The request is invalid, for example because the text is too long.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least a tutor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "422", description = "A test ID appears more than once in the test results.", content = @Content)
    @ApiResponse(responseCode = "429", description = "The caller sent too many requests. The Retry-After header names the seconds to wait.", content = @Content)
    @PostMapping("exercises/{exerciseId}/problem-statement/preview")
    @EnforceAtLeastTutorInExercise
    @LimitRequestsPerMinute(type = RateLimitType.PROBLEM_STATEMENT_RENDERING, perUser = true)
    public ResponseEntity<?> previewProblemStatement(@PathVariable Long exerciseId, @Valid @RequestBody ProblemStatementRenderRequestDTO renderRequest) {
        return render(renderRequest, taskService.previewTestReferences(exerciseId));
    }

    /**
     * POST problem-statement/render : Stateless rendering of a problem statement.
     * <p>
     * The client sends markdown + optional test data, the server returns a self-contained HTML document.
     * The {@code inlineImages} field controls how embedded images are delivered:
     * if {@code true}, images are embedded as Base64 data URIs (self-contained, no auth needed);
     * if {@code false} or omitted (default), images stay as absolute URLs requiring authentication.
     *
     * @param renderRequest the render request containing markdown, test results, and configuration
     * @return the rendered problem statement DTO
     */
    @Operation(summary = "Render a problem statement", description = "Renders the text of the request without an exercise.")
    @ApiResponse(responseCode = "200", description = "The rendered problem statement", headers = {
            @Header(name = "ETag", description = "The content hash in quotation marks. Left out if a formula could not be rendered for the moment.", schema = @Schema(type = "string")) }, content = @Content(schema = @Schema(implementation = RenderedProblemStatementDTO.class)))
    @ApiResponse(responseCode = "400", description = "The request is invalid, for example because the text is too long.", content = @Content)
    @ApiResponse(responseCode = "422", description = "A test ID appears more than once in the test results.", content = @Content)
    @ApiResponse(responseCode = "429", description = "The caller sent too many requests. The Retry-After header names the seconds to wait.", content = @Content)
    @UsageInteraction(FeatureInteraction.VIEW)
    @PostMapping(value = "problem-statement/render", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    @LimitRequestsPerMinute(type = RateLimitType.PROBLEM_STATEMENT_RENDERING, perUser = true)
    public ResponseEntity<?> renderProblemStatement(@Valid @RequestBody ProblemStatementRenderRequestDTO renderRequest) {

        return render(renderRequest, UnaryOperator.identity());
    }

    private ResponseEntity<?> render(ProblemStatementRenderRequestDTO renderRequest, UnaryOperator<String> resolveReferences) {

        Map<Long, TestFeedbackInputDTO> testResults = null;
        if (renderRequest.testResults() != null && !renderRequest.testResults().isEmpty()) {
            testResults = new HashMap<>();
            for (TestFeedbackInputDTO input : renderRequest.testResults()) {
                if (testResults.containsKey(input.testId())) {
                    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT,
                            "Duplicate test id " + input.testId() + " in testResults. Each test id must appear at most once.");
                    problem.setTitle("Duplicate test id");
                    return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(problem);
                }
                testResults.put(input.testId(), input);
            }
        }

        ResultSummaryInputDTO resultSummary = renderRequest.resultSummary();

        String lang = renderRequest.locale() != null ? renderRequest.locale() : "en";
        Locale locale = Locale.forLanguageTag(lang);

        RenderedProblemStatementDTO result = renderingService.render(renderRequest.markdown(), testResults, resultSummary, locale, renderRequest.darkMode(),
                renderRequest.shouldIncludeJs(), renderRequest.shouldIncludeCss(), renderRequest.shouldInlineImages(), renderRequest.mathMode(), resolveReferences);

        if (result.mathDiagnostics() != null && result.mathDiagnostics().stream().anyMatch(issue -> "UNAVAILABLE".equals(issue.code()))) {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
        }

        return ResponseEntity.ok().eTag("\"" + result.contentHash() + "\"").body(result);
    }
}
