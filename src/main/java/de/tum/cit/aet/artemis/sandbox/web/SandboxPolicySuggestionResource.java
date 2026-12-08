package de.tum.cit.aet.artemis.sandbox.web;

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

import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.sandbox.config.SandboxEnabled;
import de.tum.cit.aet.artemis.sandbox.config.SandboxPolicySuggestionEnabled;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO;
import de.tum.cit.aet.artemis.sandbox.service.SandboxPolicySuggestionService;

/**
 * REST controller for the policy suggestion of the sandbox: a language model says which resource accesses the tests of a Java programming exercise need, and
 * Artemis builds the change of the security policies from it. Only instructors of the exercise's course start and read a suggestion, because it holds what
 * the solution does. A suggestion saves nothing; its change is saved through the policy editor's endpoints.
 */
@Conditional({ SandboxEnabled.class, SandboxPolicySuggestionEnabled.class })
@Lazy
@FeatureUsage(UserFeature.PROGRAMMING_SECURITY_FRAMEWORK)
@RestController
@RequestMapping("api/sandbox/")
public class SandboxPolicySuggestionResource {

    private static final Logger log = LoggerFactory.getLogger(SandboxPolicySuggestionResource.class);

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final SandboxPolicySuggestionService suggestionService;

    public SandboxPolicySuggestionResource(ProgrammingExerciseRepository programmingExerciseRepository, SandboxPolicySuggestionService suggestionService) {
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.suggestionService = suggestionService;
    }

    /**
     * POST programming-exercises/:exerciseId/policy-suggestion : starts a suggestion of the security policies of an exercise, for the head commit of its
     * exercise-tests repository and the latest build results of its template and solution. It runs in the background and replaces the previous suggestion.
     *
     * @param exerciseId of the programming exercise
     * @return 202 (Accepted) with the state of the suggestion, 409 (Conflict) if one is already running for the exercise, or 503 (Service Unavailable) if too
     *         many are running
     */
    @PostMapping("programming-exercises/{exerciseId}/policy-suggestion")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<SandboxPolicySuggestionDTO> startPolicySuggestion(@PathVariable long exerciseId) {
        log.debug("REST request to suggest the sandbox policies of programming exercise {}", exerciseId);
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(exerciseId);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(suggestionService.start(exercise));
    }

    /**
     * GET programming-exercises/:exerciseId/policy-suggestion : the running suggestion of an exercise or the last one that finished. The client asks for it
     * while a suggestion runs.
     *
     * @param exerciseId of the programming exercise
     * @return 200 (OK) with the suggestion in the body, 204 (No Content) if the exercise has none, or 404 (Not Found) if there is no programming exercise with
     *         this id
     */
    @GetMapping("programming-exercises/{exerciseId}/policy-suggestion")
    @EnforceAtLeastInstructorInExercise
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    public ResponseEntity<SandboxPolicySuggestionDTO> getPolicySuggestion(@PathVariable long exerciseId) {
        log.debug("REST request to get the sandbox policy suggestion of programming exercise {}", exerciseId);
        if (!programmingExerciseRepository.existsById(exerciseId)) {
            throw new EntityNotFoundException("Programming exercise", exerciseId);
        }
        return suggestionService.find(exerciseId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }
}
