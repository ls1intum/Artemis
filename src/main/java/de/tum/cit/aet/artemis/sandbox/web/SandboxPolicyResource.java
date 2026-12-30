package de.tum.cit.aet.artemis.sandbox.web;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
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
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService;
import de.tum.cit.aet.artemis.sandbox.config.SandboxEnabled;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyImportDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyPreviewDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySaveResultDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;
import de.tum.cit.aet.artemis.sandbox.service.SandboxPolicyService;

/**
 * REST controller for the policy editor of the sandbox: the security policies of a Java programming exercise and the test cases they apply to, as the
 * exercise-tests repository defines them. Editors and instructors of the exercise's course can read, preview and save them, like they can activate,
 * deactivate and switch the version of the sandbox; a save commits every change in one commit to the exercise-tests repository.
 */
@Conditional(SandboxEnabled.class)
@Lazy
@FeatureUsage(UserFeature.PROGRAMMING_SECURITY_FRAMEWORK)
@RestController
@RequestMapping("api/sandbox/")
public class SandboxPolicyResource {

    private static final Logger log = LoggerFactory.getLogger(SandboxPolicyResource.class);

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final SandboxPolicyService policyService;

    private final UserRepository userRepository;

    private final ProgrammingExerciseMutationGuardService mutationGuard;

    public SandboxPolicyResource(ProgrammingExerciseRepository programmingExerciseRepository, SandboxPolicyService policyService, UserRepository userRepository,
            ProgrammingExerciseMutationGuardService mutationGuard) {
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.policyService = policyService;
        this.userRepository = userRepository;
        this.mutationGuard = mutationGuard;
    }

    /**
     * GET programming-exercises/:exerciseId/policies : the security policies of an exercise as the policy editor shows them, read from the head commit of its
     * exercise-tests repository.
     *
     * @param exerciseId of the programming exercise
     * @return 200 (OK) with the policies and the commit they were read from in the body
     */
    @GetMapping("programming-exercises/{exerciseId}/policies")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<SandboxPoliciesDTO> getPolicies(@PathVariable long exerciseId) {
        log.debug("REST request to get the sandbox policies of programming exercise {}", exerciseId);
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdElseThrow(exerciseId);
        return ResponseEntity.ok(policyService.getPolicies(exercise));
    }

    /**
     * GET programming-exercises/:exerciseId/test-structure : the classes of the exercise-tests repository with their test cases, which the policy editor
     * assigns to policies.
     *
     * @param exerciseId of the programming exercise
     * @param commit     the commit the editor loaded the policies from; absent for the head commit
     * @return 200 (OK) with the test structure in the body, or 409 (Conflict) if the exercise-tests repository has no such commit
     */
    @GetMapping("programming-exercises/{exerciseId}/test-structure")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<SandboxTestStructureDTO> getTestStructure(@PathVariable long exerciseId, @RequestParam(required = false) @Nullable String commit) {
        log.debug("REST request to get the test structure of programming exercise {}", exerciseId);
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdElseThrow(exerciseId);
        return ResponseEntity.ok(policyService.getTestStructure(exercise, commit));
    }

    /**
     * POST programming-exercises/:exerciseId/policies/preview : renders a change of the security policies without saving it, and checks the policies against
     * the Ares version the exercise-tests repository pins.
     *
     * @param exerciseId of the programming exercise
     * @param change     the change
     * @return 200 (OK) with the files before and after the change
     */
    @PostMapping("programming-exercises/{exerciseId}/policies/preview")
    @EnforceAtLeastEditorInExercise
    @UsageInteraction(FeatureInteraction.VIEW)
    public ResponseEntity<SandboxPolicyPreviewDTO> previewPolicies(@PathVariable long exerciseId, @RequestBody SandboxPolicyChangeDTO change) {
        log.debug("REST request to preview a change of the sandbox policies of programming exercise {}", exerciseId);
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdElseThrow(exerciseId);
        return ResponseEntity.ok(policyService.preview(exercise, change));
    }

    /**
     * POST programming-exercises/:exerciseId/policies/read : reads a policy file that is imported into the policy editor, without saving anything. The editor
     * takes its settings over as unsaved changes.
     *
     * @param exerciseId of the programming exercise
     * @param file       the policy file
     * @return 200 (OK) with the document the editor edits, or with the reason why it cannot edit the file
     */
    @PostMapping("programming-exercises/{exerciseId}/policies/read")
    @EnforceAtLeastEditorInExercise
    @UsageInteraction(FeatureInteraction.VIEW)
    public ResponseEntity<SandboxPoliciesDTO.PolicyDTO> readPolicyFile(@PathVariable long exerciseId, @RequestBody SandboxPolicyImportDTO file) {
        log.debug("REST request to read a sandbox policy file for programming exercise {}", exerciseId);
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdElseThrow(exerciseId);
        return ResponseEntity.ok(policyService.readPolicyFile(exercise, file));
    }

    /**
     * PUT programming-exercises/:exerciseId/policies : saves a change of the security policies in one commit to the exercise-tests repository and pushes it.
     *
     * @param exerciseId of the programming exercise
     * @param change     the change, with the commit the policies were loaded from
     * @return 200 (OK) with the policies and the sandbox configuration after the commit, or 409 (Conflict) if the tests repository changed since they were loaded
     */
    @PutMapping("programming-exercises/{exerciseId}/policies")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<SandboxPolicySaveResultDTO> savePolicies(@PathVariable long exerciseId, @RequestBody SandboxPolicyChangeDTO change) {
        log.debug("REST request to save a change of the sandbox policies of programming exercise {}", exerciseId);
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdElseThrow(exerciseId);
        User user = userRepository.getUserWithAuthorities();
        // Coordinates with live saves and generation runs that change the same repositories.
        try (var _ = mutationGuard.claimExternalMutation(exerciseId)) {
            return ResponseEntity.ok(policyService.save(exercise, change, user));
        }
    }
}
