package de.tum.cit.aet.artemis.sandbox.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.test.util.ReflectionTestUtils;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DelegatingDistributedMap;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionFailure;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.TooLargeFiles;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionState;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxStatus;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;

/**
 * Tests that a policy suggestion only stores its state and asks the language model while it has the slot of its exercise: a suggestion that counts as
 * interrupted can still wait in the queue or run, and must not overwrite the suggestion that took its place.
 */
class SandboxPolicySuggestionServiceTest {

    private static final long EXERCISE_ID = 42L;

    private static final Runnable ADMITTED = () -> {
    };

    private static final TooLargeFiles NO_TOO_LARGE_FILES = new TooLargeFiles(Set.of(), Set.of(), Set.of());

    private static final long COURSE_ID = 7L;

    private static final long USER_ID = 3L;

    private static final String KEY = String.valueOf(EXERCISE_ID);

    private static final String BASE_COMMIT = "0".repeat(40);

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    /** The suggestions that wait for a worker, as with a busy executor. */
    private final Queue<Runnable> queued = new ArrayDeque<>();

    private SandboxPolicySuggestionInputService inputService;

    private SandboxPolicySuggestionModelService modelService;

    private LocalDataProviderService distributedDataProvider;

    private ProgrammingExercise exercise;

    private SandboxPolicyService policyService;

    @BeforeEach
    void setUp() {
        policyService = mock(SandboxPolicyService.class);
        inputService = mock(SandboxPolicySuggestionInputService.class);
        modelService = mock(SandboxPolicySuggestionModelService.class);
        distributedDataProvider = new LocalDataProviderService();
        exercise = mock(ProgrammingExercise.class);
        when(exercise.getId()).thenReturn(EXERCISE_ID);
        SandboxPoliciesDTO policies = new SandboxPoliciesDTO(BASE_COMMIT, new SandboxPoliciesDTO.CommitDTO(BASE_COMMIT, "Ada", ZonedDateTime.parse("2026-12-01T09:00:00Z")),
                "2.2.1", false, List.of(), null);
        when(policyService.getSnapshot(exercise)).thenReturn(
                new SandboxPolicyService.Snapshot(SandboxStatus.CONFIGURED, policies, new SandboxTestStructureDTO(List.of()), Map.of(), null, Set.of(), Set.of(), _ -> false));
        when(inputService.collect(any(), any(), anyBoolean()))
                .thenReturn(new PolicySuggestionInput("Sort the numbers.", Map.of(), Map.of(), Map.of(), NO_TOO_LARGE_FILES, List.of()));
        when(inputService.testsHeadCommit(exercise)).thenReturn(Optional.of(BASE_COMMIT));
    }

    private SandboxPolicySuggestionService service(Executor executor) {
        return new SandboxPolicySuggestionService(policyService, inputService, modelService, distributedDataProvider, jsonMapper, executor);
    }

    private DistributedMap<String, String> suggestions() {
        return distributedDataProvider.getExpiringMap("sandboxPolicySuggestions", Duration.ofHours(2));
    }

    /**
     * Lets another suggestion take the slot of the exercise, as a request on another node does once the running one counts as interrupted. It starts now,
     * because a running suggestion that started more than {@link SandboxPolicySuggestionService#RUNNING_TIMEOUT} ago counts as interrupted itself.
     *
     * @return the stored state of the other suggestion
     */
    private String anotherSuggestionTakesTheSlot() {
        String other = jsonMapper.writeValueAsString(new SandboxPolicySuggestionDTO(PolicySuggestionState.ASKING_MODEL, ZonedDateTime.now(), BASE_COMMIT, false, List.of(), false,
                List.of(), List.of(), null, List.of(), null, List.of(), List.of()));
        suggestions().put(KEY, other);
        return other;
    }

    @Test
    void aQueuedSuggestionThatLostItsSlotReadsNothingAndStoresNothing() {
        SandboxPolicySuggestionService service = service(queued::add);
        assertThat(service.start(exercise, COURSE_ID, USER_ID, ADMITTED).state()).isEqualTo(PolicySuggestionState.COLLECTING);
        String other = anotherSuggestionTakesTheSlot();

        queued.remove().run();

        assertThat(suggestions().get(KEY)).isEqualTo(other);
        verifyNoInteractions(modelService);
        verify(inputService, never()).collect(any(), any(), anyBoolean());
    }

    @Test
    void aSuggestionThatLosesItsSlotWhileItReadsTheExerciseDoesNotAskTheModel() {
        String[] other = new String[1];
        when(inputService.collect(any(), any(), anyBoolean())).thenAnswer(_ -> {
            other[0] = anotherSuggestionTakesTheSlot();
            return new PolicySuggestionInput(null, Map.of(), Map.of(), Map.of(), NO_TOO_LARGE_FILES, List.of());
        });

        service(Runnable::run).start(exercise, COURSE_ID, USER_ID, ADMITTED);

        assertThat(suggestions().get(KEY)).isEqualTo(other[0]);
        verifyNoInteractions(modelService);
    }

    @Test
    void aSuggestionThatLosesItsSlotWhileTheModelAnswersStoresNothingAndDoesNotAskAgain() {
        String[] other = new String[1];
        // An answer that cannot be read is asked for again, but not by a suggestion that has lost its slot.
        when(modelService.ask(anyString(), anyList(), any())).thenAnswer(_ -> {
            other[0] = anotherSuggestionTakesTheSlot();
            return Optional.<PolicySuggestionAnswer>empty();
        });

        SandboxPolicySuggestionDTO read = service(Runnable::run).start(exercise, COURSE_ID, USER_ID, ADMITTED);

        assertThat(suggestions().get(KEY)).isEqualTo(other[0]);
        assertThat(read.state()).isEqualTo(PolicySuggestionState.ASKING_MODEL);
        // The request is made for the course, the exercise and the instructor who started the suggestion, whose token usage it is.
        verify(modelService, times(1)).ask(anyString(), anyList(), eq(new SandboxPolicySuggestionModelService.Caller(COURSE_ID, EXERCISE_ID, USER_ID)));
    }

    @Test
    void aSuggestionThatLosesItsSlotWhileItFailsDoesNotStoreTheFailure() {
        String[] other = new String[1];
        when(inputService.collect(any(), any(), anyBoolean())).thenAnswer(_ -> {
            other[0] = anotherSuggestionTakesTheSlot();
            throw new IllegalStateException("The repository cannot be read");
        });

        service(Runnable::run).start(exercise, COURSE_ID, USER_ID, ADMITTED);

        assertThat(suggestions().get(KEY)).isEqualTo(other[0]);
    }

    @Test
    void aSuggestionWhoseEntryExpiredStoresNothing() {
        SandboxPolicySuggestionService service = service(queued::add);
        service.start(exercise, COURSE_ID, USER_ID, ADMITTED);
        suggestions().remove(KEY);

        queued.remove().run();

        assertThat(suggestions().get(KEY)).isNull();
        verifyNoInteractions(modelService);
    }

    @Test
    void aSuggestionThatKeepsItsSlotStoresHowItEnded() {
        when(modelService.ask(anyString(), anyList(), any())).thenThrow(new IllegalStateException("connection refused"));
        SandboxPolicySuggestionService service = service(queued::add);
        service.start(exercise, COURSE_ID, USER_ID, ADMITTED);

        queued.remove().run();

        SandboxPolicySuggestionDTO ended = service.find(exercise).orElseThrow();
        assertThat(ended.state()).isEqualTo(PolicySuggestionState.FAILED);
        assertThat(ended.failure()).isEqualTo(PolicySuggestionFailure.MODEL_FAILED);
    }

    @Test
    void aSuggestionThatFindsNoFreeWorkerGivesItsSlotBack() {
        SandboxPolicySuggestionService busy = service(_ -> {
            throw new TaskRejectedException("The queue is full");
        });

        assertThatExceptionOfType(ServiceUnavailableAlertException.class).isThrownBy(() -> busy.start(exercise, COURSE_ID, USER_ID, ADMITTED));

        assertThat(suggestions().get(KEY)).isNull();
        // The exercise is not blocked: the next suggestion starts as soon as a worker is free.
        assertThat(service(queued::add).start(exercise, COURSE_ID, USER_ID, ADMITTED).state()).isEqualTo(PolicySuggestionState.COLLECTING);
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> service(queued::add).start(exercise, COURSE_ID, USER_ID, ADMITTED));
    }

    @Test
    void aSuggestionThatFindsNoFreeWorkerLeavesTheSlotOfAnotherSuggestionAlone() {
        String[] other = new String[1];
        SandboxPolicySuggestionService busy = service(_ -> {
            other[0] = anotherSuggestionTakesTheSlot();
            throw new TaskRejectedException("The queue is full");
        });

        assertThatExceptionOfType(ServiceUnavailableAlertException.class).isThrownBy(() -> busy.start(exercise, COURSE_ID, USER_ID, ADMITTED));

        assertThat(suggestions().get(KEY)).isEqualTo(other[0]);
    }

    @Test
    void aSuggestionThatFindsNoFreeWorkerPutsThePreviousOneBackForTheRestOfItsTime() {
        // The previous suggestion started half an hour ago, so it is kept for another hour and a half.
        String previous = jsonMapper.writeValueAsString(new SandboxPolicySuggestionDTO(PolicySuggestionState.FAILED, ZonedDateTime.now().minusMinutes(30), BASE_COMMIT, false,
                List.of(), false, List.of(), List.of(), null, List.of(), PolicySuggestionFailure.MODEL_FAILED, List.of(), List.of()));
        suggestions().put(KEY, previous);
        long before = System.nanoTime();
        SandboxPolicySuggestionService busy = service(_ -> {
            throw new TaskRejectedException("The queue is full");
        });

        assertThatExceptionOfType(ServiceUnavailableAlertException.class).isThrownBy(() -> busy.start(exercise, COURSE_ID, USER_ID, ADMITTED));

        assertThat(suggestions().get(KEY)).isEqualTo(previous);
        assertThat(deadlineOf(KEY)).isBetween(before + Duration.ofMinutes(89).toNanos(), before + Duration.ofMinutes(91).toNanos());
    }

    @Test
    void overlappingStartsKeepTheSlotOccupiedSoThatARefusedStartCannotLoseThePreviousSuggestion() throws Exception {
        String previous = jsonMapper.writeValueAsString(new SandboxPolicySuggestionDTO(PolicySuggestionState.FAILED, ZonedDateTime.now().minusMinutes(30), BASE_COMMIT, false,
                List.of(), false, List.of(), List.of(), null, List.of(), PolicySuggestionFailure.MODEL_FAILED, List.of(), List.of()));
        suggestions().put(KEY, previous);
        // A second start arrives right after the first one took the slot, and finds no free worker only after the first one finished its start.
        CountDownLatch secondClaimed = new CountDownLatch(1);
        CountDownLatch firstStarted = new CountDownLatch(1);
        AtomicBoolean overlapped = new AtomicBoolean();
        Thread[] second = new Thread[1];
        DistributedMap<String, String> interleaved = new DelegatingDistributedMap<>(suggestions()) {

            @Override
            public boolean remove(String key, String value) {
                boolean removed = super.remove(key, value);
                overlap();
                return removed;
            }

            @Override
            public boolean replace(String key, String expectedValue, String replacementValue) {
                boolean replaced = super.replace(key, expectedValue, replacementValue);
                overlap();
                return replaced;
            }

            private void overlap() {
                if (overlapped.compareAndSet(false, true)) {
                    second[0] = Thread.ofVirtual().start(() -> {
                        try {
                            serviceWith(this, _ -> {
                                secondClaimed.countDown();
                                awaitQuietly(firstStarted);
                                throw new TaskRejectedException("The queue is full");
                            }).start(exercise, COURSE_ID, USER_ID, ADMITTED);
                        }
                        catch (RuntimeException e) {
                            // The second start is refused, either as running or for lack of a worker.
                        }
                        finally {
                            secondClaimed.countDown();
                        }
                    });
                    // The second start waits for the lock of the slot while the first one holds it, so it may not get to claim it meanwhile.
                    awaitBriefly(secondClaimed);
                }
            }
        };

        try {
            serviceWith(interleaved, queued::add).start(exercise, COURSE_ID, USER_ID, ADMITTED);
        }
        catch (ConflictException e) {
            // The first start may lose the slot to the second one.
        }
        finally {
            firstStarted.countDown();
            second[0].join();
        }

        // Whichever start took the slot, the exercise still has a suggestion: the running one, or the previous one put back.
        assertThat(suggestions().get(KEY)).isNotNull();
    }

    @Test
    void aStartWhileARefusedStartPutsThePreviousSuggestionBackKeepsItsOwnTime() throws Exception {
        String previous = jsonMapper.writeValueAsString(new SandboxPolicySuggestionDTO(PolicySuggestionState.FAILED, ZonedDateTime.now().minusMinutes(30), BASE_COMMIT, false,
                List.of(), false, List.of(), List.of(), null, List.of(), PolicySuggestionFailure.MODEL_FAILED, List.of(), List.of()));
        suggestions().put(KEY, previous);
        // Another start arrives right after the refused start put the previous suggestion back, before it set the rest of its time.
        CountDownLatch otherStarted = new CountDownLatch(1);
        Thread[] other = new Thread[1];
        DistributedMap<String, String> interleaved = new DelegatingDistributedMap<>(suggestions()) {

            @Override
            public boolean replace(String key, String expectedValue, String replacementValue) {
                boolean replaced = super.replace(key, expectedValue, replacementValue);
                if (replaced && previous.equals(replacementValue)) {
                    other[0] = Thread.ofVirtual().start(() -> {
                        try {
                            serviceWith(this, queued::add).start(exercise, COURSE_ID, USER_ID, ADMITTED);
                        }
                        finally {
                            otherStarted.countDown();
                        }
                    });
                    awaitBriefly(otherStarted);
                }
                return replaced;
            }
        };
        long before = System.nanoTime();

        assertThatExceptionOfType(ServiceUnavailableAlertException.class).isThrownBy(() -> serviceWith(interleaved, _ -> {
            throw new TaskRejectedException("The queue is full");
        }).start(exercise, COURSE_ID, USER_ID, ADMITTED));
        other[0].join();

        // The other start runs, and for its own time, not for the rest of the time of the suggestion that was put back.
        assertThat(service(queued::add).find(exercise)).hasValueSatisfying(suggestion -> assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.COLLECTING));
        assertThat(deadlineOf(KEY)).isGreaterThanOrEqualTo(before + Duration.ofHours(2).toNanos());
    }

    @Test
    void aStartRenewsTheTimeOfTheSlotBeforeItReplacesThePreviousSuggestion() {
        String previous = jsonMapper.writeValueAsString(new SandboxPolicySuggestionDTO(PolicySuggestionState.FAILED, ZonedDateTime.now().minusMinutes(110), BASE_COMMIT, false,
                List.of(), false, List.of(), List.of(), null, List.of(), PolicySuggestionFailure.MODEL_FAILED, List.of(), List.of()));
        suggestions().put(KEY, previous, Duration.ofMinutes(10));
        // The entry would expire if its old time ran out between the replacement and the renewal, so the renewal must come first.
        List<String> calls = new ArrayList<>();
        DistributedMap<String, String> recorded = new DelegatingDistributedMap<>(suggestions()) {

            @Override
            public boolean replace(String key, String expectedValue, String replacementValue) {
                calls.add("replace");
                return super.replace(key, expectedValue, replacementValue);
            }

            @Override
            public boolean refreshTimeToLive(String key, Duration timeToLive) {
                calls.add("refresh");
                return super.refreshTimeToLive(key, timeToLive);
            }
        };

        serviceWith(recorded, queued::add).start(exercise, COURSE_ID, USER_ID, ADMITTED);

        assertThat(calls).startsWith("refresh", "replace");
    }

    @Test
    void aRefusedAdmissionIsCheckedUnderTheLockOfTheSlotAndKeepsTheFinishedSuggestion() {
        // An automatic application took the exercise after the manual request arrived, and its suggestion has finished but is not read yet.
        String finished = jsonMapper.writeValueAsString(new SandboxPolicySuggestionDTO(PolicySuggestionState.FAILED, ZonedDateTime.now().minusMinutes(1), BASE_COMMIT, false,
                List.of(), false, List.of(), List.of(), null, List.of(), PolicySuggestionFailure.MODEL_FAILED, List.of(), List.of()));
        suggestions().put(KEY, finished);
        List<String> calls = new ArrayList<>();
        DistributedMap<String, String> recorded = new DelegatingDistributedMap<>(suggestions()) {

            @Override
            public void lock(String key) {
                calls.add("lock");
                super.lock(key);
            }

            @Override
            public void unlock(String key) {
                calls.add("unlock");
                super.unlock(key);
            }
        };

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> serviceWith(recorded, queued::add).start(exercise, COURSE_ID, USER_ID, () -> {
            calls.add("admission");
            throw new ConflictException("An automatic application of policy suggestions is running for this exercise.", "sandbox", "sandboxSuggestionLoopRunning");
        }));

        assertThat(calls).containsExactly("lock", "admission", "unlock");
        assertThat(suggestions().get(KEY)).isEqualTo(finished);
        assertThat(queued).isEmpty();
    }

    private SandboxPolicySuggestionService serviceWith(DistributedMap<String, String> map, Executor executor) {
        DistributedDataProvider provider = mock(DistributedDataProvider.class);
        when(provider.getExpiringMap(eq("sandboxPolicySuggestions"), any())).thenAnswer(_ -> map);
        return new SandboxPolicySuggestionService(policyService, inputService, modelService, provider, jsonMapper, executor);
    }

    /** Waits a moment for another thread, which may be held up by a lock this thread holds and then does not get to count down meanwhile. */
    private static void awaitBriefly(CountDownLatch latch) {
        try {
            latch.await(500, TimeUnit.MILLISECONDS);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            assertThat(latch.await(30, TimeUnit.SECONDS)).isTrue();
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Test
    void aSuggestionThatCountsAsInterruptedIsStoredAsFailedSoThatItsWorkerCannotStoreAResultAfterwards() {
        String stale = jsonMapper.writeValueAsString(
                new SandboxPolicySuggestionDTO(PolicySuggestionState.ASKING_MODEL, ZonedDateTime.now().minus(SandboxPolicySuggestionService.RUNNING_TIMEOUT).minusMinutes(1),
                        BASE_COMMIT, false, List.of(), false, List.of(), List.of(), null, List.of(), null, List.of(), List.of()));
        suggestions().put(KEY, stale);
        SandboxPolicySuggestionService service = service(queued::add);

        Optional<SandboxPolicySuggestionDTO> found = service.find(exercise);

        assertThat(found).hasValueSatisfying(suggestion -> {
            assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.FAILED);
            assertThat(suggestion.failure()).isEqualTo(PolicySuggestionFailure.INTERRUPTED);
        });
        // The running state the worker would replace is gone, so the worker loses the slot at its next step.
        assertThat(suggestions().get(KEY)).isNotEqualTo(stale);
        assertThat(jsonMapper.readValue(suggestions().get(KEY), SandboxPolicySuggestionDTO.class)).isEqualTo(found.orElseThrow());
        assertThat(service.find(exercise)).isEqualTo(found);
    }

    @Test
    void anInterruptionIsStoredEvenIfAProgressUpdateOfTheWorkerDefeatsItsFirstReplacement() {
        ZonedDateTime startedAt = ZonedDateTime.now().minus(SandboxPolicySuggestionService.RUNNING_TIMEOUT).minusMinutes(1);
        String stale = jsonMapper.writeValueAsString(new SandboxPolicySuggestionDTO(PolicySuggestionState.COLLECTING, startedAt, BASE_COMMIT, false, List.of(), false, List.of(),
                List.of(), null, List.of(), null, List.of(), List.of()));
        String progressed = jsonMapper.writeValueAsString(new SandboxPolicySuggestionDTO(PolicySuggestionState.ASKING_MODEL, startedAt, BASE_COMMIT, false, List.of(), false,
                List.of(), List.of(), null, List.of(), null, List.of(), List.of()));
        suggestions().put(KEY, stale);
        // The worker stores its progress between the read of the stale state and the replacement of it.
        AtomicBoolean progressStored = new AtomicBoolean();
        DistributedMap<String, String> interleaved = new DelegatingDistributedMap<>(suggestions()) {

            @Override
            public boolean replace(String key, String expectedValue, String replacementValue) {
                if (progressStored.compareAndSet(false, true)) {
                    delegate.replace(key, stale, progressed);
                }
                return super.replace(key, expectedValue, replacementValue);
            }
        };
        DistributedDataProvider provider = mock(DistributedDataProvider.class);
        when(provider.getExpiringMap(eq("sandboxPolicySuggestions"), any())).thenAnswer(call -> interleaved);
        SandboxPolicySuggestionService service = new SandboxPolicySuggestionService(policyService, inputService, modelService, provider, jsonMapper, queued::add);

        Optional<SandboxPolicySuggestionDTO> found = service.find(exercise);

        assertThat(progressStored).isTrue();
        assertThat(found).hasValueSatisfying(suggestion -> {
            assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.FAILED);
            assertThat(suggestion.failure()).isEqualTo(PolicySuggestionFailure.INTERRUPTED);
        });
        // The failure replaced the progress, too, so the worker cannot store its result in place of the running state it knows.
        assertThat(jsonMapper.readValue(suggestions().get(KEY), SandboxPolicySuggestionDTO.class)).isEqualTo(found.orElseThrow());
        assertThat(suggestions().replace(KEY, progressed, "succeeded")).isFalse();
    }

    @Test
    void aNewSuggestionIsKeptForItsOwnTimeAndNotForTheRestOfThePreviousOne() {
        // The previous suggestion ended a while ago, so its entry has far less time left than a new one gets.
        String previous = jsonMapper.writeValueAsString(new SandboxPolicySuggestionDTO(PolicySuggestionState.FAILED, ZonedDateTime.now().minusMinutes(110), BASE_COMMIT, false,
                List.of(), false, List.of(), List.of(), null, List.of(), PolicySuggestionFailure.MODEL_FAILED, List.of(), List.of()));
        suggestions().put(KEY, previous, Duration.ofMinutes(10));
        long previousDeadline = deadlineOf(KEY);
        long before = System.nanoTime();

        SandboxPolicySuggestionDTO started = service(queued::add).start(exercise, COURSE_ID, USER_ID, ADMITTED);

        // The previous suggestion was still stored when the new one took the slot, so the slot was not simply free.
        assertThat(System.nanoTime()).isLessThan(previousDeadline);
        assertThat(started.state()).isEqualTo(PolicySuggestionState.COLLECTING);
        assertThat(service(queued::add).find(exercise)).contains(started);
        assertThat(deadlineOf(KEY)).isGreaterThanOrEqualTo(before + Duration.ofHours(2).toNanos());
    }

    /**
     * Reads when the map drops an entry from where the map keeps it, so that no test has to wait for an entry to expire.
     *
     * @return the deadline of the entry, on the clock of {@link System#nanoTime()}
     */
    @SuppressWarnings("unchecked")
    private long deadlineOf(String key) {
        Object map = suggestions();
        while (map instanceof DelegatingDistributedMap<?, ?>) {
            map = ReflectionTestUtils.getField(map, "delegate");
        }
        return ((Map<String, Long>) ReflectionTestUtils.getField(map, "expiryDeadlines")).get(key);
    }
}
