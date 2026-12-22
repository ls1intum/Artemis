package de.tum.cit.aet.artemis.iris.service.session;

import static de.tum.cit.aet.artemis.iris.util.IrisMessageContentFactory.SOLUTION_CHOICES;
import static de.tum.cit.aet.artemis.iris.util.IrisMessageContentFactory.SUMMARY_CHOICES;
import static de.tum.cit.aet.artemis.iris.util.IrisMessageContentFactory.solutionOffer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOffer;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionResponseVia;
import de.tum.cit.aet.artemis.iris.domain.message.IrisTextMessageContent;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.domain.session.IrisTutorSuggestionSession;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisCourseSettings;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisPipelineVariant;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisSupportLevel;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionGroup;
import de.tum.cit.aet.artemis.iris.dto.IrisCombinedViewContextDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageContextDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSlidesContextDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferResponseDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisVideoContextDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisSessionRepository;
import de.tum.cit.aet.artemis.iris.service.pyris.PyrisDTOService;
import de.tum.cit.aet.artemis.iris.service.pyris.PyrisPipelineService;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.PyrisPipelineExecutionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.chat.PyrisChatPipelineExecutionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisProgrammingExerciseDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.job.ChatJob;
import de.tum.cit.aet.artemis.iris.service.solutionstudy.IrisSolutionStudyService;
import de.tum.cit.aet.artemis.lecture.api.LectureRepositoryApi;
import de.tum.cit.aet.artemis.lecture.domain.Attachment;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.SolutionStudyStatus;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingSubmissionRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import de.tum.cit.aet.artemis.text.api.TextRepositoryApi;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

class IrisChatPipelineContextTest {

    private IrisSessionRepository sessions;

    private CourseTestRepository courses;

    private LectureRepositoryApi lectures;

    private PyrisPipelineService pipelines;

    private ExerciseTestRepository exercises;

    private ProgrammingExerciseTestRepository programmingExercises;

    private PyrisDTOService dtoService;

    private AuthorizationCheckService authCheck;

    /** The course settings of every run. */
    private IrisCourseSettings settings;

    /** The group of the student in the study exercise (20); null for a student a tutor has not started. */
    private IrisSolutionGroup group;

    private IrisChatPipelineExecutionService service;

    private IrisChatSession session;

    private User user;

    private Course course;

    private TextRepositoryApi texts;

    @BeforeEach
    void setUp() {
        sessions = mock(IrisSessionRepository.class);
        courses = mock(CourseTestRepository.class);
        lectures = mock(LectureRepositoryApi.class);
        pipelines = mock(PyrisPipelineService.class);
        exercises = mock(ExerciseTestRepository.class);
        programmingExercises = mock(ProgrammingExerciseTestRepository.class);
        dtoService = mock(PyrisDTOService.class);
        authCheck = mock(AuthorizationCheckService.class);
        texts = mock(TextRepositoryApi.class);
        when(sessions.claimSolutionOffer(anyLong(), anyLong(), any())).thenAnswer(call -> {
            var message = session.getMessages().stream().filter(candidate -> candidate.getId().equals(call.getArgument(1))).findFirst().orElseThrow();
            return IrisSolutionOffer.locate(message).orElseThrow().respond(call.getArgument(2));
        });
        when(pipelines.executeChatPipeline(any(), any(), any(), any(), any(), any(), any())).thenReturn(true);
        settings = new IrisCourseSettings(true, null, IrisPipelineVariant.DEFAULT, IrisSupportLevel.MODERATE, null, null, null);
        group = IrisSolutionGroup.OFFER;
        var study = mock(IrisSolutionStudyService.class);
        when(study.groupOf(any(IrisChatSession.class))).thenAnswer(call -> call.<IrisChatSession>getArgument(0).getEntityId() == 20L ? group : null);
        service = new IrisChatPipelineExecutionService(sessions, courses, exercises, programmingExercises, mock(ProgrammingExerciseStudentParticipationRepository.class),
                mock(ProgrammingSubmissionRepository.class), mock(StudentParticipationRepository.class), Optional.of(texts), Optional.of(lectures), null, dtoService, pipelines,
                authCheck, study);
        course = new Course();
        course.setId(1L);
        user = new User();
        user.setId(2L);
        var lecture = new Lecture();
        lecture.setId(3L);
        lecture.setCourse(course);
        session = new IrisChatSession(lecture, user);
        session.setId(4L);
    }

    @Test
    void lectureContextRejectsUnknownAndMismatchingUnitsAndPreservesValidNestedContext() {
        when(sessions.findByIdWithMessagesAndContents(4L)).thenReturn(session);
        when(courses.findByIdElseThrow(1L)).thenReturn(course);
        when(pipelines.loadCourseWithParticipationOfStudent(1L, 2L)).thenReturn(course);
        var lecture = new Lecture();
        lecture.setId(3L);
        var text = new TextUnit();
        text.setId(5L);
        var video = new AttachmentVideoUnit();
        video.setId(6L);
        var attachment = new Attachment();
        attachment.setVersion(7);
        video.setAttachment(attachment);
        lecture.setLectureUnits(List.of(text, video));
        when(lectures.findByIdWithLectureUnitsElseThrow(3L)).thenReturn(lecture);
        var slides = new IrisSlidesContextDTO(5L, 1);
        var videoContext = new IrisVideoContextDTO(6L, 1.0);
        var onlySlides = new IrisCombinedViewContextDTO(slides, null);
        var onlyVideo = new IrisCombinedViewContextDTO(null, videoContext);
        var both = new IrisCombinedViewContextDTO(new IrisSlidesContextDTO(6L, 2), videoContext);
        List<IrisMessageContextDTO> context = List.of(slides, videoContext, onlySlides, onlyVideo, both, new IrisVideoContextDTO(99L, 0.0), new IrisSlidesContextDTO(99L, 1),
                new IrisCombinedViewContextDTO(null, null), new IrisCombinedViewContextDTO(slides, videoContext),
                new IrisCombinedViewContextDTO(new IrisSlidesContextDTO(99L, 1), null), new IrisCombinedViewContextDTO(null, new IrisVideoContextDTO(99L, 0.0)));
        service.execute(session, Optional.empty(), Optional.of(settings), Optional.empty(), Map.of(), context, "tab", null, null);
        var builder = ArgumentCaptor.forClass(PyrisPipelineService.ChatPipelineDTOBuilder.class);
        verify(pipelines).executeChatPipeline(any(), any(), any(), any(), any(), any(), builder.capture());
        var dto = builder.getValue().apply(new PyrisPipelineExecutionDTO(null), user, null);
        assertThat(dto.context()).containsExactly(slides, videoContext, onlySlides, onlyVideo, both);
        assertThat(dto.lectureUnitId()).isEqualTo(5L);
        assertThat(dto.lecture().units()).extracting(unit -> unit.attachmentVersion()).containsExactly(null, 7);
    }

    @Test
    void unreleasedLectureUnitsAreOnlyForwardedForStaff() {
        when(sessions.findByIdWithMessagesAndContents(4L)).thenReturn(session);
        when(courses.findByIdElseThrow(1L)).thenReturn(course);
        when(pipelines.loadCourseWithParticipationOfStudent(1L, 2L)).thenReturn(course);
        var lecture = new Lecture();
        lecture.setId(3L);
        var released = new TextUnit();
        released.setId(5L);
        released.setReleaseDate(ZonedDateTime.now().minusDays(1));
        var unreleased = new TextUnit();
        unreleased.setId(6L);
        unreleased.setReleaseDate(ZonedDateTime.now().plusDays(1));
        lecture.setLectureUnits(List.of(released, unreleased));
        when(lectures.findByIdWithLectureUnitsElseThrow(3L)).thenReturn(lecture);

        assertThat(runChatPipeline().lecture().units()).extracting(unit -> unit.lectureUnitId()).containsExactly(5L);

        when(authCheck.isAtLeastTeachingAssistantInCourse(course, user)).thenReturn(true);
        assertThat(runChatPipeline().lecture().units()).extracting(unit -> unit.lectureUnitId()).containsExactly(5L, 6L);
    }

    @Test
    void unreleasedExercisesAreOnlyForwardedForStaff() {
        when(sessions.findByIdWithMessagesAndContents(4L)).thenReturn(session);
        when(courses.findByIdElseThrow(1L)).thenReturn(course);
        var released = new TextExercise();
        released.setId(10L);
        released.setReleaseDate(ZonedDateTime.now().minusDays(1));
        var unreleased = new TextExercise();
        unreleased.setId(11L);
        unreleased.setReleaseDate(ZonedDateTime.now().plusDays(1));
        course.setExercises(new HashSet<>(Set.of(released, unreleased)));
        when(pipelines.loadCourseWithParticipationOfStudent(1L, 2L)).thenReturn(course);
        var lecture = new Lecture();
        lecture.setId(3L);
        lecture.setLectureUnits(List.of());
        when(lectures.findByIdWithLectureUnitsElseThrow(3L)).thenReturn(lecture);

        assertThat(runChatPipeline().course().exercises()).extracting(exercise -> exercise.id()).containsExactly(10L);
    }

    @Test
    void programmingExerciseChatDoesNotForwardRepositoryContents() {
        var exercise = new ProgrammingExercise();
        exercise.setId(20L);
        exercise.setCourse(course);
        var programmingSession = new IrisChatSession(exercise, user, IrisChatMode.PROGRAMMING_EXERCISE_CHAT);
        programmingSession.setId(4L);
        when(sessions.findByIdWithMessagesAndContents(4L)).thenReturn(programmingSession);
        when(courses.findByIdElseThrow(1L)).thenReturn(course);
        when(pipelines.loadCourseWithParticipationOfStudent(1L, 2L)).thenReturn(course);
        when(exercises.findByIdElseThrow(20L)).thenReturn(exercise);
        when(programmingExercises.findByIdWithTemplateAndSolutionParticipationElseThrow(20L)).thenReturn(exercise);
        when(dtoService.toPyrisProgrammingExerciseMetadataDTO(exercise))
                .thenReturn(new PyrisProgrammingExerciseDTO(20L, "title", null, Map.of(), Map.of(), Map.of(), "", null, null));

        service.execute(programmingSession, Optional.empty(), Optional.of(settings), Optional.empty(), Map.of(), List.of(), "tab", null, null);
        var builder = ArgumentCaptor.forClass(PyrisPipelineService.ChatPipelineDTOBuilder.class);
        verify(pipelines).executeChatPipeline(any(), any(), any(), any(), any(), any(), builder.capture());
        builder.getValue().apply(new PyrisPipelineExecutionDTO(null), user, null);

        verify(dtoService).toPyrisProgrammingExerciseMetadataDTO(exercise);
        verify(dtoService, never()).toPyrisProgrammingExerciseDTO(any());
    }

    /** The run of the latest student message, as the client starts it right after storing the message. */
    private PyrisChatPipelineExecutionDTO runChatPipeline() {
        var anchor = clickedChoice == null ? session.getMessages().reversed().stream().filter(message -> message.getSender() == IrisMessageSender.USER).findFirst()
                : session.getMessages().stream().filter(message -> Long.valueOf(10L).equals(message.getId())).findFirst();
        return runChatPipeline(Optional.empty(), anchor.orElse(null));
    }

    private PyrisChatPipelineExecutionDTO runChatPipeline(Optional<String> event, @Nullable IrisMessage userMessage) {
        service.execute(session, event, Optional.of(settings), Optional.empty(), Map.of(), List.of(), "tab", userMessage == null ? null : userMessage.getId(), clickedChoice);
        var builder = ArgumentCaptor.forClass(PyrisPipelineService.ChatPipelineDTOBuilder.class);
        verify(pipelines, atLeastOnce()).executeChatPipeline(any(), any(), any(), any(), any(), any(), builder.capture());
        return builder.getValue().apply(new PyrisPipelineExecutionDTO(null), user, null);
    }

    @Test
    void clickOnTheSolutionSendsTheChoiceAndOnlyTheProgrammingSolution() {
        var exercise = prepareProgrammingReferenceContext();
        appendClick(IrisSolutionChoice.SHOW_SOLUTION);
        var dto = runChatPipeline();
        assertThat(dto.solution().solutionGroup()).isEqualTo(IrisSolutionGroup.OFFER);
        assertThat(dto.solution().answeredOffer().choices()).isEqualTo(SOLUTION_CHOICES);
        assertThat(dto.solution().solutionChoice()).isEqualTo(IrisSolutionChoice.SHOW_SOLUTION);
        assertThat(JsonMapper.builder().build().writeValueAsString(dto)).contains("\"solutionGroup\":\"OFFER\"", "\"solutionChoice\":\"SHOW_SOLUTION\"")
                .doesNotContain("\"solution\":");
        var result = dto.programmingExercise();
        assertThat(result.solutionRepository()).containsEntry("Main.java", "INSTRUCTOR SOLUTION");
        assertThat(result.templateRepository()).isEmpty();
        assertThat(result.testRepository()).isEmpty();
        verify(dtoService).toPyrisProgrammingExerciseWithSolutionDTO(exercise);
        verify(dtoService, never()).toPyrisProgrammingExerciseDTO(any());
    }

    @Test
    void studentWithoutGroupGetsNoChoiceAndNoReference() {
        prepareProgrammingReferenceContext();
        appendTypedReply(SOLUTION_CHOICES);
        group = null;
        var dto = runChatPipeline();
        assertThat(dto.solution().solutionGroup()).isNull();
        assertThat(JsonMapper.builder().build().writeValueAsString(dto)).doesNotContain("solutionGroup");
        assertThat(dto.solution().answeredOffer()).isNull();
        assertThat(dto.solution().solutionChoice()).isNull();
        assertThat(dto.programmingExercise().solutionRepository()).isEmpty();
        verify(dtoService, never()).toPyrisProgrammingExerciseWithSolutionDTO(any());
    }

    @Test
    void rejectsClickOfAStudentInTheControlGroup() {
        prepareProgrammingReferenceContext();
        appendClick(IrisSolutionChoice.SHOW_SOLUTION);
        group = IrisSolutionGroup.CONTROL;
        assertThatThrownBy(this::runChatPipeline).hasMessageContaining("no longer available in this context");
        verify(dtoService, never()).toPyrisProgrammingExerciseWithSolutionDTO(any());
    }

    /**
     * The run after a push names the answer that delivered the solution of this exercise, as long as no summary offer followed it; only the offer group has one.
     */
    @ParameterizedTest
    @CsvSource({ "PENDING, true", "SUMMARY_OFFERED, false", "OTHER_EXERCISE, false", "CONTROL_GROUP, false" })
    void solutionAppliedRunNamesThePendingDeliveredSolution(String situation, boolean named) {
        prepareProgrammingReferenceContext();
        appendOffer(SOLUTION_CHOICES);
        if ("OTHER_EXERCISE".equals(situation)) {
            session.getMessages().getLast().setContent(new ArrayList<>(List.of(solutionOffer(session.getMode(), 99L, SOLUTION_CHOICES))));
        }
        session.getMessages().add(reply("Show me"));
        var solution = message(IrisMessageSender.LLM, "Here is the solution.");
        markAnswered(IrisSolutionChoice.SHOW_SOLUTION, solution);
        session.getMessages().add(solution);
        if ("SUMMARY_OFFERED".equals(situation)) {
            var acknowledgement = message(IrisMessageSender.LLM, "Your tests pass now.");
            acknowledgement.addContent(solutionOffer(session.getMode(), session.getEntityId(), SUMMARY_CHOICES));
            session.getMessages().add(acknowledgement);
        }
        if ("CONTROL_GROUP".equals(situation)) {
            group = IrisSolutionGroup.CONTROL;
        }
        if (named) {
            var dto = runChatPipeline(Optional.of(IrisSolutionWorkflow.SOLUTION_APPLIED_EVENT), null);
            assertThat(dto.solution().deliveredSolutionMessageId()).isEqualTo(solution.getId());
            assertThat(dto.programmingExercise().solutionRepository()).isEmpty();
        }
        else {
            service.execute(session, Optional.of(IrisSolutionWorkflow.SOLUTION_APPLIED_EVENT), Optional.of(settings), Optional.empty(), Map.of(), List.of());
            verify(pipelines, never()).executeChatPipeline(any(), any(), any(), any(), any(), any(), any());
        }
        session.getMessages().add(reply("Can you adapt this solution?"));
        assertThat(runChatPipeline().solution().deliveredSolutionMessageId()).isNull();
    }

    /** Every click but the one for the solution goes to Iris and keeps the reference back. */
    @ParameterizedTest
    @EnumSource(value = IrisSolutionChoice.class, names = { "TRY_MYSELF", "SUMMARIZE", "SKIP_SUMMARY" })
    void otherClicksWithholdTheProgrammingSolution(IrisSolutionChoice choice) {
        prepareProgrammingReferenceContext();
        appendClick(choice);
        var dto = runChatPipeline();
        assertThat(dto.solution().solutionChoice()).isEqualTo(choice);
        var result = dto.programmingExercise();
        assertThat(result.solutionRepository()).isEmpty();
        assertThat(result.templateRepository()).isEmpty();
        assertThat(result.testRepository()).isEmpty();
        verify(dtoService, never()).toPyrisProgrammingExerciseWithSolutionDTO(any());
        verify(dtoService, never()).toPyrisProgrammingExerciseDTO(any());
    }

    @ParameterizedTest
    @CsvSource({ "SOLUTION, true", "SOLUTION_THEN_HINT, true", "SUMMARY, true", "UNMARKED, false" })
    void typedRepliesWithholdTheReferenceUntilConfirmed(String offer, boolean answersOffer) {
        prepareProgrammingReferenceContext();
        if (!"UNMARKED".equals(offer)) {
            appendOffer("SUMMARY".equals(offer) ? SUMMARY_CHOICES : SOLUTION_CHOICES);
        }
        if ("SOLUTION_THEN_HINT".equals(offer)) {
            session.getMessages().add(message(IrisMessageSender.LLM, "Your tests still fail; start with the sort method."));
        }
        session.getMessages().add(reply("yes"));
        var result = runChatPipeline();
        assertThat(result.solution().answeredOffer() != null).isEqualTo(answersOffer);
        assertThat(JsonMapper.builder().build().writeValueAsString(result)).doesNotContain("reservedOfferId");
        assertThat(result.solution().solutionChoice()).isNull();
        assertThat(result.programmingExercise().solutionRepository()).isEmpty();
        verify(dtoService, never()).toPyrisProgrammingExerciseWithSolutionDTO(any());
        var job = new ChatJob("run", 1L, 4L, 20L, null, session.getMessages().getLast().getId(), null);
        if (offer.startsWith("SOLUTION")) {
            assertThat(service.referenceForTypedAcceptance(job)).containsEntry("Main.java", "INSTRUCTOR SOLUTION");
            group = IrisSolutionGroup.CONTROL;
        }
        assertThatThrownBy(() -> service.referenceForTypedAcceptance(job)).isInstanceOf(AccessForbiddenException.class);
    }

    @Test
    void aTypedReplyCanBeRetriedWhenRunPreparationThrows() {
        prepareProgrammingReferenceContext();
        appendOffer(SOLUTION_CHOICES);
        var offer = session.getMessages().getLast();
        var reply = reply("yes");
        session.getMessages().add(reply);
        when(pipelines.executeChatPipeline(any(), any(), any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("job registration failed"));

        assertThatThrownBy(() -> runChatPipeline(Optional.empty(), reply)).hasMessage("job registration failed");

        var response = IrisSolutionOffer.read(offer).orElseThrow().response();
        verify(sessions).releaseSolutionOffer(session.getId(), offer.getId(), response);
    }

    // The summary answer of a run still running during a switch can land after the marker, because the switch and the new message are stored one after the other.
    // A proactive message of Iris after the summary request does not end it.
    @ParameterizedTest
    @CsvSource({ "SUMMARIZE, , true", "SUMMARIZE, HINT_AFTER_RESPONSE, true", "SUMMARIZE, AFTER_RESPONSE, false", "SUMMARIZE, BEFORE_RESPONSE, false", "SKIP_SUMMARY, , false" })
    void messageAfterTheSummaryRequestExplainsTheSolutionUnlessTheContextSwitchedSince(IrisSolutionChoice answered, String between, boolean explains) {
        prepareProgrammingReferenceContext();
        appendOffer(SUMMARY_CHOICES);
        session.getMessages().add(message(IrisMessageSender.USER, "ok"));
        var answer = message(IrisMessageSender.LLM, "Then explain in your own words: why does it start at 1?");
        markAnswered(answered, answer);
        var marker = message(IrisMessageSender.CTXSWAP, "{\"transition\":\"switched\"}");
        if ("BEFORE_RESPONSE".equals(between)) {
            session.getMessages().add(marker);
        }
        session.getMessages().add(answer);
        if ("AFTER_RESPONSE".equals(between)) {
            session.getMessages().add(marker);
        }
        if ("HINT_AFTER_RESPONSE".equals(between)) {
            session.getMessages().add(message(IrisMessageSender.LLM, "Your tests pass now."));
        }
        session.getMessages().add(message(IrisMessageSender.USER, "The loop skips the first element."));
        var result = runChatPipeline();
        assertThat(result.solution().explainsSolution()).isEqualTo(explains);
        assertThat(result.solution().answeredOffer()).isNull();
        assertThat(result.programmingExercise().solutionRepository()).isEmpty();
    }

    @Test
    void rejectsSolutionClickForAnOfferFromThePreviousContext() {
        prepareProgrammingReferenceContext();
        appendClick(IrisSolutionChoice.SHOW_SOLUTION);
        var offer = session.getMessages().getLast();
        offer.setContent(new ArrayList<>(List.of(solutionOffer(session.getMode(), session.getEntityId() + 1, SOLUTION_CHOICES))));
        assertThatThrownBy(() -> runChatPipeline(Optional.empty(), offer)).hasMessageContaining("no longer available in this context");
    }

    @Test
    void eachOfTwoRepliesStoredBeforeTheirRunsIsAnsweredFromItsOwnMessageAndHistory() {
        prepareProgrammingReferenceContext();
        appendOffer(SOLUTION_CHOICES);
        var first = reply("yes");
        // A second tab answered the same offer before the first run read the session; it no longer followed the offer, so it is no reply.
        var second = message(IrisMessageSender.USER, "no, I'll try");
        session.getMessages().addAll(List.of(first, second));
        var firstRun = runChatPipeline(Optional.empty(), first);
        assertThat(firstRun.programmingExercise().solutionRepository()).isEmpty();
        assertThat(runChatPipeline(Optional.empty(), second).programmingExercise().solutionRepository()).isEmpty();
        // Each run sends the history through its own message, so Iris answers that message and never the other tab's.
        ArgumentCaptor<List<IrisMessage>> histories = ArgumentCaptor.captor();
        verify(dtoService, atLeastOnce()).toPyrisMessageDTOList(histories.capture());
        assertThat(histories.getAllValues()).extracting(List::getLast).containsExactly(first, second);
        // Each run's callback anchor is its own message, so the first answer completes its own reservation.
        var runs = inOrder(pipelines);
        runs.verify(pipelines).executeChatPipeline(any(), any(), any(), any(), any(), eq(first.getId()), any());
        runs.verify(pipelines).executeChatPipeline(any(), any(), any(), any(), any(), eq(second.getId()), any());
    }

    @Test
    void eventTriggeredRunNeverContinuesTheStudentsChoice() {
        prepareProgrammingReferenceContext();
        appendClick(IrisSolutionChoice.SHOW_SOLUTION);
        var result = runChatPipeline(Optional.of("build_failed"), session.getMessages().getLast());
        assertThat(result.solution().answeredOffer()).isNull();
        assertThat(result.solution().solutionChoice()).isNull();
        assertThat(result.programmingExercise().solutionRepository()).isEmpty();
        verify(dtoService, never()).toPyrisProgrammingExerciseWithSolutionDTO(any());
    }

    private ProgrammingExercise prepareProgrammingReferenceContext() {
        var exercise = new ProgrammingExercise();
        exercise.setId(20L);
        exercise.setSolutionStudyStatus(SolutionStudyStatus.ACTIVE);
        exercise.setCourse(course);
        session = new IrisChatSession(exercise, user, IrisChatMode.PROGRAMMING_EXERCISE_CHAT);
        session.setId(4L);
        when(sessions.findByIdWithMessagesAndContents(4L)).thenReturn(session);
        when(courses.findByIdElseThrow(1L)).thenReturn(course);
        when(pipelines.loadCourseWithParticipationOfStudent(1L, 2L)).thenReturn(course);
        when(exercises.findByIdElseThrow(20L)).thenReturn(exercise);
        when(programmingExercises.findByIdWithTemplateAndSolutionParticipationElseThrow(20L)).thenReturn(exercise);
        when(dtoService.toPyrisProgrammingExerciseMetadataDTO(exercise))
                .thenReturn(new PyrisProgrammingExerciseDTO(20L, "title", null, Map.of(), Map.of(), Map.of(), "task", null, null));
        when(dtoService.toPyrisProgrammingExerciseWithSolutionDTO(exercise))
                .thenReturn(new PyrisProgrammingExerciseDTO(20L, "title", null, Map.of(), Map.of("Main.java", "INSTRUCTOR SOLUTION"), Map.of(), "task", null, null));
        return exercise;
    }

    private @Nullable IrisSolutionChoice clickedChoice;

    /** Records the answer that carried out the choice on the existing offer. */
    private void markAnswered(IrisSolutionChoice choice, IrisMessage answer) {
        var message = session.getMessages().stream().filter(candidate -> java.util.Objects.equals(candidate.getId(), 10L)).findFirst().orElseThrow();
        IrisSolutionOffer.locate(message).orElseThrow()
                .respond(new IrisSolutionOfferResponseDTO(IrisSolutionResponseVia.CLICK, IrisSolutionOutcome.of(choice), java.time.ZonedDateTime.now(), null, answer.getId()));
    }

    private void appendClick(IrisSolutionChoice choice) {
        appendOffer(SOLUTION_CHOICES.contains(choice) ? SOLUTION_CHOICES : SUMMARY_CHOICES);
        clickedChoice = choice;
    }

    private void appendTypedReply(List<IrisSolutionChoice> choices) {
        appendOffer(choices);
        session.getMessages().add(reply("yes"));
    }

    /** A student message as stored right after the offer: marked as the reply to it. */
    private IrisMessage reply(String text) {
        return message(IrisMessageSender.USER, text);
    }

    private void appendOffer(List<IrisSolutionChoice> choices) {
        var offer = message(IrisMessageSender.LLM, "Trying it yourself is worth it here.");
        offer.setId(10L);
        offer.addContent(solutionOffer(session.getMode(), session.getEntityId(), choices));
        session.getMessages().add(offer);
    }

    private long nextMessageId = 100;

    private IrisMessage message(IrisMessageSender sender, String text) {
        var message = new IrisMessage();
        message.setId(nextMessageId++);
        message.setSender(sender);
        message.addContent(new IrisTextMessageContent(text));
        return message;
    }

    @Test
    void deletedOrWrongTypeSessionsFailBeforePipelineExecution() {
        assertThatThrownBy(() -> service.execute(session, Optional.empty(), Optional.empty(), Optional.empty(), Map.of(), List.of()))
                .isInstanceOf(de.tum.cit.aet.artemis.core.exception.EntityNotFoundException.class);
        when(sessions.findByIdWithMessagesAndContents(4L)).thenReturn(new IrisTutorSuggestionSession(7L, user));
        assertThatThrownBy(() -> service.execute(session, Optional.empty(), Optional.empty(), Optional.empty(), Map.of(), List.of())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Expected IrisChatSession");
        org.mockito.Mockito.verifyNoInteractions(pipelines);
    }
}
