package de.tum.cit.aet.artemis.iris.service.pyris;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.account.service.UserAiPreferenceService;
import de.tum.cit.aet.artemis.core.domain.AiSelectionDecision;
import de.tum.cit.aet.artemis.course.service.CourseLoadService;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.service.IrisLectureMaterialVersionService;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.PyrisPipelineExecutionSettingsDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.chat.PyrisChatPipelineExecutionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.status.PyrisRunState;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.status.PyrisStatusErrorDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.job.ChatJob;
import de.tum.cit.aet.artemis.iris.service.pyris.job.StruggleInterventionJob;
import de.tum.cit.aet.artemis.iris.service.session.IrisChatTrigger;
import de.tum.cit.aet.artemis.iris.service.websocket.IrisChatWebsocketService;

class PyrisPipelineServiceTest {

    @Test
    void chatPipelineSettingsOmitStreamResponseWhenDisabled() {
        var settings = executeChatPipelineAndCaptureSettings(false);

        assertThat(settings.streamResponse()).isNull();
    }

    @Test
    void chatPipelineSettingsEnableStreamResponseWhenEnabled() {
        var settings = executeChatPipelineAndCaptureSettings(true);

        assertThat(settings.streamResponse()).isTrue();
    }

    @Test
    void executeChatPipelineSendsInitialRunningFrameWithRunId() {
        var pyrisConnectorService = mock(PyrisConnectorService.class);
        var pyrisJobService = mock(PyrisJobService.class);
        var userRepository = mock(UserRepository.class);
        var irisChatWebsocketService = mock(IrisChatWebsocketService.class);
        var user = new User();
        user.setId(7L);
        user.setLogin("student");
        when(userRepository.findByIdElseThrow(7L)).thenReturn(user);
        when(pyrisJobService.addChatJob(1L, 2L, 3L, 10L, "tab")).thenReturn("run-1");
        when(pyrisJobService.getJob("run-1")).thenReturn(new ChatJob("run-1", 1L, 2L, 3L, null, null, null));

        var materialVersionService = mock(IrisLectureMaterialVersionService.class);
        var service = new PyrisPipelineService(pyrisConnectorService, pyrisJobService, PyrisCallbackTokenTestUtil.tokenService(), mock(PyrisDTOService.class),
                irisChatWebsocketService, mock(StudentParticipationRepository.class), userRepository, mock(CourseLoadService.class), mock(UserAiPreferenceService.class),
                materialVersionService);
        ReflectionTestUtils.setField(service, "artemisBaseUrl", "https://artemis.example");

        var session = new IrisChatSession();
        session.setCourseId(1L);
        session.setId(2L);
        session.setEntityId(3L);
        session.setUserId(7L);

        var accepted = message(10L, IrisMessageSender.USER);
        var earlier = message(9L, IrisMessageSender.CTXSWAP);
        session.setMessages(List.of(accepted, earlier, message(11L, IrisMessageSender.USER)));
        var trigger = new IrisChatTrigger(10L, "tab");

        service.executeChatPipeline("default", "moderate", session, Optional.empty(), trigger,
                (executionDto, ignoredUser, ignoredPyrisUser) -> new PyrisChatPipelineExecutionDTO(null, List.of(), executionDto.settings(), null, ignoredPyrisUser, null, null,
                        null, null, null, null, null, null, null));

        verify(irisChatWebsocketService).sendStatusUpdate(eq(session), eq("run-1"), eq(PyrisRunState.RUNNING), isNull());
        var order = inOrder(pyrisJobService, materialVersionService, pyrisConnectorService);
        order.verify(pyrisJobService).addChatJob(1L, 2L, 3L, 10L, "tab");
        order.verify(materialVersionService).capture("run-1", 1L);
        order.verify(pyrisConnectorService).executePipeline(any());
    }

    @Test
    void executeChatPipelineDoesNotBindATrailingConversationSummaryAsTheUserMessage() {
        var pyrisJobService = mock(PyrisJobService.class);
        var userRepository = mock(UserRepository.class);
        var user = new User();
        user.setId(7L);
        user.setLogin("student");
        when(userRepository.findByIdElseThrow(7L)).thenReturn(user);
        when(pyrisJobService.addChatJob(1L, 2L, 3L, null, null)).thenReturn("run-1");
        when(pyrisJobService.getJob("run-1")).thenReturn(new ChatJob("run-1", 1L, 2L, 3L, null, null, null));

        var service = new PyrisPipelineService(mock(PyrisConnectorService.class), pyrisJobService, PyrisCallbackTokenTestUtil.tokenService(), mock(PyrisDTOService.class),
                mock(IrisChatWebsocketService.class), mock(StudentParticipationRepository.class), userRepository, mock(CourseLoadService.class),
                mock(UserAiPreferenceService.class), mock(IrisLectureMaterialVersionService.class));
        ReflectionTestUtils.setField(service, "artemisBaseUrl", "https://artemis.example");

        var session = new IrisChatSession();
        session.setCourseId(1L);
        session.setId(2L);
        session.setEntityId(3L);
        session.setUserId(7L);
        // An event-triggered run starts without a new user message, after a turn whose compaction was stored last. It carries no user message id, so neither the summary
        // nor an earlier message counts as the run's user message.
        session.setMessages(List.of(message(10L, IrisMessageSender.USER), message(11L, IrisMessageSender.LLM), message(12L, IrisMessageSender.SUMMARY)));

        service.executeChatPipeline("default", "moderate", session, Optional.of("build_failed"), null,
                (executionDto, ignoredUser, ignoredPyrisUser) -> new PyrisChatPipelineExecutionDTO(null, List.of(), executionDto.settings(), null, ignoredPyrisUser, null, null,
                        null, null, null, null, null, null, null));

        verify(pyrisJobService).addChatJob(1L, 2L, 3L, null, null);
    }

    private static IrisMessage message(long id, IrisMessageSender sender) {
        var message = new IrisMessage();
        message.setId(id);
        message.setSender(sender);
        return message;
    }

    @Test
    void executePipelineReportsLiveErrorKeyWhenConnectorFails() {
        var pyrisConnectorService = mock(PyrisConnectorService.class);
        var pyrisJobService = mock(PyrisJobService.class);
        var userRepository = mock(UserRepository.class);

        var service = new PyrisPipelineService(pyrisConnectorService, pyrisJobService, PyrisCallbackTokenTestUtil.tokenService(), mock(PyrisDTOService.class),
                mock(IrisChatWebsocketService.class), mock(StudentParticipationRepository.class), userRepository, mock(CourseLoadService.class),
                mock(UserAiPreferenceService.class), mock(IrisLectureMaterialVersionService.class));
        ReflectionTestUtils.setField(service, "artemisBaseUrl", "https://artemis.example");

        doThrow(new PyrisConnectorException("boom")).when(pyrisConnectorService).executePipeline(any());
        when(pyrisJobService.getJob("job-1")).thenReturn(new ChatJob("job-1", 1L, 2L, 3L, null, null, null));

        var capturedError = new AtomicReference<PyrisStatusErrorDTO>();
        PyrisPipelineService.PipelineStatusUpdater updater = (runId, runState, error) -> {
            if (runState == PyrisRunState.FAILED) {
                capturedError.set(error);
            }
        };

        service.executePipeline("chat", AiSelectionDecision.CLOUD_AI, "default", "moderate", "job-1", dto -> dto, (client, dto) -> {
            throw new AssertionError("Unexpected dispatch");
        }, updater);

        // The failed run-state callback must reference the translation key the client still ships, not the removed stage key.
        assertThat(capturedError.get()).isNotNull();
        assertThat(capturedError.get().message()).isEqualTo("artemisApp.iris.error.internal");
    }

    @Test
    void struggleInterventionPipelineFailure_emitsTerminalCompletionBeforeReleasingSlot() {
        var pyrisConnectorService = mock(PyrisConnectorService.class);
        var pyrisJobService = mock(PyrisJobService.class);
        var userRepository = mock(UserRepository.class);
        var irisChatWebsocketService = mock(IrisChatWebsocketService.class);
        var user = new User();
        user.setId(7L);
        user.setLogin("student");
        var job = new StruggleInterventionJob("job-x", 5L, 42L, 7L, "decide", "ep-1", null, null, null);
        when(pyrisJobService.getJob("job-x")).thenReturn(job);

        var service = new PyrisPipelineService(pyrisConnectorService, pyrisJobService, PyrisCallbackTokenTestUtil.tokenService(), mock(PyrisDTOService.class),
                irisChatWebsocketService, mock(StudentParticipationRepository.class), userRepository, mock(CourseLoadService.class), mock(UserAiPreferenceService.class),
                mock(IrisLectureMaterialVersionService.class));
        ReflectionTestUtils.setField(service, "artemisBaseUrl", "https://artemis.example");

        doThrow(new PyrisConnectorException("boom")).when(pyrisConnectorService).executePipeline(any());

        service.executeStruggleInterventionPipeline("default", "moderate", "job-x", user, null, null, null, null, List.of(), 42L, "decide", null, null);

        // Pyris never accepted the run, so no async status callback will arrive; the client's in-flight decide is
        // completed with a silent frame here, before the single-flight slot is released. The order is the assertion:
        // releasing first would leave no job to build the frame from, and two independent verifies would not notice.
        InOrder inOrder = inOrder(irisChatWebsocketService, pyrisJobService);
        inOrder.verify(irisChatWebsocketService).sendStruggleEvent(eq(user),
                argThat(e -> "decide".equals(e.kind()) && "silent".equals(e.action()) && "ep-1".equals(e.episodeId())));
        inOrder.verify(pyrisJobService).releaseStruggleInFlightJob("job-x", 7L, 42L);
    }

    /**
     * The decision reaches Pyris through the settings DTO and decides which model may answer, so the settings have to carry
     * the decision the account actually recorded.
     */
    @Test
    void chatPipelineSettingsCarryTheRecordedDecision() {
        var settings = executeChatPipelineAndCaptureSettings(false, AiSelectionDecision.LOCAL_AI);

        assertThat(settings.selection()).isEqualTo(AiSelectionDecision.LOCAL_AI);
    }

    @Test
    void chatPipelineSettingsCarryNoDecisionWhenTheAccountHasNotDecided() {
        var settings = executeChatPipelineAndCaptureSettings(false, null);

        assertThat(settings.selection()).isNull();
    }

    @Test
    void chatPipelineSettingsCarryTheRunIdAndASignedTokenForIt() {
        var settings = executeChatPipelineAndCaptureSettings(false);

        assertThat(settings.runId()).isEqualTo("run-1");
        assertThat(settings.authenticationToken()).as("the credential is a separate value, never the run id").isNotEqualTo("run-1").contains(".");
        assertThat(settings.toString()).as("the settings must not print the credential").doesNotContain(settings.authenticationToken());
    }

    @Test
    void executePipelineFailsTheRunWhenTheJobIsNotRegistered() {
        var pyrisConnectorService = mock(PyrisConnectorService.class);
        var service = new PyrisPipelineService(pyrisConnectorService, mock(PyrisJobService.class), PyrisCallbackTokenTestUtil.tokenService(), mock(PyrisDTOService.class),
                mock(IrisChatWebsocketService.class), mock(StudentParticipationRepository.class), mock(UserRepository.class), mock(CourseLoadService.class),
                mock(UserAiPreferenceService.class), mock(IrisLectureMaterialVersionService.class));
        var states = new ArrayList<PyrisRunState>();

        service.executePipeline("chat", AiSelectionDecision.CLOUD_AI, "default", "moderate", "unknown-run", dto -> dto, (client, dto) -> {
            throw new AssertionError("Unexpected dispatch");
        }, (runId, runState, error) -> states.add(runState));

        assertThat(states).containsExactly(PyrisRunState.RUNNING, PyrisRunState.FAILED);
        verify(pyrisConnectorService, never()).executePipeline(any());
    }

    private PyrisPipelineExecutionSettingsDTO executeChatPipelineAndCaptureSettings(boolean responseStreamingEnabled) {
        return executeChatPipelineAndCaptureSettings(responseStreamingEnabled, AiSelectionDecision.CLOUD_AI);
    }

    private PyrisPipelineExecutionSettingsDTO executeChatPipelineAndCaptureSettings(boolean responseStreamingEnabled, @Nullable AiSelectionDecision recordedDecision) {
        var pyrisConnectorService = mock(PyrisConnectorService.class);
        var pyrisJobService = mock(PyrisJobService.class);
        var userRepository = mock(UserRepository.class);
        var user = new User();
        user.setId(7L);
        user.setLogin("student");
        when(userRepository.findByIdElseThrow(7L)).thenReturn(user);
        when(pyrisJobService.addChatJob(1L, 2L, 3L, null, null)).thenReturn("run-1");
        when(pyrisJobService.getJob("run-1")).thenReturn(new ChatJob("run-1", 1L, 2L, 3L, null, null, null));
        var userAiPreferenceService = mock(UserAiPreferenceService.class);
        when(userAiPreferenceService.findDecision(7L)).thenReturn(recordedDecision);

        var service = new PyrisPipelineService(pyrisConnectorService, pyrisJobService, PyrisCallbackTokenTestUtil.tokenService(), mock(PyrisDTOService.class),
                mock(IrisChatWebsocketService.class), mock(StudentParticipationRepository.class), userRepository, mock(CourseLoadService.class), userAiPreferenceService,
                mock(IrisLectureMaterialVersionService.class));
        ReflectionTestUtils.setField(service, "artemisBaseUrl", "https://artemis.example");
        ReflectionTestUtils.setField(service, "responseStreamingEnabled", responseStreamingEnabled);

        var session = new IrisChatSession();
        session.setCourseId(1L);
        session.setId(2L);
        session.setEntityId(3L);
        session.setUserId(7L);

        var capturedSettings = new AtomicReference<PyrisPipelineExecutionSettingsDTO>();
        service.executeChatPipeline("default", "moderate", session, Optional.empty(), null, (executionDto, ignoredUser, ignoredPyrisUser) -> {
            capturedSettings.set(executionDto.settings());
            return new PyrisChatPipelineExecutionDTO(null, List.of(), executionDto.settings(), null, ignoredPyrisUser, null, null, null, null, null, null, null, null, null);
        });

        return capturedSettings.get();
    }
}
