package de.tum.cit.aet.artemis.programming.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.hyperion.api.HyperionExerciseMutationApi;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;

/**
 * Tests that {@link ProgrammingExerciseMutationGuardService#afterExternalMutation} runs an action only once the calling thread released its coordinated leases
 * of the exercise.
 */
class ProgrammingExerciseMutationGuardServiceTest {

    private final HyperionExerciseMutationApi api = mock(HyperionExerciseMutationApi.class);

    private final List<String> events = new ArrayList<>();

    private ProgrammingExerciseMutationGuardService guard;

    @BeforeEach
    void setUp() {
        when(api.isCoordinationEnabled()).thenReturn(true);
        when(api.claimExternalMutationSlot(1L)).thenReturn("first", "second");
        when(api.claimExternalMutationSlot(2L)).thenReturn("other");
        guard = new ProgrammingExerciseMutationGuardService(Optional.of(api), mock(ProgrammingExerciseRepository.class));
    }

    @Test
    void runsAnActionAfterTheLastLeaseOfTheExerciseIsReleased() {
        doAnswer(invocation -> events.add("released " + invocation.getArgument(1))).when(api).clearExternalMutationSlot(eq(1L), anyString());

        try (var _ = guard.claimExternalMutation(1L)) {
            try (var _ = guard.claimExternalMutation(1L)) {
                guard.afterExternalMutation(1L, () -> events.add("action"));
                // A lease of another exercise does not hold the action back, and running it keeps the leases of this exercise tracked.
                guard.afterExternalMutation(2L, () -> events.add("other action"));
                guard.afterExternalMutation(1L, () -> events.add("second action"));
            }
            assertThat(events).containsExactly("other action", "released second");
        }

        assertThat(events).containsExactly("other action", "released second", "released first", "action", "second action");
        // Once released, an action runs right away.
        guard.afterExternalMutation(1L, () -> events.add("later action"));
        assertThat(events).last().isEqualTo("later action");
    }

    @Test
    void runsAnActionRightAwayWithoutCoordination() {
        when(api.isCoordinationEnabled()).thenReturn(false);

        try (var _ = guard.claimExternalMutation(1L)) {
            guard.afterExternalMutation(1L, () -> events.add("action"));
            assertThat(events).containsExactly("action");
        }
    }

    @Test
    void runsEveryActionAndReportsTheFirstFailureButNoneIfTheReleaseFails() {
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> {
            try (var _ = guard.claimExternalMutation(1L)) {
                guard.afterExternalMutation(1L, () -> {
                    throw new IllegalStateException("first");
                });
                guard.afterExternalMutation(1L, () -> events.add("second"));
            }
        }).withMessage("first");
        assertThat(events).containsExactly("second");

        doThrow(new IllegalStateException("lost reservation")).when(api).clearExternalMutationSlot(1L, "second");
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> {
            try (var _ = guard.claimExternalMutation(1L)) {
                guard.afterExternalMutation(1L, () -> events.add("after a failed release"));
            }
        }).withMessage("lost reservation");
        assertThat(events).containsExactly("second");
    }
}
