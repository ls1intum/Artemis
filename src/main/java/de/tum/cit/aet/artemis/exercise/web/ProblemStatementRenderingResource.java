package de.tum.cit.aet.artemis.exercise.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;

import jakarta.validation.Valid;

import org.jspecify.annotations.Nullable;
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

import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.security.RateLimitType;
import de.tum.cit.aet.artemis.core.security.allowedTools.AllowedTools;
import de.tum.cit.aet.artemis.core.security.allowedTools.ToolTokenType;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.LimitRequestsPerMinute;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastStudentInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exercise.domain.MathMode;
import de.tum.cit.aet.artemis.exercise.dto.ProblemStatementRenderRequestDTO;
import de.tum.cit.aet.artemis.exercise.dto.RenderedProblemStatementDTO;
import de.tum.cit.aet.artemis.exercise.dto.ResultSummaryInputDTO;
import de.tum.cit.aet.artemis.exercise.dto.TestFeedbackInputDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.service.ParticipationAuthorizationCheckService;
import de.tum.cit.aet.artemis.exercise.service.ProblemStatementRenderingService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseTaskService;

@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.EXERCISE_DETAILS)
@RestController
@RequestMapping("api/exercise/")
public class ProblemStatementRenderingResource {

    private final ProblemStatementRenderingService renderingService;

    private final ExerciseRepository exerciseRepository;

    private final AuthorizationCheckService authorization;

    private final ParticipationRepository participationRepository;

    private final ParticipationAuthorizationCheckService participationAuthorization;

    private final ResultRepository resultRepository;

    private final ResultService resultService;

    private final ProgrammingExerciseTaskService taskService;

    public ProblemStatementRenderingResource(ProblemStatementRenderingService renderingService, ExerciseRepository exerciseRepository, AuthorizationCheckService authorization,
            ParticipationRepository participationRepository, ParticipationAuthorizationCheckService participationAuthorization, ResultRepository resultRepository,
            ResultService resultService, ProgrammingExerciseTaskService taskService) {
        this.renderingService = renderingService;
        this.exerciseRepository = exerciseRepository;
        this.authorization = authorization;
        this.participationRepository = participationRepository;
        this.participationAuthorization = participationAuthorization;
        this.resultRepository = resultRepository;
        this.resultService = resultService;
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
    @GetMapping("exercises/{exerciseId}/problem-statement")
    @EnforceAtLeastStudentInExercise
    @AllowedTools(ToolTokenType.SCORPIO)
    @LimitRequestsPerMinute(type = RateLimitType.PROBLEM_STATEMENT_RENDERING)
    public ResponseEntity<RenderedProblemStatementDTO> getProblemStatement(@PathVariable Long exerciseId, @RequestParam(required = false) Long participationId,
            @RequestParam(defaultValue = "en") String locale, @RequestParam(defaultValue = "false") boolean darkMode, @RequestParam(defaultValue = "true") boolean includeCss) {
        var exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        if (!authorization.isAllowedToSeeCourseExercise(exercise, null)) {
            throw new AccessForbiddenException();
        }
        var tests = participationId == null ? null : visibleTests(exerciseId, participationId);
        var result = renderingService.render(exercise.getProblemStatement(), tests, null, Locale.forLanguageTag(locale), darkMode, false, includeCss, false, MathMode.SERVER_SVG);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    private @Nullable Map<Long, TestFeedbackInputDTO> visibleTests(Long exerciseId, Long participationId) {
        var participation = participationRepository.findByIdElseThrow(participationId);
        if (participation.getExercise() == null || !exerciseId.equals(participation.getExercise().getId())) {
            throw new AccessForbiddenException();
        }
        participationAuthorization.checkCanAccessParticipationElseThrow(participation);
        var result = resultRepository.findLatestVisibleResultWithFeedbacksForParticipation(participationId, false, ZonedDateTime.now());
        if (result.isEmpty()) {
            return null;
        }
        resultService.attachAutomaticFeedbackAndFilterSensitiveInformation(participation, List.of(result.get()));
        Map<Long, TestFeedbackInputDTO> tests = new HashMap<>();
        for (var feedback : result.get().getFeedbacks()) {
            var test = feedback.getTestCase();
            if (test != null && test.getId() != null && feedback.isPositive() != null) {
                tests.putIfAbsent(test.getId(), new TestFeedbackInputDTO(test.getId(), "", feedback.isPositive(), null, null));
            }
        }
        return tests.isEmpty() ? null : tests;
    }

    /**
     * Resolve named tests in an unsaved instructor draft without updating the exercise.
     *
     * @param exerciseId    exercise providing the active test definitions
     * @param renderRequest draft and preview options
     * @return the rendered preview
     */
    @PostMapping("exercises/{exerciseId}/problem-statement/preview")
    @EnforceAtLeastTutorInExercise
    @LimitRequestsPerMinute(type = RateLimitType.PROBLEM_STATEMENT_RENDERING)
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
    @UsageInteraction(FeatureInteraction.VIEW)
    @PostMapping(value = "problem-statement/render", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    @LimitRequestsPerMinute(type = RateLimitType.PROBLEM_STATEMENT_RENDERING)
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
