package de.tum.cit.aet.artemis.sandbox.web;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.sandbox.config.SandboxEnabled;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;
import de.tum.cit.aet.artemis.sandbox.service.SandboxPolicyService;

/**
 * REST controller for the policy editor of the sandbox: the security policies of a Java programming exercise and the test cases they apply to, as the
 * exercise-tests repository defines them. Reads are open to editors of the exercise's course.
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

    public SandboxPolicyResource(ProgrammingExerciseRepository programmingExerciseRepository, SandboxPolicyService policyService) {
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.policyService = policyService;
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
}
