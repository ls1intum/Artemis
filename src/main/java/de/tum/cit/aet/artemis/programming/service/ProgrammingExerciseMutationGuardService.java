package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_LOCALVC;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.hyperion.api.HyperionExerciseMutationApi;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;

/** Acquires the live-save coordination boundary for external programming REST mutations. */
@Lazy
@Service
@Profile(PROFILE_CORE + " | " + PROFILE_LOCALVC)
public class ProgrammingExerciseMutationGuardService {

    private static final MutationLease NO_OP_LEASE = new MutationLease(() -> {
    }, false);

    /**
     * The actions to run once the calling thread released its coordinated leases of an exercise, see {@link #afterExternalMutation}, and the number of such
     * leases it holds, by the exercise.
     */
    private static final ThreadLocal<Map<Long, HeldLeases>> HELD = ThreadLocal.withInitial(HashMap::new);

    private final Optional<HyperionExerciseMutationApi> hyperionExerciseMutationApi;

    private final ProgrammingExerciseRepository exercises;

    public ProgrammingExerciseMutationGuardService(Optional<HyperionExerciseMutationApi> hyperionExerciseMutationApi, ProgrammingExerciseRepository exercises) {
        this.exercises = exercises;
        this.hyperionExerciseMutationApi = hyperionExerciseMutationApi;
    }

    /** @return whether external mutations use the live-save coordination boundary */
    public boolean isCoordinationEnabled() {
        return hyperionExerciseMutationApi.map(HyperionExerciseMutationApi::isCoordinationEnabled).orElse(false);
    }

    /**
     * Claims the live-save boundary when generation is enabled consistently on all exercise writer nodes.
     *
     * @param exerciseId the exercise whose generated artifacts will be mutated
     * @return a lease that releases the slot when closed
     */
    public MutationLease claimExternalMutation(long exerciseId) {
        if (!isCoordinationEnabled()) {
            return NO_OP_LEASE;
        }
        if (exercises.existsByIdAndExerciseGroupIsNotNull(exerciseId)) {
            return NO_OP_LEASE;
        }
        HyperionExerciseMutationApi api = hyperionExerciseMutationApi.get();
        String token = api.claimExternalMutationSlot(exerciseId);
        HeldLeases held = HELD.get().computeIfAbsent(exerciseId, _ -> new HeldLeases());
        held.count++;
        return new MutationLease(() -> {
            if (--held.count > 0) {
                api.clearExternalMutationSlot(exerciseId, token);
                return;
            }
            HELD.get().remove(exerciseId);
            if (HELD.get().isEmpty()) {
                HELD.remove();
            }
            api.clearExternalMutationSlot(exerciseId, token);
            runAll(held.afterRelease);
        });
    }

    /**
     * Runs an action once the calling thread no longer holds a coordinated lease of the exercise, e.g. the admission of builds whose canonical test discovery a
     * held lease would skip: while a save holds the live-save boundary, a build result that arrives skips the discovery of its test cases, see
     * {@code GenerationLiveSaveService#synchronizeTestCases}. Without such a lease, e.g. if coordination is disabled, the action runs right away. If the
     * release of the lease fails, the action does not run.
     *
     * @param exerciseId the exercise whose lease the action waits for
     * @param action     what to run, whose exception reaches the caller that releases the lease
     */
    public void afterExternalMutation(long exerciseId, Runnable action) {
        HeldLeases held = HELD.get().get(exerciseId);
        if (held == null) {
            // The leases of other exercises stay tracked; only a map that holds none is removed.
            if (HELD.get().isEmpty()) {
                HELD.remove();
            }
            action.run();
            return;
        }
        held.afterRelease.add(action);
    }

    /** Runs every action, also after one of them failed, and throws the first failure with the others suppressed. */
    private static void runAll(List<Runnable> actions) {
        RuntimeException failure = null;
        for (Runnable action : actions) {
            try {
                action.run();
            }
            catch (RuntimeException e) {
                if (failure == null) {
                    failure = e;
                }
                else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    /** The coordinated leases of an exercise that the calling thread holds, and what runs once it released the last of them. */
    private static final class HeldLeases {

        private int count;

        private final List<Runnable> afterRelease = new ArrayList<>();
    }

    public MutationLease claimExternalMutation(OptionalLong exerciseId) {
        return exerciseId.isPresent() ? claimExternalMutation(exerciseId.getAsLong()) : NO_OP_LEASE;
    }

    public record MutationLease(Runnable release, boolean coordinated) implements AutoCloseable {

        public MutationLease(Runnable release) {
            this(release, true);
        }

        @Override
        public void close() {
            release.run();
        }
    }
}
