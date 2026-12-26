package de.tum.cit.aet.artemis.sandbox.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService.MutationLease;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.service.SandboxPolicyService;
import de.tum.cit.aet.artemis.sandbox.service.SandboxPolicySuggestionLoopService;
import de.tum.cit.aet.artemis.sandbox.service.SandboxPolicySuggestionService;

class SandboxPolicySuggestionResourceTest {

    @Test
    void savesASuggestedChangeWhileItHoldsTheExercise() {
        ProgrammingExerciseRepository programmingExerciseRepository = mock(ProgrammingExerciseRepository.class);
        SandboxPolicyService policyService = mock(SandboxPolicyService.class);
        UserRepository userRepository = mock(UserRepository.class);
        ProgrammingExerciseMutationGuardService mutationGuard = mock(ProgrammingExerciseMutationGuardService.class);
        Runnable release = mock(Runnable.class);
        ProgrammingExercise exercise = new ProgrammingExercise();
        User user = new User();
        user.setLogin("instructor1");
        when(programmingExerciseRepository.findByIdElseThrow(42L)).thenReturn(exercise);
        when(userRepository.getUserWithAuthorities()).thenReturn(user);
        when(mutationGuard.claimExternalMutation(42L)).thenReturn(new MutationLease(release));
        when(policyService.saveAtUnchangedHead(any(), any(), any())).thenReturn("a".repeat(40));
        SandboxPolicyChangeDTO change = new SandboxPolicyChangeDTO("b".repeat(40), null, List.of(), List.of("SecurityPolicy.yaml"));

        new SandboxPolicySuggestionResource(programmingExerciseRepository, mock(SandboxPolicySuggestionService.class), policyService, userRepository,
                mock(SandboxPolicySuggestionLoopService.class), mutationGuard).saveSuggestedPolicies(42L, "instructor1", change);

        // Live saves and generation runs change the same repositories, so the exercise is claimed before the save and released after it.
        InOrder order = inOrder(mutationGuard, policyService, release);
        order.verify(mutationGuard).claimExternalMutation(42L);
        order.verify(policyService).saveAtUnchangedHead(exercise, change, user);
        order.verify(release).run();
    }
}
