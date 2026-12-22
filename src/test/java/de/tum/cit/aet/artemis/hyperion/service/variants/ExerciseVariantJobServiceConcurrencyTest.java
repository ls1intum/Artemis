package de.tum.cit.aet.artemis.hyperion.service.variants;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.hyperion.dto.VariantGenerationRequestDTO;
import de.tum.cit.aet.artemis.hyperion.service.websocket.HyperionWebsocketService;

/**
 * Regression test for a lost-update race: {@code heartbeat()} used to do its own independent get-modify-put on
 * the distributed job map, completely bypassing {@code mutate()}'s locking — a heartbeat landing between
 * {@code requestCancel()}'s read and write could silently revert the cancel flag back to false, since whichever
 * writer's {@code put()} landed last would overwrite the other's stale-copy change. Both now share one per-key
 * {@link de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap#lock} , making the two mutually
 * exclusive. Uses a real {@link LocalDataProviderService} (not a mock) — a mocked map would not exercise real
 * per-key locking semantics, and this bug only reproduces under genuine concurrent access to the same map entry.
 * The race is between two threads in one JVM, so the in-process provider reproduces it exactly as a real cluster
 * deployment would, without paying for an embedded cluster member.
 */
class ExerciseVariantJobServiceConcurrencyTest {

    private ExerciseVariantJobService jobService;

    @BeforeEach
    void setUp() {
        jobService = new ExerciseVariantJobService(new LocalDataProviderService(), mock(HyperionWebsocketService.class));
        jobService.init();
    }

    @RepeatedTest(20)
    void concurrentHeartbeatsMustNeverRevertACancelRequest() throws InterruptedException, ExecutionException {
        Exercise exercise = mock(Exercise.class);
        when(exercise.getId()).thenReturn(1L);
        when(exercise.getTitle()).thenReturn("Test Exercise");
        when(exercise.getExerciseType()).thenReturn(ExerciseType.PROGRAMMING);
        User user = mock(User.class);
        when(user.getLogin()).thenReturn("instructor1");
        VariantJob job = jobService.startJob(user, exercise, mock(VariantGenerationRequestDTO.class));

        var actions = new ArrayList<Runnable>();
        for (int i = 0; i < 8; i++) {
            actions.add(() -> {
                for (int call = 0; call < 200; call++) {
                    jobService.heartbeat(job.getJobId());
                }
            });
        }
        actions.add(() -> jobService.requestCancel(job.getJobId(), "instructor1"));
        runConcurrently(actions);

        assertThat(jobService.isCancelRequested(job.getJobId())).isTrue();
    }

    /**
     * The same map entry, the other direction: {@code requestCancel} accepts while the phase is still
     * cancellable, so a plain {@code updatePhase(FINALIZING)} could enter the phase after a cancel had already
     * been answered with success — the job would then finish despite the accepted cancellation. Both writes now
     * take the job's lock, so exactly one of the two must win.
     */
    @RepeatedTest(20)
    void aCancelRequestAndTheFinalizingTransitionMustNotBothSucceed() throws InterruptedException, ExecutionException {
        Exercise exercise = mock(Exercise.class);
        when(exercise.getId()).thenReturn(1L);
        when(exercise.getTitle()).thenReturn("Test Exercise");
        when(exercise.getExerciseType()).thenReturn(ExerciseType.PROGRAMMING);
        User user = mock(User.class);
        when(user.getLogin()).thenReturn("instructor1");
        VariantJob job = jobService.startJob(user, exercise, mock(VariantGenerationRequestDTO.class));
        jobService.updatePhase(job.getJobId(), VariantJobPhase.VERIFYING);

        AtomicBoolean finalizing = new AtomicBoolean();
        AtomicBoolean cancelAccepted = new AtomicBoolean();
        runConcurrently(List.of(() -> finalizing.set(jobService.enterFinalizingUnlessCancelled(job.getJobId())), () -> {
            try {
                jobService.requestCancel(job.getJobId(), "instructor1");
                cancelAccepted.set(true);
            }
            catch (ConflictException expectedWhenFinalizingWon) {
                cancelAccepted.set(false);
            }
        }));

        assertThat(finalizing.get() && cancelAccepted.get()).as("an accepted cancellation must not be followed by FINALIZING").isFalse();
        if (cancelAccepted.get()) {
            assertThat(jobService.isCancelRequested(job.getJobId())).isTrue();
        }
    }

    /** Start all contenders together without reserving a native thread per participant. Propagate worker failures to JUnit. */
    private static void runConcurrently(List<Runnable> actions) throws InterruptedException, ExecutionException {
        var start = new CyclicBarrier(actions.size());
        var tasks = new ArrayList<Callable<Void>>();
        for (var action : actions) {
            tasks.add(() -> {
                start.await(5, TimeUnit.SECONDS);
                action.run();
                return null;
            });
        }
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (var result : executor.invokeAll(tasks, 10, TimeUnit.SECONDS)) {
                result.get();
            }
        }
    }
}
