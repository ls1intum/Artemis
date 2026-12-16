package de.tum.cit.aet.artemis.sandbox.web;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService;
import de.tum.cit.aet.artemis.sandbox.config.SandboxEnabled;
import de.tum.cit.aet.artemis.sandbox.config.SandboxPolicySuggestionEnabled;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyPreviewDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionLoopDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxSuggestionSaveResultDTO;
import de.tum.cit.aet.artemis.sandbox.service.SandboxConfigurationService;
import de.tum.cit.aet.artemis.sandbox.service.SandboxPolicyService;
import de.tum.cit.aet.artemis.sandbox.service.SandboxPolicySuggestionLoopService;
import de.tum.cit.aet.artemis.sandbox.service.SandboxPolicySuggestionService;

/**
 * REST controller for the policy suggestion of the sandbox: a language model says which resource accesses the tests of a Java programming exercise need, and
 * Artemis builds the change of the security policies from it. Only instructors of the exercise's course start and read a suggestion, because it holds what
 * the solution does. A suggestion saves nothing. Its change is previewed and saved like one of the policy editor, but only while the exercise-tests
 * repository still has the commit the suggestion was made for: the suggestion rests on everything in that commit, e.g. on what its tests do.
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

    private final SandboxPolicyService policyService;

    private final UserRepository userRepository;

    private final ProgrammingExerciseMutationGuardService mutationGuard;

    private final SandboxPolicySuggestionLoopService loopService;

    public SandboxPolicySuggestionResource(ProgrammingExerciseRepository programmingExerciseRepository, SandboxPolicySuggestionService suggestionService,
            SandboxPolicyService policyService, UserRepository userRepository, ProgrammingExerciseMutationGuardService mutationGuard,
            SandboxPolicySuggestionLoopService loopService) {
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.suggestionService = suggestionService;
        this.loopService = loopService;
        this.policyService = policyService;
        this.userRepository = userRepository;
        this.mutationGuard = mutationGuard;
    }

    /**
     * POST programming-exercises/:exerciseId/policy-suggestion : starts a suggestion of the security policies of an exercise, for the head commit of its
     * exercise-tests repository and the latest build results of its template and solution. It runs in the background and replaces the previous suggestion.
     *
     * @param exerciseId of the programming exercise
     * @return 200 (OK) with the state of the suggestion right after its start, 409 (Conflict) if one or an automatic application is already running for
     *         the exercise, or 503 (Service Unavailable) if too many are running
     */
    @PostMapping("programming-exercises/{exerciseId}/policy-suggestion")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<SandboxPolicySuggestionDTO> startPolicySuggestion(@PathVariable long exerciseId) {
        log.debug("REST request to suggest the sandbox policies of programming exercise {}", exerciseId);
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(exerciseId);
        // The token usage of the model is recorded for the course and the instructor, like that of every other feature that calls a language model.
        long courseId = programmingExerciseRepository.findCourseIdById(exerciseId).orElseThrow();
        // Checked while the suggestion slot of the exercise is locked: an application that took the exercise after an earlier check could otherwise have its
        // finished suggestion replaced by this one before it reads it.
        return ResponseEntity.ok(suggestionService.start(exercise, courseId, userRepository.getUser().getId(), () -> refuseWhileALoopRuns(exercise)));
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
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdElseThrow(exerciseId);
        return suggestionService.find(exercise).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * POST programming-exercises/:exerciseId/policy-suggestion/preview : renders the change of a suggestion without saving it, like the preview of the policy
     * editor, but only while the exercise-tests repository still has the commit the suggestion was made for.
     *
     * @param exerciseId of the programming exercise
     * @param change     the change of the suggestion
     * @return 200 (OK) with the files before and after the change, or 409 (Conflict) if the exercise-tests repository changed since the suggestion was made
     */
    @PostMapping("programming-exercises/{exerciseId}/policy-suggestion/preview")
    @EnforceAtLeastInstructorInExercise
    @UsageInteraction(FeatureInteraction.VIEW)
    public ResponseEntity<SandboxPolicyPreviewDTO> previewSuggestedPolicies(@PathVariable long exerciseId, @RequestBody SandboxPolicyChangeDTO change) {
        log.debug("REST request to preview the suggested sandbox policies of programming exercise {}", exerciseId);
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdElseThrow(exerciseId);
        return ResponseEntity.ok(policyService.previewAtUnchangedHead(exercise, change));
    }

    /**
     * PUT programming-exercises/:exerciseId/policy-suggestion/policies : saves the change of a suggestion in one commit to the exercise-tests repository and
     * pushes it, like a save of the policy editor, but only while the repository still has the commit the suggestion was made for. Sending a saved change
     * again starts its builds if processing the saved commit failed, and saves nothing twice. A build that was skipped because its repository had no commit
     * yet is not started again: the first push to that repository builds it.
     *
     * @param exerciseId of the programming exercise
     * @param reviewedBy the login of the user who reviewed the change; the save is refused if another user sends it, because the commit would name that
     *                       one although they did not see the change. A browser holds the session of one user for all its tabs, and a tab that kept a save
     *                       of a user who is no longer signed in cannot know that.
     * @param change     the change of the suggestion, with the commit it was made for
     * @return 200 (OK) with the commit that holds the change, 403 (Forbidden) if another user reviewed the change, or 409 (Conflict) if the exercise-tests
     *         repository changed since the suggestion was made or an automatic application is running
     */
    @PutMapping("programming-exercises/{exerciseId}/policy-suggestion/policies")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<SandboxSuggestionSaveResultDTO> saveSuggestedPolicies(@PathVariable long exerciseId, @RequestParam String reviewedBy,
            @RequestBody SandboxPolicyChangeDTO change) {
        log.debug("REST request to save the suggested sandbox policies of programming exercise {}", exerciseId);
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdElseThrow(exerciseId);
        refuseWhileALoopRuns(exercise);
        User user = userRepository.getUserWithAuthorities();
        if (!user.getLogin().equals(reviewedBy)) {
            throw new AccessForbiddenAlertException("The change was reviewed by another user, so it is not saved under this one.", SandboxConfigurationService.ENTITY_NAME,
                    "sandboxReviewedByAnotherUser");
        }
        // Coordinates with live saves and generation runs that change the same repositories.
        try (var _ = mutationGuard.claimExternalMutation(exerciseId)) {
            return ResponseEntity.ok(new SandboxSuggestionSaveResultDTO(policyService.saveAtUnchangedHead(exercise, change, user)));
        }
    }

    /**
     * POST programming-exercises/:exerciseId/policy-suggestion/loop : starts an automatic application of policy suggestions. It suggests the policies, saves
     * the change without a review, waits for the builds the save started and repeats that until the builds show no blocked access, a suggestion changes
     * nothing or it saved as many changes as allowed. It runs in the background and replaces the previous one of the exercise.
     *
     * @param exerciseId of the programming exercise
     * @param maxRounds  how many changes it may save, from 1 to {@link SandboxPolicySuggestionLoopService#MAX_ROUNDS}
     * @return 200 (OK) with its state right after its start, 400 (Bad Request) if the number of rounds is out of range, 409 (Conflict) if one is already
     *         running for the exercise, or 503 (Service Unavailable) if too many are running
     */
    @PostMapping("programming-exercises/{exerciseId}/policy-suggestion/loop")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<SandboxPolicySuggestionLoopDTO> startPolicySuggestionLoop(@PathVariable long exerciseId,
            @RequestParam(defaultValue = "" + SandboxPolicySuggestionLoopService.DEFAULT_ROUNDS) int maxRounds) {
        log.debug("REST request to apply the sandbox policy suggestions of programming exercise {} automatically", exerciseId);
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(exerciseId);
        long courseId = programmingExerciseRepository.findCourseIdById(exerciseId).orElseThrow();
        return ResponseEntity.ok(loopService.start(exercise, courseId, userRepository.getUser(), maxRounds));
    }

    /**
     * GET programming-exercises/:exerciseId/policy-suggestion/loop : the running automatic application of an exercise or the last one that ended. The client
     * asks for it while one runs.
     *
     * @param exerciseId of the programming exercise
     * @return 200 (OK) with the application in the body, or 204 (No Content) if the exercise has none
     */
    @GetMapping("programming-exercises/{exerciseId}/policy-suggestion/loop")
    @EnforceAtLeastInstructorInExercise
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    public ResponseEntity<SandboxPolicySuggestionLoopDTO> getPolicySuggestionLoop(@PathVariable long exerciseId) {
        log.debug("REST request to get the automatic application of the sandbox policy suggestions of programming exercise {}", exerciseId);
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdElseThrow(exerciseId);
        return loopService.find(exercise).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * DELETE programming-exercises/:exerciseId/policy-suggestion/loop : asks the running automatic application of an exercise to stop. It saves nothing more;
     * a suggestion it waits for still ends.
     *
     * @param exerciseId of the programming exercise
     * @param startedAt  when the application the instructor wants to stop was started; another application of the exercise is then left running. Without
     *                       it, the current one is asked to stop
     * @return 200 (OK) with the application, or 204 (No Content) if the exercise has none
     */
    @DeleteMapping("programming-exercises/{exerciseId}/policy-suggestion/loop")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<SandboxPolicySuggestionLoopDTO> stopPolicySuggestionLoop(@PathVariable long exerciseId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) @Nullable ZonedDateTime startedAt) {
        log.debug("REST request to stop the automatic application of the sandbox policy suggestions of programming exercise {}", exerciseId);
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdElseThrow(exerciseId);
        return loopService.stop(exercise, startedAt).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * While an automatic application runs, it suggests and saves itself; a suggestion or a save of an instructor would take its slot or change the tests
     * repository under it.
     */
    private void refuseWhileALoopRuns(ProgrammingExercise exercise) {
        if (loopService.isRunning(exercise)) {
            throw new ConflictException("An automatic application of policy suggestions is running for this exercise.", SandboxConfigurationService.ENTITY_NAME,
                    "sandboxSuggestionLoopRunning");
        }
    }
}
