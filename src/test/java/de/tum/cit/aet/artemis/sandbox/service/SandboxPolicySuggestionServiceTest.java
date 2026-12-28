package de.tum.cit.aet.artemis.sandbox.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.Executor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskRejectedException;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionFailure;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.TooLargeFiles;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionState;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxStatus;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;

/**
 * Tests how a policy suggestion keeps its state in the distributed map: a start refuses while another suggestion of the exercise runs, the worker stores
 * each step, and a suggestion that runs for too long is reported as interrupted.
 */
class SandboxPolicySuggestionServiceTest {

    private static final long EXERCISE_ID = 42L;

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
        when(policyService.getSnapshot(exercise))
                .thenReturn(new SandboxPolicyService.Snapshot(SandboxStatus.CONFIGURED, policies, new SandboxTestStructureDTO(List.of()), Map.of(), null, Set.of(), Set.of()));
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

    private String stored(PolicySuggestionState state, ZonedDateTime startedAt, PolicySuggestionFailure failure) {
        return jsonMapper.writeValueAsString(
                new SandboxPolicySuggestionDTO(state, startedAt, BASE_COMMIT, false, List.of(), false, List.of(), List.of(), null, List.of(), failure, List.of(), List.of()));
    }

    @Test
    void aStartStoresTheRunningStateAndTheWorkerStoresHowItEnded() {
        when(modelService.ask(anyString(), anyList(), any())).thenThrow(new IllegalStateException("connection refused"));
        SandboxPolicySuggestionService service = service(queued::add);

        assertThat(service.start(exercise, COURSE_ID, USER_ID).state()).isEqualTo(PolicySuggestionState.COLLECTING);
        assertThat(service.find(exercise)).hasValueSatisfying(suggestion -> assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.COLLECTING));

        queued.remove().run();

        SandboxPolicySuggestionDTO ended = service.find(exercise).orElseThrow();
        assertThat(ended.state()).isEqualTo(PolicySuggestionState.FAILED);
        assertThat(ended.failure()).isEqualTo(PolicySuggestionFailure.MODEL_FAILED);
    }

    @Test
    void aStartWhileASuggestionOfTheExerciseRunsIsRefused() {
        SandboxPolicySuggestionService service = service(queued::add);
        service.start(exercise, COURSE_ID, USER_ID);

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> service.start(exercise, COURSE_ID, USER_ID));
        assertThat(queued).hasSize(1);
    }

    @Test
    void aStartReplacesASuggestionThatEnded() {
        suggestions().put(KEY, stored(PolicySuggestionState.FAILED, ZonedDateTime.now().minusMinutes(5), PolicySuggestionFailure.MODEL_FAILED));
        SandboxPolicySuggestionService service = service(queued::add);

        SandboxPolicySuggestionDTO started = service.start(exercise, COURSE_ID, USER_ID);

        assertThat(started.state()).isEqualTo(PolicySuggestionState.COLLECTING);
        assertThat(service.find(exercise)).contains(started);
    }

    @Test
    void aSuggestionThatFindsNoFreeWorkerRemovesItsEntry() {
        SandboxPolicySuggestionService busy = service(_ -> {
            throw new TaskRejectedException("The queue is full");
        });

        assertThatExceptionOfType(ServiceUnavailableAlertException.class).isThrownBy(() -> busy.start(exercise, COURSE_ID, USER_ID));

        assertThat(suggestions().get(KEY)).isNull();
        // The exercise is not blocked: the next suggestion starts as soon as a worker is free.
        assertThat(service(queued::add).start(exercise, COURSE_ID, USER_ID).state()).isEqualTo(PolicySuggestionState.COLLECTING);
    }

    @Test
    void aSuggestionThatRunsForTooLongIsReportedAsInterruptedAndANewOneMayStart() {
        String stale = stored(PolicySuggestionState.ASKING_MODEL, ZonedDateTime.now().minus(SandboxPolicySuggestionService.RUNNING_TIMEOUT).minusMinutes(1), null);
        suggestions().put(KEY, stale);
        SandboxPolicySuggestionService service = service(queued::add);

        assertThat(service.find(exercise)).hasValueSatisfying(suggestion -> {
            assertThat(suggestion.state()).isEqualTo(PolicySuggestionState.FAILED);
            assertThat(suggestion.failure()).isEqualTo(PolicySuggestionFailure.INTERRUPTED);
        });
        // Reading does not write the failure back.
        assertThat(suggestions().get(KEY)).isEqualTo(stale);
        assertThat(service.start(exercise, COURSE_ID, USER_ID).state()).isEqualTo(PolicySuggestionState.COLLECTING);
    }
}
