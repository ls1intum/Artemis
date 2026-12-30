package de.tum.cit.aet.artemis.atlas.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.atlas.config.AtlasLLMEnabled;
import de.tum.cit.aet.artemis.atlas.config.AtlasOrchestratorProperties;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyOrchestrationResultDTO;
import de.tum.cit.aet.artemis.atlas.dto.OrchestratorDefaultsDTO;
import de.tum.cit.aet.artemis.atlas.service.CompetencyOrchestrationService;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInLectureUnit.EnforceAtLeastInstructorInLectureUnit;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggle;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for the autonomous competency management orchestrator.
 * <p>
 * Availability is gated by the Atlas module ({@link AtlasEnabled}) plus the runtime
 * {@link Feature#AtlasAgent} feature toggle — the same toggle that controls the Atlas Companion
 * chat agent. No separate orchestrator toggle exists.
 */
@Conditional(AtlasLLMEnabled.class)
@Lazy
@FeatureUsage(UserFeature.COMPETENCY_ORCHESTRATION)
@RestController
@RequestMapping("api/atlas/orchestrator/")
public class CompetencyOrchestrationResource {

    private static final Logger log = LoggerFactory.getLogger(CompetencyOrchestrationResource.class);

    private final CompetencyOrchestrationService competencyOrchestrationService;

    private final AtlasOrchestratorProperties orchestratorProperties;

    public CompetencyOrchestrationResource(CompetencyOrchestrationService competencyOrchestrationService, AtlasOrchestratorProperties orchestratorProperties) {
        this.competencyOrchestrationService = competencyOrchestrationService;
        this.orchestratorProperties = orchestratorProperties;
    }

    /**
     * {@code GET defaults} : the global default debounce window and daily run cap that a course's
     * per-course overrides fall back to when left empty. Surfaced to the course-settings form so it
     * can show the instructor what "use default" actually resolves to, rather than a blank value.
     *
     * @return {@code 200 OK} with the {@link OrchestratorDefaultsDTO}
     */
    @GetMapping("defaults")
    @Operation(summary = "Get the default limits of automatic runs", description = "A course uses them where its settings set no value of their own.")
    @ApiResponse(responseCode = "200", description = "The default limits")
    @ApiResponse(responseCode = "403", description = "The AtlasAgent feature toggle is disabled.", content = @Content)
    @EnforceAtLeastStudent
    @FeatureToggle(Feature.AtlasAgent)
    public ResponseEntity<OrchestratorDefaultsDTO> getDefaults() {
        return ResponseEntity.ok(new OrchestratorDefaultsDTO(orchestratorProperties.debounceWindowSeconds(), orchestratorProperties.maxDailyOrchestrations()));
    }

    @PostMapping("exercises/{exerciseId}/run")
    @Operation(summary = "Adapt the competencies of a course to an exercise", description = "Also processes the changed exercises and lecture units that wait for the next automatic run.")
    @ApiResponse(responseCode = "200", description = "The run finished, or there was nothing to do.")
    @ApiResponse(responseCode = "207", description = "The run failed after it had changed competencies. appliedActions lists the changes.")
    @ApiResponse(responseCode = "403", description = "The caller is not at least an instructor in the course of the exercise, or the AtlasAgent feature toggle is disabled.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The exercise does not exist.", content = @Content)
    @ApiResponse(responseCode = "409", description = "Another run is in progress for the course.")
    @ApiResponse(responseCode = "422", description = "The exercise is an exam exercise, or the run stopped before it was complete.")
    @ApiResponse(responseCode = "500", description = "The run failed on the server.")
    @ApiResponse(responseCode = "502", description = "The call to the language model failed.")
    @EnforceAtLeastInstructorInExercise
    @FeatureToggle(Feature.AtlasAgent)
    public ResponseEntity<CompetencyOrchestrationResultDTO> runForExercise(@PathVariable Long exerciseId) {
        log.info("REST request to run Atlas orchestrator for exercise: {}", exerciseId);
        CompetencyOrchestrationResultDTO result = competencyOrchestrationService.runWithQueuedFlush(exerciseId);
        return ResponseEntity.status(httpStatusFor(result)).body(result);
    }

    @PostMapping("lecture-units/{lectureUnitId}/run")
    @Operation(summary = "Adapt the competencies of a course to a lecture unit", description = "Also processes the changed exercises and lecture units that wait for the next automatic run.")
    @ApiResponse(responseCode = "200", description = "The run finished, or there was nothing to do.")
    @ApiResponse(responseCode = "207", description = "The run failed after it had changed competencies. appliedActions lists the changes.")
    @ApiResponse(responseCode = "403", description = "The caller is not at least an instructor in the course of the lecture unit, or the AtlasAgent feature toggle is disabled.", content = @Content)
    @ApiResponse(responseCode = "409", description = "Another run is in progress for the course.")
    @ApiResponse(responseCode = "422", description = "The lecture unit does not exist or cannot be used, or the run stopped before it was complete.")
    @ApiResponse(responseCode = "500", description = "The run failed on the server.")
    @ApiResponse(responseCode = "502", description = "The call to the language model failed.")
    @EnforceAtLeastInstructorInLectureUnit
    @FeatureToggle(Feature.AtlasAgent)
    public ResponseEntity<CompetencyOrchestrationResultDTO> runForLectureUnit(@PathVariable Long lectureUnitId) {
        log.info("REST request to run Atlas orchestrator for lecture unit: {}", lectureUnitId);
        CompetencyOrchestrationResultDTO result = competencyOrchestrationService.runLectureUnitWithQueuedFlush(lectureUnitId);
        return ResponseEntity.status(httpStatusFor(result)).body(result);
    }

    /** Maps orchestration outcomes to HTTP statuses so the web client does not need to parse the response body for error handling. */
    private static HttpStatus httpStatusFor(CompetencyOrchestrationResultDTO result) {
        return switch (result.status()) {
            case SUCCESS, NO_OP -> HttpStatus.OK;
            case PARTIAL -> HttpStatus.MULTI_STATUS;
            case IN_PROGRESS -> HttpStatus.CONFLICT;
            case FAILED -> switch (result.failureReason()) {
                case TOOL_CALL_LIMIT_EXCEEDED, INCOMPLETE_ORCHESTRATION -> HttpStatus.UNPROCESSABLE_CONTENT;
                case LLM_ERROR -> HttpStatus.BAD_GATEWAY;
                case INTERNAL_ERROR -> HttpStatus.INTERNAL_SERVER_ERROR;
                case UNSUPPORTED_EXERCISE, UNSUPPORTED_LEARNING_OBJECT -> HttpStatus.UNPROCESSABLE_CONTENT;
            };
        };
    }
}
