package de.tum.cit.aet.artemis.iris.service.session;

import static de.tum.cit.aet.artemis.core.util.TimeUtil.toInstant;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.domain.session.IrisSession;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisCourseSettings;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionGroup;
import de.tum.cit.aet.artemis.iris.dto.IrisCombinedViewContextDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageContextDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSlidesContextDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisVideoContextDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisSessionRepository;
import de.tum.cit.aet.artemis.iris.service.pyris.PyrisDTOService;
import de.tum.cit.aet.artemis.iris.service.pyris.PyrisPipelineService;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.PyrisPipelineExecutionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.chat.PyrisChatPipelineExecutionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.chat.PyrisChatPipelineExecutionDTO.SolutionTurnDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisCourseDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisLectureDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisLectureUnitDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisProgrammingExerciseDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisSubmissionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisTextExerciseDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisUserDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.job.ChatJob;
import de.tum.cit.aet.artemis.iris.service.settings.IrisSettingsService;
import de.tum.cit.aet.artemis.iris.service.solutionstudy.IrisSolutionStudyService;
import de.tum.cit.aet.artemis.lecture.api.LectureRepositoryApi;
import de.tum.cit.aet.artemis.lecture.config.LectureApiNotPresentException;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.SolutionStudyStatus;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseChatDTO;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingSubmissionRepository;
import de.tum.cit.aet.artemis.text.api.TextApi;
import de.tum.cit.aet.artemis.text.api.TextRepositoryApi;
import de.tum.cit.aet.artemis.text.config.TextApiNotPresentException;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/**
 * Orchestrates execution of Iris chat pipelines. Reloads the full session state with messages,
 * validates Iris settings and exercise context, builds the mode-specific
 * {@link PyrisChatPipelineExecutionDTO}, and forwards execution to Pyris via
 * {@link PyrisPipelineService}.
 */
@Lazy
@Service
@Conditional(IrisEnabled.class)
public class IrisChatPipelineExecutionService {

    private static final Logger log = LoggerFactory.getLogger(IrisChatPipelineExecutionService.class);

    private final IrisSessionRepository irisSessionRepository;

    private final CourseRepository courseRepository;

    private final ExerciseRepository exerciseRepository;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final ProgrammingExerciseStudentParticipationRepository programmingExerciseStudentParticipationRepository;

    private final ProgrammingSubmissionRepository programmingSubmissionRepository;

    private final StudentParticipationRepository studentParticipationRepository;

    private final Optional<TextRepositoryApi> textRepositoryApi;

    private final Optional<LectureRepositoryApi> lectureRepositoryApi;

    private final IrisSettingsService irisSettingsService;

    private final PyrisDTOService pyrisDTOService;

    private final PyrisPipelineService pyrisPipelineService;

    private final AuthorizationCheckService authCheckService;

    private final IrisSolutionStudyService irisSolutionStudyService;

    public IrisChatPipelineExecutionService(IrisSessionRepository irisSessionRepository, CourseRepository courseRepository, ExerciseRepository exerciseRepository,
            ProgrammingExerciseRepository programmingExerciseRepository, ProgrammingExerciseStudentParticipationRepository programmingExerciseStudentParticipationRepository,
            ProgrammingSubmissionRepository programmingSubmissionRepository, StudentParticipationRepository studentParticipationRepository,
            Optional<TextRepositoryApi> textRepositoryApi, Optional<LectureRepositoryApi> lectureRepositoryApi, IrisSettingsService irisSettingsService,
            PyrisDTOService pyrisDTOService, PyrisPipelineService pyrisPipelineService, AuthorizationCheckService authCheckService,
            IrisSolutionStudyService irisSolutionStudyService) {
        this.irisSessionRepository = irisSessionRepository;
        this.courseRepository = courseRepository;
        this.exerciseRepository = exerciseRepository;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.programmingExerciseStudentParticipationRepository = programmingExerciseStudentParticipationRepository;
        this.programmingSubmissionRepository = programmingSubmissionRepository;
        this.studentParticipationRepository = studentParticipationRepository;
        this.textRepositoryApi = textRepositoryApi;
        this.lectureRepositoryApi = lectureRepositoryApi;
        this.irisSettingsService = irisSettingsService;
        this.pyrisDTOService = pyrisDTOService;
        this.pyrisPipelineService = pyrisPipelineService;
        this.authCheckService = authCheckService;
        this.irisSolutionStudyService = irisSolutionStudyService;
    }

    /**
     * Executes the Iris chat pipeline for the given session.
     * Reloads the session with messages, validates settings and exam context, then hands off to Pyris.
     *
     * @param session          the chat session whose id is used to reload the full session state
     * @param event            optional event type triggering the pipeline (e.g. build failure)
     * @param settings         optional pre-resolved course settings; otherwise loaded from the session's course
     * @param latestSubmission optional programming submission already resolved by the caller
     * @param uncommittedFiles uncommitted file changes from the client (empty map when not applicable)
     * @param context          list of context information (e.g. current page, video timestamp, fullscreen mode) sent to Pyris for contextual responses
     */
    public void execute(IrisChatSession session, Optional<String> event, Optional<IrisCourseSettings> settings, Optional<ProgrammingSubmission> latestSubmission,
            Map<String, String> uncommittedFiles, List<IrisMessageContextDTO> context) {
        execute(session, event, settings, latestSubmission, uncommittedFiles, context, null);
    }

    /**
     * Executes the Iris chat pipeline for a run started from a specific browser tab.
     *
     * @param session          the chat session whose id is used to reload the full session state
     * @param event            optional event type triggering the pipeline (e.g. build failure)
     * @param settings         optional pre-resolved course settings; otherwise loaded from the session's course
     * @param latestSubmission optional programming submission already resolved by the caller
     * @param uncommittedFiles uncommitted file changes from the client (empty map when not applicable)
     * @param context          list of context information (e.g. current page, video timestamp, fullscreen mode) sent to Pyris for contextual responses
     * @param trigger          the user message or clicked offer and the originating browser tab, or null for a run without either
     */
    public void execute(IrisChatSession session, Optional<String> event, Optional<IrisCourseSettings> settings, Optional<ProgrammingSubmission> latestSubmission,
            Map<String, String> uncommittedFiles, List<IrisMessageContextDTO> context, @Nullable IrisChatTrigger trigger) {
        IrisSession loadedSession = irisSessionRepository.findByIdWithMessagesAndContents(session.getId());
        if (loadedSession == null) {
            throw new EntityNotFoundException("IrisSession", session.getId());
        }
        if (!(loadedSession instanceof IrisChatSession reloaded)) {
            throw new IllegalStateException("Expected IrisChatSession for session id " + session.getId() + " but got " + loadedSession.getClass().getSimpleName());
        }
        boolean solutionReflection = event.filter(IrisSolutionWorkflow.SOLUTION_APPLIED_EVENT::equals).isPresent();
        if (solutionReflection && (session.getMode() != reloaded.getMode() || !Objects.equals(session.getEntityId(), reloaded.getEntityId()))) {
            return;
        }
        // A later send may already have switched context. Keep the authorized context of the
        // accepted request, and only reload its transcript. Events use the current session.
        var chatSession = trigger == null ? reloaded : session;
        var course = courseRepository.findByIdElseThrow(chatSession.getCourseId());
        var actualSettings = settings.orElseGet(() -> irisSettingsService.getSettingsForCourse(course));
        if (!actualSettings.enabled()) {
            throw new ConflictException("Iris is not enabled", "Iris", "irisDisabled");
        }

        // Use the same metadata for the exam guard and the pipeline. Only an accepted solution offer needs the solution participation.
        Optional<ProgrammingExerciseChatDTO> programmingMetadata = chatSession.getMode() == IrisChatMode.PROGRAMMING_EXERCISE_CHAT ? Optional.of(programmingExerciseRepository
                .findChatMetadataById(chatSession.getEntityId()).orElseThrow(() -> new EntityNotFoundException("ProgrammingExercise", chatSession.getEntityId())))
                : Optional.empty();
        if (programmingMetadata.map(metadata -> metadata.exerciseGroupId() != null).orElse(false)
                || (chatSession.getMode() == IrisChatMode.TEXT_EXERCISE_CHAT && exerciseRepository.findByIdElseThrow(chatSession.getEntityId()).isExamExercise())) {
            throw new ConflictException("Iris is not supported for exam exercises", "Iris", "irisExamExercise");
        }
        boolean activeStudy = programmingMetadata.map(metadata -> metadata.solutionStudyStatus() == SolutionStudyStatus.ACTIVE).orElse(false);
        IrisSolutionGroup group = activeStudy ? irisSolutionStudyService.groupOf(chatSession) : null;

        var history = reloaded.getMessages();
        // An event-triggered run answers no student message, so it never continues the solution workflow.
        int runMessage = trigger == null ? -1 : indexOf(history, trigger.messageId());
        var solutionTurn = IrisSolutionWorkflow.prepareTurn(chatSession, history, group, solutionReflection, runMessage, trigger == null ? null : trigger.solutionChoice(),
                irisSessionRepository);
        if (solutionReflection && solutionTurn.deliveredSolutionMessageId() == null) {
            return;
        }
        boolean accepted = false;
        try {
            var input = new ChatInput(trigger == null ? history : trigger.historyThroughMessage(history), programmingMetadata, latestSubmission, uncommittedFiles, context,
                    solutionTurn);
            accepted = pyrisPipelineService.executeChatPipeline(actualSettings.variant().jsonValue(), actualSettings.supportLevel().jsonValue(), chatSession, event, trigger,
                    (executionDto, user, pyrisUser) -> buildChatDTO(chatSession, executionDto, actualSettings.customInstructions(), course, user, pyrisUser, input));
        }
        finally {
            if (!accepted && solutionTurn.reservedOfferId() != null) {
                var response = solutionTurn.answeredOffer().response();
                irisSessionRepository.releaseSolutionOffer(chatSession.getId(), solutionTurn.reservedOfferId(), response);
            }
        }
        if (!accepted && solutionTurn.solutionChoice() != null) {
            throw new ConflictException("Iris could not answer the solution offer", "Iris", "irisSolutionRunFailed");
        }
    }

    private record ChatInput(List<IrisMessage> transcript, Optional<ProgrammingExerciseChatDTO> programmingMetadata, Optional<ProgrammingSubmission> latestSubmission,
            Map<String, String> uncommittedFiles, List<IrisMessageContextDTO> context, SolutionTurnDTO solutionTurn) {
    }

    /**
     * Build the chat payload from the accepted transcript and the mode-specific exercise or lecture data.
     */
    private PyrisChatPipelineExecutionDTO buildChatDTO(IrisChatSession session, PyrisPipelineExecutionDTO executionDto, String customInstructions, Course course, User user,
            PyrisUserDTO pyrisUser, ChatInput input) {
        var chatMode = session.getMode();
        var messages = pyrisDTOService.toPyrisMessageDTOList(input.transcript());
        boolean includeSolutionReference = input.solutionTurn().solutionChoice() == IrisSolutionChoice.SHOW_SOLUTION;

        // Base data shared across all chat modes (course chat is the baseline)
        long courseLoadStart = System.nanoTime();
        pyrisPipelineService.loadCourseWithParticipationOfStudent(course, session.getUserId());
        // Students are only told about what they can see: unreleased exercises, exams and lecture units stay out of the data sent to Pyris
        boolean isStaff = authCheckService.isAtLeastTeachingAssistantInCourse(course, user);
        if (!isStaff) {
            course.setExercises(course.getExercises().stream().filter(Exercise::isVisibleToStudents).collect(Collectors.toSet()));
            course.setExams(course.getExams().stream().filter(Exam::isVisibleToStudents).collect(Collectors.toSet()));
        }
        PyrisCourseDTO courseDto = PyrisCourseDTO.of(course);
        log.debug("Iris chat DTO base data loaded: course {} ms", (System.nanoTime() - courseLoadStart) / 1_000_000);

        // Mode-specific fields (additive on top of base data)
        PyrisProgrammingExerciseDTO programmingExercise = null;
        PyrisTextExerciseDTO textExercise = null;
        PyrisLectureDTO lectureDto = null;
        PyrisSubmissionDTO progSubmission = null;
        String textSubmission = null;
        Long lectureUnitId = null;
        // Lecture context (video/slides/fullscreen) is only valid for LECTURE_CHAT; other modes receive no context.
        List<IrisMessageContextDTO> safeContext = List.of();

        switch (chatMode) {
            case PROGRAMMING_EXERCISE_CHAT -> {
                var metadata = input.programmingMetadata().orElseThrow();
                // Only an explicit, context-bound choice unlocks the instructor solution. Template and test repositories stay home.
                programmingExercise = includeSolutionReference
                        ? pyrisDTOService
                                .toPyrisProgrammingExerciseWithSolutionDTO(programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(metadata.id()))
                        : new PyrisProgrammingExerciseDTO(metadata.id(), metadata.title(), metadata.programmingLanguage(), Map.of(), Map.of(), Map.of(),
                                metadata.problemStatement(), metadata.releaseDate() == null ? null : metadata.releaseDate().toInstant(),
                                metadata.dueDate() == null ? null : metadata.dueDate().toInstant());
                // Reload via the eager graph instead of trusting the caller-supplied entity: latestSubmission may be an event
                // payload handed off across a thread boundary (e.g. CompletableFuture.runAsync) with no Hibernate session,
                // so its lazy buildLogEntries/results associations would throw LazyInitializationException otherwise.
                var actualSubmission = input.latestSubmission().flatMap(s -> programmingSubmissionRepository.findWithEagerResultsAndFeedbacksAndBuildLogsById(s.getId()))
                        .or(() -> programmingExerciseStudentParticipationRepository
                                .findLatestSubmissionIdForStudent(metadata.id(), user.getId(), metadata.mode() == ExerciseMode.TEAM)
                                .flatMap(programmingSubmissionRepository::findWithEagerResultsAndFeedbacksAndBuildLogsById));
                progSubmission = actualSubmission.map(s -> pyrisDTOService.toPyrisSubmissionDTO(s, input.uncommittedFiles())).orElse(null);
            }
            case TEXT_EXERCISE_CHAT -> {
                var exercise = textRepositoryApi.orElseThrow(() -> new TextApiNotPresentException(TextApi.class)).findByIdElseThrow(session.getEntityId());
                textExercise = PyrisTextExerciseDTO.withoutExampleSolution(exercise);
                // TODO: Once we can receive client form data through the IrisMessageResource, we should use that instead of fetching the latest submission to get the text
                // Try practice participation (testRun=true) first, then fall back to graded participation (testRun=false)
                var participation = studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exercise.getId(), user.getId(), true)
                        .or(() -> studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exercise.getId(), user.getId(), false));
                var latest = participation.flatMap(p -> p.getSubmissions().stream().max(Comparator.comparingLong(Submission::getId))).orElse(null);
                textSubmission = latest instanceof TextSubmission ts ? ts.getText() : null;
            }
            case LECTURE_CHAT -> {
                var api = lectureRepositoryApi.orElseThrow(() -> new LectureApiNotPresentException(LectureRepositoryApi.class));
                var lecture = api.findByIdWithLectureUnitsElseThrow(session.getEntityId());
                Long courseId = course.getId();
                List<PyrisLectureUnitDTO> lectureUnits = lecture.getLectureUnits() == null ? List.of()
                        : lecture.getLectureUnits().stream().filter(unit -> isStaff || unit.isVisibleToStudents()).map(unit -> {
                            Integer attachmentVersion = null;
                            if (unit instanceof AttachmentVideoUnit attachmentUnit && attachmentUnit.getAttachment() != null
                                    && attachmentUnit.getAttachment().getVersion() != null) {
                                attachmentVersion = attachmentUnit.getAttachment().getVersion();
                            }
                            return new PyrisLectureUnitDTO(unit.getId(), courseId, lecture.getId(), toInstant(unit.getReleaseDate()), unit.getName(), attachmentVersion);
                        }).toList();
                lectureDto = new PyrisLectureDTO(lecture.getId(), lecture.getTitle(), lecture.getDescription(), lecture.getStartDate(), lecture.getEndDate(), lectureUnits);

                // Only forward context whose lectureUnitId belongs to this session's lecture.
                Set<Long> validUnitIds = lectureUnits.stream().map(PyrisLectureUnitDTO::lectureUnitId).collect(Collectors.toSet());
                safeContext = input.context().stream().filter(ctx -> switch (ctx) {
                    case IrisVideoContextDTO v -> validUnitIds.contains(v.lectureUnitId());
                    case IrisSlidesContextDTO s -> validUnitIds.contains(s.lectureUnitId());
                    case IrisCombinedViewContextDTO f -> isValidCombinedViewContext(f, validUnitIds);
                }).toList();
                lectureUnitId = safeContext.stream().filter(IrisCombinedViewContextDTO.class::isInstance).map(IrisCombinedViewContextDTO.class::cast)
                        .map(IrisCombinedViewContextDTO::lectureUnitId).findFirst().orElse(null);
            }
            case COURSE_CHAT -> {
                // All data already loaded in the base section above
            }
            default -> throw new IllegalArgumentException("IrisChatPipelineExecutionService does not support chat mode " + chatMode);
        }

        return new PyrisChatPipelineExecutionDTO(chatMode, messages, executionDto.settings(), session.getTitle(), pyrisUser, customInstructions, courseDto, programmingExercise,
                textExercise, lectureDto, lectureUnitId, progSubmission, textSubmission, safeContext.isEmpty() ? null : safeContext, input.solutionTurn());
    }

    /**
     * Pyris confirmed a typed acceptance. Only the run that reserved this exercise's open solution offer may fetch the reference.
     *
     * @param job the chat run that classified the reply
     * @return the files of the solution repository by path
     */
    public Map<String, String> referenceForTypedAcceptance(ChatJob job) {
        if (job.userMessageId() == null || !(irisSessionRepository.findByIdWithMessagesAndContents(job.sessionId()) instanceof IrisChatSession chat)
                || !Objects.equals(job.entityId(), chat.getEntityId()) || chat.getMode() != IrisChatMode.PROGRAMMING_EXERCISE_CHAT
                || irisSolutionStudyService.groupOf(chat) != IrisSolutionGroup.OFFER || !IrisSolutionWorkflow.awaitingTypedAcceptance(chat, job.userMessageId())) {
            throw new AccessForbiddenException("No pending solution offer for this run");
        }
        var exercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(chat.getEntityId());
        return pyrisDTOService.toPyrisProgrammingExerciseWithSolutionDTO(exercise).solutionRepository();
    }

    private static int indexOf(List<IrisMessage> messages, long id) {
        return IntStream.range(0, messages.size()).filter(index -> Objects.equals(messages.get(index).getId(), id)).findFirst().orElse(-1);
    }

    private boolean isValidCombinedViewContext(IrisCombinedViewContextDTO combinedViewContext, Set<Long> validUnitIds) {
        var slides = combinedViewContext.slides();
        var video = combinedViewContext.video();

        if (slides == null && video == null) {
            return false;
        }

        if (slides != null && !validUnitIds.contains(slides.lectureUnitId())) {
            return false;
        }
        if (video != null && !validUnitIds.contains(video.lectureUnitId())) {
            return false;
        }

        return slides == null || video == null || slides.lectureUnitId().equals(video.lectureUnitId());
    }
}
