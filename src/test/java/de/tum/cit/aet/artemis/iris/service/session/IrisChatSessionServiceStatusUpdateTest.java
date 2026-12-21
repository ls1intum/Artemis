package de.tum.cit.aet.artemis.iris.service.session;

import static de.tum.cit.aet.artemis.iris.util.IrisMessageContentFactory.solutionOffer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.MessageSource;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.service.UserAiPreferenceService;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.admin.domain.LLMRequest;
import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.domain.LLMTokenUsageTrace;
import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.iris.config.IrisProactiveProperties;
import de.tum.cit.aet.artemis.iris.domain.message.IrisJsonMessageContent;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionRequestStatus;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageResponseDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionRequestDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisChatSessionRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisMessageRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisSessionRepository;
import de.tum.cit.aet.artemis.iris.service.IrisCitationService;
import de.tum.cit.aet.artemis.iris.service.IrisMessageService;
import de.tum.cit.aet.artemis.iris.service.IrisRateLimitService;
import de.tum.cit.aet.artemis.iris.service.IrisSessionPresenceService;
import de.tum.cit.aet.artemis.iris.service.pyris.PyrisJobService;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.chat.PyrisChatStatusUpdateDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.chat.PyrisCompactionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.chat.PyrisSuggestedContextDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.status.PyrisActivityDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.status.PyrisActivityKind;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.status.PyrisActivityState;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.status.PyrisRunState;
import de.tum.cit.aet.artemis.iris.service.pyris.job.ChatJob;
import de.tum.cit.aet.artemis.iris.service.pyris.job.PyrisJob;
import de.tum.cit.aet.artemis.iris.service.settings.IrisSettingsService;
import de.tum.cit.aet.artemis.iris.service.websocket.IrisChatWebsocketService;
import de.tum.cit.aet.artemis.lecture.api.LectureRepositoryApi;
import de.tum.cit.aet.artemis.notification.service.CourseNotificationService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingSubmissionRepository;

class IrisChatSessionServiceStatusUpdateTest {

    private IrisSessionRepository irisSessionRepository;

    private IrisMessageService irisMessageService;

    private IrisMessageRepository irisMessageRepository;

    private IrisChatWebsocketService irisChatWebsocketService;

    private LLMTokenUsageService llmTokenUsageService;

    private PyrisJobService pyrisJobService;

    private UserTestRepository userRepository;

    private ExerciseTestRepository exerciseRepository;

    private AuthorizationCheckService authorizationCheckService;

    private IrisChatSessionService irisChatSessionService;

    @BeforeEach
    void setUp() {
        irisSessionRepository = mock(IrisSessionRepository.class);
        irisMessageService = mock(IrisMessageService.class);
        irisMessageRepository = mock(IrisMessageRepository.class);
        irisChatWebsocketService = mock(IrisChatWebsocketService.class);
        llmTokenUsageService = mock(LLMTokenUsageService.class);
        pyrisJobService = mock(PyrisJobService.class);
        userRepository = mock(UserTestRepository.class);
        exerciseRepository = mock(ExerciseTestRepository.class);
        authorizationCheckService = mock(AuthorizationCheckService.class);

        irisChatSessionService = new IrisChatSessionService(irisMessageService, irisMessageRepository, llmTokenUsageService, mock(IrisSettingsService.class),
                irisChatWebsocketService, authorizationCheckService, irisSessionRepository, mock(IrisChatSessionRepository.class),
                mock(ProgrammingExerciseStudentParticipationRepository.class), mock(ProgrammingSubmissionRepository.class), mock(IrisRateLimitService.class),
                JsonObjectMapper.get(), exerciseRepository, mock(SubmissionRepository.class), mock(CourseRepository.class), Optional.<LectureRepositoryApi>empty(),
                mock(IrisCitationService.class), mock(MessageSource.class), mock(IrisChatPipelineExecutionService.class), pyrisJobService, mock(UserAiPreferenceService.class),
                new IrisProactiveProperties(), userRepository, mock(CourseNotificationService.class), mock(IrisSessionPresenceService.class));
    }

    @Test
    void duplicateResultStatusUpdatesCreateAndEmitAnswerOnlyOnce() throws Exception {
        var session = new IrisChatSession();
        session.setId(2L);
        session.setUserId(5L);
        session.setCourseId(1L);
        when(irisSessionRepository.findByIdWithMessagesAndContents(2L)).thenReturn(session);

        var initialJob = new ChatJob("run-1", 1L, 2L, 3L, null, null, null);
        var jobMapEntry = new AtomicReference<PyrisJob>(initialJob);
        var jobLock = new ReentrantLock();
        when(pyrisJobService.getJob("run-1")).thenAnswer(invocation -> jobMapEntry.get());
        when(pyrisJobService.runWithJobLock(eq("run-1"), any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Supplier<?> supplier = invocation.getArgument(1, Supplier.class);
            jobLock.lock();
            try {
                return supplier.get();
            }
            finally {
                jobLock.unlock();
            }
        });
        doAnswer(invocation -> {
            var job = invocation.getArgument(0, PyrisJob.class);
            jobMapEntry.set(job);
            return null;
        }).when(pyrisJobService).updateJob(any(PyrisJob.class));

        var firstSaveStarted = new CountDownLatch(1);
        var releaseFirstSave = new CountDownLatch(1);
        when(irisMessageService.saveMessage(any(IrisMessage.class), eq(session), eq(IrisMessageSender.LLM))).thenAnswer(invocation -> {
            firstSaveStarted.countDown();
            assertThat(releaseFirstSave.await(2, TimeUnit.SECONDS)).isTrue();
            var message = invocation.getArgument(0, IrisMessage.class);
            message.setId(100L);
            return message;
        });

        var tokens = List.of(new LLMRequest("gpt-test", 10, 20, "IRIS_CHAT_TEST"));
        var trace = new LLMTokenUsageTrace();
        trace.setId(200L);
        when(llmTokenUsageService.saveLLMTokenUsage(eq(tokens), eq(LLMServiceType.IRIS), any())).thenReturn(trace);

        var statusUpdate = new PyrisChatStatusUpdateDTO("answer", PyrisRunState.RUNNING, null, "Locked title", List.of("suggestion"), tokens);

        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> irisChatSessionService.handleStatusUpdate(initialJob, statusUpdate));
            assertThat(firstSaveStarted.await(2, TimeUnit.SECONDS)).isTrue();
            var second = executor.submit(() -> irisChatSessionService.handleStatusUpdate(initialJob, statusUpdate));
            releaseFirstSave.countDown();

            var firstResult = first.get(2, TimeUnit.SECONDS);
            var secondResult = second.get(2, TimeUnit.SECONDS);

            assertThat(firstResult.assistantMessageId()).isEqualTo(100L);
            assertThat(secondResult.assistantMessageId()).isEqualTo(100L);
            assertThat(jobMapEntry.get()).isInstanceOfSatisfying(ChatJob.class, job -> {
                assertThat(job.assistantMessageId()).isEqualTo(100L);
                assertThat(job.traceId()).isEqualTo(200L);
            });
        }
        finally {
            executor.shutdownNow();
        }

        verify(irisMessageService, times(1)).saveMessage(any(IrisMessage.class), eq(session), eq(IrisMessageSender.LLM));
        verify(irisChatWebsocketService, times(1)).sendMessage(eq(session), any(IrisMessage.class), eq(PyrisRunState.RUNNING), isNull(), eq("Locked title"), anyList(), eq("run-1"),
                isNull(), isNull(), isNull());
        verify(llmTokenUsageService, times(1)).saveLLMTokenUsage(eq(tokens), eq(LLMServiceType.IRIS), any());
        verify(llmTokenUsageService, never()).appendRequestsToTrace(anyList(), any());

        verify(irisChatWebsocketService, times(1)).sendStatusUpdate(eq(session), eq("run-1"), eq(PyrisRunState.RUNNING), isNull(), eq("Locked title"), eq(List.of("suggestion")),
                eq(tokens), isNull(), isNull());
        // The duplicate update only repeats the status; it does not touch the stored message again.
        verify(irisMessageRepository, never()).save(any(IrisMessage.class));
        assertThat(session.getTitle()).isEqualTo("Locked title");
    }

    @Test
    void resultStatusUpdatePersistsActivityTrailOnAssistantMessage() {
        var session = new IrisChatSession();
        session.setId(2L);
        session.setUserId(5L);
        session.setCourseId(1L);
        when(irisSessionRepository.findByIdWithMessagesAndContents(2L)).thenReturn(session);

        var job = new ChatJob("run-1", 1L, 2L, 3L, null, null, null);
        when(pyrisJobService.getJob("run-1")).thenReturn(job);
        when(pyrisJobService.runWithJobLock(eq("run-1"), any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Supplier<?> supplier = invocation.getArgument(1, Supplier.class);
            return supplier.get();
        });
        when(irisMessageService.saveMessage(any(IrisMessage.class), eq(session), eq(IrisMessageSender.LLM))).thenAnswer(invocation -> {
            var message = invocation.getArgument(0, IrisMessage.class);
            message.setId(101L);
            return message;
        });

        var activity = new PyrisActivityDTO("activity-1", PyrisActivityKind.TOOL, "lecture_content_retrieval", PyrisActivityState.FINISHED, "Lecture 1", "2 chunks", 120L);
        var statusUpdate = new PyrisChatStatusUpdateDTO("answer", PyrisRunState.FINISHED, null, null, null, null, null, null, List.of(activity), 3);

        var updatedJob = irisChatSessionService.handleStatusUpdate(job, statusUpdate);

        var messageCaptor = ArgumentCaptor.forClass(IrisMessage.class);
        verify(irisMessageService).saveMessage(messageCaptor.capture(), eq(session), eq(IrisMessageSender.LLM));
        var savedMessage = messageCaptor.getValue();
        assertThat(savedMessage.getToolActivity()).containsExactly(activity);
        assertThat(IrisMessageResponseDTO.of(savedMessage).activities()).containsExactly(activity);
        assertThat(updatedJob.assistantMessageId()).isEqualTo(101L);
        verify(irisChatWebsocketService).sendMessage(eq(session), eq(savedMessage), eq(PyrisRunState.RUNNING), isNull(), isNull(), anyList(), eq("run-1"), eq(List.of(activity)),
                eq(3), isNull());
    }

    @Test
    void intermediateResultPersistsOnlyForAnActiveJobWithoutClaimingTheFinalAnswer() {
        var session = new IrisChatSession();
        session.setId(2L);
        session.setUserId(5L);
        session.setCourseId(1L);
        when(irisSessionRepository.findByIdWithMessagesAndContents(2L)).thenReturn(session);

        var job = new ChatJob("run-1", 1L, 2L, 3L, null, null, null);
        when(pyrisJobService.getJob("run-1")).thenReturn(job);
        when(pyrisJobService.runWithJobLock(eq("run-1"), any())).thenAnswer(invocation -> invocation.<Supplier<?>>getArgument(1).get());
        when(irisMessageService.saveMessage(any(IrisMessage.class), eq(session), eq(IrisMessageSender.LLM))).thenAnswer(invocation -> {
            var message = invocation.getArgument(0, IrisMessage.class);
            message.setId(102L);
            return message;
        });

        var activity = new PyrisActivityDTO("activity-1", PyrisActivityKind.TOOL, "lecture_content_retrieval", PyrisActivityState.RUNNING, "Lecture 1", null, null);
        var statusUpdate = new PyrisChatStatusUpdateDTO("Let me check first", PyrisRunState.RUNNING, null, null, null, null, null, null, List.of(activity), 3, false);

        var updatedJob = irisChatSessionService.handleStatusUpdate(job, statusUpdate);

        assertThat(updatedJob).isSameAs(job);
        verify(pyrisJobService, never()).updateJob(any(PyrisJob.class));

        var messageCaptor = ArgumentCaptor.forClass(IrisMessage.class);
        verify(irisMessageService).saveMessage(messageCaptor.capture(), eq(session), eq(IrisMessageSender.LLM));
        var savedMessage = messageCaptor.getValue();
        assertThat(savedMessage.getIntermediate()).isTrue();
        assertThat(savedMessage.getToolActivity()).isNull();
        assertThat(IrisMessageResponseDTO.of(savedMessage).finalResult()).isFalse();

        verify(irisChatWebsocketService).sendMessage(eq(session), eq(savedMessage), eq(PyrisRunState.RUNNING), isNull(), isNull(), anyList(), eq("run-1"), isNull(), isNull(),
                eq(false));
    }

    @Test
    void intermediateResultFromAnInvalidatedJobIsNotSaved() {
        var session = new IrisChatSession();
        session.setId(2L);
        when(irisSessionRepository.findByIdWithMessagesAndContents(2L)).thenReturn(session);
        when(pyrisJobService.runWithJobLock(eq("run-1"), any())).thenAnswer(invocation -> invocation.<Supplier<?>>getArgument(1).get());

        var job = new ChatJob("run-1", 1L, 2L, 3L, null, null, null);
        var statusUpdate = new PyrisChatStatusUpdateDTO("Late intermediate reply", PyrisRunState.RUNNING, null, null, null, null, null, null, null, null, false);

        irisChatSessionService.handleStatusUpdate(job, statusUpdate);

        verify(irisMessageService, never()).saveMessage(any(), any(), any());
    }

    @Test
    void intermediateResultStoresTheStepsThatRanBeforeIt() {
        var session = new IrisChatSession();
        session.setId(2L);
        session.setUserId(5L);
        session.setCourseId(1L);
        when(irisSessionRepository.findByIdWithMessagesAndContents(2L)).thenReturn(session);

        var job = new ChatJob("run-1", 1L, 2L, 3L, null, null, null);
        when(pyrisJobService.getJob("run-1")).thenReturn(job);
        when(pyrisJobService.runWithJobLock(eq("run-1"), any())).thenAnswer(invocation -> invocation.<Supplier<?>>getArgument(1).get());
        when(irisMessageService.saveMessage(any(IrisMessage.class), eq(session), eq(IrisMessageSender.LLM))).thenAnswer(invocation -> invocation.getArgument(0, IrisMessage.class));

        var step = new PyrisActivityDTO("act-1", PyrisActivityKind.TOOL, "list_exercises", PyrisActivityState.FINISHED, null, null, 80L);
        var statusUpdate = new PyrisChatStatusUpdateDTO("Let me switch over", PyrisRunState.RUNNING, null, null, null, null, null, null, null, null, false, null, null,
                List.of(step));

        irisChatSessionService.handleStatusUpdate(job, statusUpdate);

        var messageCaptor = ArgumentCaptor.forClass(IrisMessage.class);
        verify(irisMessageService).saveMessage(messageCaptor.capture(), eq(session), eq(IrisMessageSender.LLM));
        var savedMessage = messageCaptor.getValue();
        assertThat(savedMessage.getIntermediate()).isTrue();
        assertThat(savedMessage.getToolActivity()).containsExactly(step);
        assertThat(IrisMessageResponseDTO.of(savedMessage).activities()).containsExactly(step);
    }

    @Test
    void finalResultWithAnEmptyStepListStoresNoSteps() {
        var session = new IrisChatSession();
        session.setId(2L);
        session.setUserId(5L);
        session.setCourseId(1L);
        when(irisSessionRepository.findByIdWithMessagesAndContents(2L)).thenReturn(session);

        var job = new ChatJob("run-1", 1L, 2L, 3L, null, null, null);
        when(pyrisJobService.getJob("run-1")).thenReturn(job);
        when(pyrisJobService.runWithJobLock(eq("run-1"), any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Supplier<?> supplier = invocation.getArgument(1, Supplier.class);
            return supplier.get();
        });
        when(irisMessageService.saveMessage(any(IrisMessage.class), eq(session), eq(IrisMessageSender.LLM))).thenAnswer(invocation -> {
            var message = invocation.getArgument(0, IrisMessage.class);
            message.setId(104L);
            return message;
        });

        // Every step already shows on an interim message: an empty list is not "missing", so the whole run must not be stored again.
        var step = new PyrisActivityDTO("act-1", PyrisActivityKind.TOOL, "list_exercises", PyrisActivityState.FINISHED, null, null, 80L);
        var statusUpdate = new PyrisChatStatusUpdateDTO("answer", PyrisRunState.RUNNING, null, null, null, null, null, null, List.of(step), 2, true, null, null, List.of());

        irisChatSessionService.handleStatusUpdate(job, statusUpdate);

        var messageCaptor = ArgumentCaptor.forClass(IrisMessage.class);
        verify(irisMessageService).saveMessage(messageCaptor.capture(), eq(session), eq(IrisMessageSender.LLM));
        assertThat(messageCaptor.getValue().getToolActivity()).isNull();
    }

    @Test
    void finalResultStoresOnlyTheStepsNoInterimMessageShows() {
        var session = new IrisChatSession();
        session.setId(2L);
        session.setUserId(5L);
        session.setCourseId(1L);
        when(irisSessionRepository.findByIdWithMessagesAndContents(2L)).thenReturn(session);

        var job = new ChatJob("run-1", 1L, 2L, 3L, null, null, null);
        when(pyrisJobService.getJob("run-1")).thenReturn(job);
        when(pyrisJobService.runWithJobLock(eq("run-1"), any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Supplier<?> supplier = invocation.getArgument(1, Supplier.class);
            return supplier.get();
        });
        when(irisMessageService.saveMessage(any(IrisMessage.class), eq(session), eq(IrisMessageSender.LLM))).thenAnswer(invocation -> {
            var message = invocation.getArgument(0, IrisMessage.class);
            message.setId(103L);
            return message;
        });

        var earlierStep = new PyrisActivityDTO("act-1", PyrisActivityKind.TOOL, "list_exercises", PyrisActivityState.FINISHED, null, null, 80L);
        var laterStep = new PyrisActivityDTO("act-2", PyrisActivityKind.TOOL, "get_problem_statement", PyrisActivityState.FINISHED, null, null, 90L);
        var wholeRun = List.of(earlierStep, laterStep);
        var statusUpdate = new PyrisChatStatusUpdateDTO("answer", PyrisRunState.RUNNING, null, null, null, null, null, null, wholeRun, 4, true, null, null, List.of(laterStep));

        irisChatSessionService.handleStatusUpdate(job, statusUpdate);

        var messageCaptor = ArgumentCaptor.forClass(IrisMessage.class);
        verify(irisMessageService).saveMessage(messageCaptor.capture(), eq(session), eq(IrisMessageSender.LLM));
        var savedMessage = messageCaptor.getValue();
        assertThat(savedMessage.getToolActivity()).containsExactly(laterStep);
        // The live view still gets the whole run.
        verify(irisChatWebsocketService).sendMessage(eq(session), eq(savedMessage), eq(PyrisRunState.RUNNING), isNull(), isNull(), anyList(), eq("run-1"), eq(wholeRun), eq(4),
                isNull());
    }

    /** The choice is stored for the offer the reply names, even when another message landed between the offer and the reply; a recognized request is marked. */
    @Test
    void choiceTheAnswerCarriedOutIsStoredForTheOfferTheReplyNames() {
        var session = new IrisChatSession();
        session.setId(2L);
        session.setUserId(5L);
        session.setCourseId(1L);
        session.setMode(IrisChatMode.TEXT_EXERCISE_CHAT);
        session.setEntityId(9L);
        when(irisSessionRepository.findByIdWithMessagesAndContents(2L)).thenReturn(session);
        var job = new ChatJob("run-1", 1L, 2L, 3L, null, 11L, null);
        stubJobLock(job);
        var offer = new IrisMessage();
        offer.setId(10L);
        offer.setSender(IrisMessageSender.LLM);
        offer.addContent(solutionOffer(IrisChatMode.PROGRAMMING_EXERCISE_CHAT, 3L, List.of(IrisSolutionChoice.TRY_MYSELF, IrisSolutionChoice.SHOW_SOLUTION)));
        // A late answer of another run landed between the offer and the reply.
        var between = new IrisMessage();
        between.setId(13L);
        between.setSender(IrisMessageSender.LLM);
        var reply = new IrisMessage();
        reply.setId(11L);
        reply.setSender(IrisMessageSender.USER);
        var openOffer = de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO.in(offer).orElseThrow();
        var response = new de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferResponseDTO(de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionResponseVia.TEXT, null,
                java.time.ZonedDateTime.now(), 11L, null);
        openOffer.withResponse(response).replaceIn(offer);
        var storedResponse = de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO.in(offer).orElseThrow().response();
        session.setMessages(new ArrayList<>(List.of(offer, between, reply)));
        when(irisMessageService.saveMessage(any(IrisMessage.class), eq(session), eq(IrisMessageSender.LLM))).thenAnswer(invocation -> {
            var message = invocation.getArgument(0, IrisMessage.class);
            message.setId(12L);
            return message;
        });
        var statusUpdate = new PyrisChatStatusUpdateDTO("Here is the solution.", PyrisRunState.RUNNING, null, null, null, null, null, null, null, null, true, null, null, null,
                null, de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome.SHOW_SOLUTION,
                new IrisSolutionRequestDTO(IrisSolutionRequestDTO.TYPE, IrisChatMode.PROGRAMMING_EXERCISE_CHAT, 3L, IrisSolutionRequestStatus.DETECTED));

        irisChatSessionService.handleStatusUpdate(job, statusUpdate);

        var messageCaptor = ArgumentCaptor.forClass(IrisMessage.class);
        verify(irisMessageService).saveMessage(messageCaptor.capture(), eq(session), eq(IrisMessageSender.LLM));
        var markers = messageCaptor.getValue().getContent().stream().filter(content -> content instanceof IrisJsonMessageContent)
                .map(content -> ((IrisJsonMessageContent) content).getContentAsString().replaceAll("\\s", "")).toList();
        verify(irisSessionRepository).updateSolutionOfferResponse(2L, 10L, storedResponse,
                storedResponse.answeredBy(de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome.SHOW_SOLUTION, 12L));
        assertThat(markers).anyMatch(marker -> marker.contains("\"type\":\"solution-request\"") && marker.contains("\"chatMode\":\"PROGRAMMING_EXERCISE_CHAT\"")
                && marker.contains("\"entityId\":3") && marker.contains("\"status\":\"DETECTED\"") && !marker.contains("group"));
    }

    /** A failed run is invalidated before its clicked offer reopens, so a late result of that run cannot answer the offer a retry claims. */
    @Test
    void failedOrdinaryChatDoesNotReloadTheHistory() {
        var session = new IrisChatSession();
        session.setId(2L);
        session.setUserId(5L);
        when(irisSessionRepository.findById(2L)).thenReturn(Optional.of(session));
        var job = new ChatJob("run-1", 1L, 2L, 3L, null, 10L, null);
        irisChatSessionService.handleStatusUpdate(job, new PyrisChatStatusUpdateDTO(null, PyrisRunState.FAILED, null, null, null, null));
        verify(irisSessionRepository, never()).findByIdWithMessagesAndContents(2L);
    }

    @Test
    void failedRunIsInvalidatedBeforeItsOfferReopens() {
        var session = new IrisChatSession();
        session.setId(2L);
        session.setUserId(5L);
        when(irisSessionRepository.findById(2L)).thenReturn(Optional.of(session));
        var job = new ChatJob("run-1", 1L, 2L, 3L, null, 10L, null);
        stubJobLock(job);
        var offer = new IrisMessage();
        offer.setId(10L);
        offer.setSender(IrisMessageSender.LLM);
        offer.addContent(solutionOffer(IrisChatMode.PROGRAMMING_EXERCISE_CHAT, 3L, List.of(IrisSolutionChoice.TRY_MYSELF, IrisSolutionChoice.SHOW_SOLUTION)));
        var clicked = new de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferResponseDTO(de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionResponseVia.CLICK,
                de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome.SHOW_SOLUTION, java.time.ZonedDateTime.now(), null, null);
        de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO.in(offer).orElseThrow().withResponse(clicked).replaceIn(offer);
        var storedResponse = de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO.in(offer).orElseThrow().response();
        var current = new IrisChatSession();
        current.setId(2L);
        current.setMessages(new ArrayList<>(List.of(offer)));
        when(irisSessionRepository.findByIdWithMessagesAndContents(2L)).thenReturn(current);
        var statusUpdate = new PyrisChatStatusUpdateDTO(null, PyrisRunState.FAILED, null, null, null, null, null, null, null, null, null, null, null, null, null,
                de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome.UNCLASSIFIED, null);

        irisChatSessionService.handleStatusUpdate(job, statusUpdate);

        var order = inOrder(pyrisJobService, irisSessionRepository);
        order.verify(pyrisJobService).removeJob(job);
        order.verify(irisSessionRepository).updateSolutionOfferResponse(2L, 10L, storedResponse, null);
    }

    @Test
    void finalResultStatusUpdateWithSuggestedContextAppliesContextSwitchBeforeTheAnswer() {
        var session = contextSwitchSession();
        when(irisSessionRepository.findByIdWithMessagesAndContents(2L)).thenReturn(session);
        stubContextSwitchTargets();
        var marker = stubMarkerAndAnswerPersistence(session);

        var job = new ChatJob("run-1", 1L, 2L, 3L, null, null, null);
        stubJobLock(job);

        var suggestedContext = new PyrisSuggestedContextDTO(IrisChatMode.PROGRAMMING_EXERCISE_CHAT, 11L);
        var statusUpdate = new PyrisChatStatusUpdateDTO("answer", PyrisRunState.RUNNING, null, null, null, null, null, null, null, null, true, suggestedContext, null);

        irisChatSessionService.handleStatusUpdate(job, statusUpdate);

        assertThat(session.getMode()).isEqualTo(IrisChatMode.PROGRAMMING_EXERCISE_CHAT);
        assertThat(session.getEntityId()).isEqualTo(11L);
        verify(irisChatWebsocketService).sendMessage(eq(session), eq(marker), isNull(), isNull());

        // The CTXSWAP marker must precede the answer so the client renders the divider above it
        var inOrder = inOrder(irisSessionRepository, irisMessageService);
        inOrder.verify(irisSessionRepository).switchContextAndAppendMarker(2L, IrisChatMode.PROGRAMMING_EXERCISE_CHAT, 11L, 1L, "Sorting");
        inOrder.verify(irisMessageService).saveMessage(any(IrisMessage.class), eq(session), eq(IrisMessageSender.LLM));
    }

    @Test
    void invalidSuggestedContextIsIgnoredWithoutFailingTheStatusUpdate() {
        var session = contextSwitchSession();
        when(irisSessionRepository.findByIdWithMessagesAndContents(2L)).thenReturn(session);
        stubMarkerAndAnswerPersistence(session);

        var user = new User();
        user.setId(5L);
        when(userRepository.findByIdWithCourseRolesAndAuthoritiesElseThrow(5L)).thenReturn(user);
        when(exerciseRepository.findByIdElseThrow(999L)).thenThrow(new EntityNotFoundException("Exercise", 999L));

        var job = new ChatJob("run-1", 1L, 2L, 3L, null, null, null);
        stubJobLock(job);

        var suggestedContext = new PyrisSuggestedContextDTO(IrisChatMode.PROGRAMMING_EXERCISE_CHAT, 999L);
        var statusUpdate = new PyrisChatStatusUpdateDTO("answer", PyrisRunState.RUNNING, null, null, null, null, null, null, null, null, true, suggestedContext, null);

        irisChatSessionService.handleStatusUpdate(job, statusUpdate);

        assertThat(session.getMode()).isEqualTo(IrisChatMode.COURSE_CHAT);
        assertThat(session.getEntityId()).isEqualTo(1L);
        verify(irisSessionRepository, never()).switchContextAndAppendMarker(anyLong(), any(IrisChatMode.class), anyLong(), anyLong(), any());
        // The answer still reaches the student
        verify(irisMessageService).saveMessage(any(IrisMessage.class), eq(session), eq(IrisMessageSender.LLM));
    }

    @Test
    void suggestedContextOnAStatusOnlyUpdateDoesNotSwitchTheContext() {
        var session = contextSwitchSession();
        when(irisSessionRepository.findById(2L)).thenReturn(Optional.of(session));
        stubContextSwitchTargets();

        var job = new ChatJob("run-1", 1L, 2L, 3L, null, null, null);
        var suggestedContext = new PyrisSuggestedContextDTO(IrisChatMode.PROGRAMMING_EXERCISE_CHAT, 11L);
        var statusUpdate = new PyrisChatStatusUpdateDTO(null, PyrisRunState.RUNNING, null, null, null, null, null, null, null, null, null, suggestedContext, null);

        irisChatSessionService.handleStatusUpdate(job, statusUpdate);

        assertThat(session.getMode()).isEqualTo(IrisChatMode.COURSE_CHAT);
        assertThat(session.getEntityId()).isEqualTo(1L);
        verify(irisSessionRepository, never()).switchContextAndAppendMarker(anyLong(), any(IrisChatMode.class), anyLong(), anyLong(), any());
    }

    @Test
    void suggestedContextOnAnIntermediateResultDoesNotSwitchTheContext() {
        var session = contextSwitchSession();
        when(irisSessionRepository.findByIdWithMessagesAndContents(2L)).thenReturn(session);
        stubContextSwitchTargets();
        stubMarkerAndAnswerPersistence(session);

        var job = new ChatJob("run-1", 1L, 2L, 3L, null, null, null);
        var suggestedContext = new PyrisSuggestedContextDTO(IrisChatMode.PROGRAMMING_EXERCISE_CHAT, 11L);
        var statusUpdate = new PyrisChatStatusUpdateDTO("Let me check first", PyrisRunState.RUNNING, null, null, null, null, null, null, null, null, false, suggestedContext, null);

        irisChatSessionService.handleStatusUpdate(job, statusUpdate);

        assertThat(session.getMode()).isEqualTo(IrisChatMode.COURSE_CHAT);
        assertThat(session.getEntityId()).isEqualTo(1L);
        verify(irisSessionRepository, never()).switchContextAndAppendMarker(anyLong(), any(IrisChatMode.class), anyLong(), anyLong(), any());
    }

    @Test
    void duplicateResultStatusUpdatesApplyTheSuggestedContextOnlyOnce() throws Exception {
        // Both deliveries load the session independently, so the redelivery works on a snapshot that
        // still carries the old context and would write a second marker without the duplicate guard
        var firstSnapshot = contextSwitchSession();
        var secondSnapshot = contextSwitchSession();
        when(irisSessionRepository.findByIdWithMessagesAndContents(2L)).thenReturn(firstSnapshot, secondSnapshot);
        stubContextSwitchTargets();
        stubMarker();

        var initialJob = new ChatJob("run-1", 1L, 2L, 3L, null, null, null);
        var jobMapEntry = new AtomicReference<PyrisJob>(initialJob);
        var jobLock = new ReentrantLock();
        when(pyrisJobService.getJob("run-1")).thenAnswer(invocation -> jobMapEntry.get());
        when(pyrisJobService.runWithJobLock(eq("run-1"), any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Supplier<?> supplier = invocation.getArgument(1, Supplier.class);
            jobLock.lock();
            try {
                return supplier.get();
            }
            finally {
                jobLock.unlock();
            }
        });
        doAnswer(invocation -> {
            jobMapEntry.set(invocation.getArgument(0, PyrisJob.class));
            return null;
        }).when(pyrisJobService).updateJob(any(PyrisJob.class));

        // The second delivery starts while the first one still holds the job lock
        var firstSaveStarted = new CountDownLatch(1);
        var releaseFirstSave = new CountDownLatch(1);
        when(irisMessageService.saveMessage(any(IrisMessage.class), any(IrisChatSession.class), eq(IrisMessageSender.LLM))).thenAnswer(invocation -> {
            firstSaveStarted.countDown();
            assertThat(releaseFirstSave.await(2, TimeUnit.SECONDS)).isTrue();
            var message = invocation.getArgument(0, IrisMessage.class);
            message.setId(100L);
            return message;
        });

        var suggestedContext = new PyrisSuggestedContextDTO(IrisChatMode.PROGRAMMING_EXERCISE_CHAT, 11L);
        var statusUpdate = new PyrisChatStatusUpdateDTO("answer", PyrisRunState.RUNNING, null, null, null, null, null, null, null, null, true, suggestedContext, null);

        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> irisChatSessionService.handleStatusUpdate(initialJob, statusUpdate));
            assertThat(firstSaveStarted.await(2, TimeUnit.SECONDS)).isTrue();
            var second = executor.submit(() -> irisChatSessionService.handleStatusUpdate(initialJob, statusUpdate));
            releaseFirstSave.countDown();

            first.get(2, TimeUnit.SECONDS);
            second.get(2, TimeUnit.SECONDS);
        }
        finally {
            executor.shutdownNow();
        }

        assertThat(firstSnapshot.getMode()).isEqualTo(IrisChatMode.PROGRAMMING_EXERCISE_CHAT);
        assertThat(firstSnapshot.getEntityId()).isEqualTo(11L);
        assertThat(secondSnapshot.getMode()).isEqualTo(IrisChatMode.COURSE_CHAT);
        verify(irisSessionRepository, times(1)).switchContextAndAppendMarker(anyLong(), any(IrisChatMode.class), anyLong(), anyLong(), any());
        verify(irisMessageService, times(1)).saveMessage(any(IrisMessage.class), any(IrisChatSession.class), eq(IrisMessageSender.LLM));
    }

    private IrisChatSession contextSwitchSession() {
        var session = new IrisChatSession();
        session.setId(2L);
        session.setUserId(5L);
        session.setCourseId(1L);
        session.setMode(IrisChatMode.COURSE_CHAT);
        session.setEntityId(1L);
        return session;
    }

    private void stubContextSwitchTargets() {
        var user = new User();
        user.setId(5L);
        when(userRepository.findByIdWithCourseRolesAndAuthoritiesElseThrow(5L)).thenReturn(user);

        var course = new Course();
        course.setId(1L);
        var exercise = new ProgrammingExercise();
        exercise.setId(11L);
        exercise.setTitle("Sorting");
        exercise.setCourse(course);
        when(exerciseRepository.findByIdElseThrow(11L)).thenReturn(exercise);
        // A student may switch the chat to an exercise that is released
        when(authorizationCheckService.isAllowedToSeeCourseExercise(exercise, user)).thenReturn(true);
    }

    private IrisMessage stubMarker() {
        var marker = new IrisMessage();
        marker.setId(300L);
        when(irisSessionRepository.switchContextAndAppendMarker(2L, IrisChatMode.PROGRAMMING_EXERCISE_CHAT, 11L, 1L, "Sorting")).thenReturn(marker);
        return marker;
    }

    private IrisMessage stubMarkerAndAnswerPersistence(IrisChatSession session) {
        var marker = stubMarker();
        when(irisMessageService.saveMessage(any(IrisMessage.class), eq(session), eq(IrisMessageSender.LLM))).thenAnswer(invocation -> {
            var message = invocation.getArgument(0, IrisMessage.class);
            message.setId(301L);
            return message;
        });
        return marker;
    }

    private void stubJobLock(ChatJob job) {
        when(pyrisJobService.getJob(job.jobId())).thenReturn(job);
        when(pyrisJobService.runWithJobLock(eq(job.jobId()), any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Supplier<?> supplier = invocation.getArgument(1, Supplier.class);
            return supplier.get();
        });
    }

    @Test
    void finishedUpdateStoresTheCompactionAsHiddenMessage() {
        var session = new IrisChatSession();
        session.setId(2L);
        session.setUserId(5L);
        session.setCourseId(1L);
        when(irisSessionRepository.findById(2L)).thenReturn(Optional.of(session));
        var job = new ChatJob("run-1", 1L, 2L, 3L, null, null, null);
        var statusUpdate = new PyrisChatStatusUpdateDTO(null, PyrisRunState.FINISHED, null, null, null, null, null, null, null, null, null, null,
                new PyrisCompactionDTO("- the student asked about heaps", 41L));

        irisChatSessionService.handleStatusUpdate(job, statusUpdate);

        var messageCaptor = ArgumentCaptor.forClass(IrisMessage.class);
        verify(irisMessageService).saveMessage(messageCaptor.capture(), eq(session), eq(IrisMessageSender.SUMMARY));
        var content = (IrisJsonMessageContent) messageCaptor.getValue().getContent().getFirst();
        assertThat(JsonObjectMapper.get().readTree(content.getContentAsString()).get("summary").asString()).isEqualTo("- the student asked about heaps");
        assertThat(JsonObjectMapper.get().readTree(content.getContentAsString()).get("coversThroughMessageId").asLong()).isEqualTo(41L);
        verify(irisChatWebsocketService, never()).sendMessage(any(), any(), any(), any());
    }

    @Test
    void updateWithoutCompactionStoresNoCompaction() {
        var session = new IrisChatSession();
        session.setId(2L);
        when(irisSessionRepository.findById(2L)).thenReturn(Optional.of(session));
        var job = new ChatJob("run-1", 1L, 2L, 3L, null, null, null);
        var statusUpdate = new PyrisChatStatusUpdateDTO(null, PyrisRunState.FINISHED, null, null, null, null);

        irisChatSessionService.handleStatusUpdate(job, statusUpdate);

        verify(irisMessageService, never()).saveMessage(any(), any(), eq(IrisMessageSender.SUMMARY));
    }
}
