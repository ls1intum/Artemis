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
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionGroup;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionResponseVia;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.domain.session.IrisSession;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisCourseSettings;
import de.tum.cit.aet.artemis.iris.dto.IrisCombinedViewContextDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageContextDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSlidesContextDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferResponseDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisVideoContextDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisSessionRepository;
import de.tum.cit.aet.artemis.iris.service.pyris.PyrisDTOService;
import de.tum.cit.aet.artemis.iris.service.pyris.PyrisPipelineService;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.PyrisPipelineExecutionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.chat.PyrisChatPipelineExecutionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisCourseDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisLectureDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisLectureUnitDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisProgrammingExerciseDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisSubmissionDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisTextExerciseDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisUserDTO;
import de.tum.cit.aet.artemis.iris.service.settings.IrisSettingsService;
import de.tum.cit.aet.artemis.lecture.api.LectureRepositoryApi;
import de.tum.cit.aet.artemis.lecture.config.LectureApiNotPresentException;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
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

    private final FeatureToggleService featureToggleService;

    public IrisChatPipelineExecutionService(IrisSessionRepository irisSessionRepository, CourseRepository courseRepository, ExerciseRepository exerciseRepository,
            ProgrammingExerciseRepository programmingExerciseRepository, ProgrammingExerciseStudentParticipationRepository programmingExerciseStudentParticipationRepository,
            ProgrammingSubmissionRepository programmingSubmissionRepository, StudentParticipationRepository studentParticipationRepository,
            Optional<TextRepositoryApi> textRepositoryApi, Optional<LectureRepositoryApi> lectureRepositoryApi, IrisSettingsService irisSettingsService,
            PyrisDTOService pyrisDTOService, PyrisPipelineService pyrisPipelineService, AuthorizationCheckService authCheckService, FeatureToggleService featureToggleService) {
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
        this.featureToggleService = featureToggleService;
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
        execute(session, event, settings, latestSubmission, uncommittedFiles, context, null, null, null);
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
     * @param clientId         identifies the browser tab that started the run, so a command Iris issues mid-pipeline is addressed back to that tab instead of all of the user's
     *                             tabs. Null for runs nobody is waiting in front of, such as the event-triggered ones.
     * @param userMessageId    the run's history anchor: the student message for a typed reply or the offer itself for a click; null for an event
     * @param solutionChoice   the validated choice for a click; null for a typed message or an event
     */
    public void execute(IrisChatSession session, Optional<String> event, Optional<IrisCourseSettings> settings, Optional<ProgrammingSubmission> latestSubmission,
            Map<String, String> uncommittedFiles, List<IrisMessageContextDTO> context, String clientId, @Nullable Long userMessageId, @Nullable IrisSolutionChoice solutionChoice) {
        execute(session, event, settings, latestSubmission, uncommittedFiles, context, clientId, userMessageId, solutionChoice, null);
    }

    /**
     * Executes the run after a successful build that checks whether the push applied the delivered solution.
     *
     * @param session       the chat session with the pending reflection
     * @param settings      the Iris settings of the course
     * @param submission    the submission of the push
     * @param fallbackEvent the legacy event Iris handles in the same run when the push did not apply the solution, or null
     */
    public void executeSolutionReflection(IrisChatSession session, IrisCourseSettings settings, ProgrammingSubmission submission, @Nullable String fallbackEvent) {
        execute(session, Optional.of(IrisSolutionWorkflow.SOLUTION_APPLIED_EVENT), Optional.of(settings), Optional.of(submission), Map.of(), List.of(), null, null, null,
                fallbackEvent);
    }

    private void execute(IrisChatSession session, Optional<String> event, Optional<IrisCourseSettings> settings, Optional<ProgrammingSubmission> latestSubmission,
            Map<String, String> uncommittedFiles, List<IrisMessageContextDTO> context, String clientId, @Nullable Long userMessageId, @Nullable IrisSolutionChoice solutionChoice,
            @Nullable String fallbackEvent) {
        IrisSession loadedSession = irisSessionRepository.findByIdWithMessagesAndContents(session.getId());
        if (loadedSession == null) {
            throw new EntityNotFoundException("IrisSession", session.getId());
        }
        if (!(loadedSession instanceof IrisChatSession chatSession)) {
            throw new IllegalStateException("Expected IrisChatSession for session id " + session.getId() + " but got " + loadedSession.getClass().getSimpleName());
        }
        boolean solutionReflection = event.filter(IrisSolutionWorkflow.SOLUTION_APPLIED_EVENT::equals).isPresent();
        if (solutionReflection && (session.getMode() != chatSession.getMode() || !Objects.equals(session.getEntityId(), chatSession.getEntityId()))) {
            return;
        }
        var course = courseRepository.findByIdElseThrow(chatSession.getCourseId());
        var actualSettings = settings.orElseGet(() -> irisSettingsService.getSettingsForCourse(course));
        if (!actualSettings.enabled()) {
            throw new ConflictException("Iris is not enabled", "Iris", "irisDisabled");
        }

        // Validate exam exercises
        if (chatSession.getMode() == IrisChatMode.PROGRAMMING_EXERCISE_CHAT || chatSession.getMode() == IrisChatMode.TEXT_EXERCISE_CHAT) {
            var exercise = exerciseRepository.findByIdElseThrow(chatSession.getEntityId());
            if (exercise.isExamExercise()) {
                throw new ConflictException("Iris is not supported for exam exercises", "Iris", "irisExamExercise");
            }
        }

        // A run answers its own message: it sees the history only through it, since another tab, a context switch or a late answer may have added messages since.
        // An event-triggered run answers no student message, so it sees the whole history and never continues the solution workflow.
        var runMessageId = event.isEmpty() ? userMessageId : null;
        int runMessage = runMessageId == null ? -1 : indexOf(chatSession.getMessages(), runMessageId);
        var history = runMessage < 0 ? chatSession.getMessages() : chatSession.getMessages().subList(0, runMessage + 1);
        boolean solutionChoiceEnabled = featureToggleService.isFeatureEnabled(Feature.IrisSolutionChoice);
        // The second toggle picks the group of the study; only the offer group has offers, replies and the steps after them.
        var group = !solutionChoiceEnabled ? null : featureToggleService.isFeatureEnabled(Feature.IrisSolutionOfferGroup) ? IrisSolutionGroup.OFFER : IrisSolutionGroup.CONTROL;
        // The run after a successful build checks whether the push applied the delivered solution; Iris compares the push with that answer.
        var deliveredSolutionMessageId = group == IrisSolutionGroup.OFFER && solutionReflection
                ? IrisSolutionWorkflow.pendingSolution(chatSession).map(IrisMessage::getId).orElse(null)
                : null;
        if (solutionReflection && deliveredSolutionMessageId == null) {
            return;
        }
        boolean contextSwitched = runMessage >= 0 && chatSession.getMessages().subList(runMessage + 1, chatSession.getMessages().size()).stream()
                .anyMatch(message -> message.getSender() == IrisMessageSender.CTXSWAP);
        boolean continuesWorkflow = group == IrisSolutionGroup.OFFER && runMessage >= 0 && !contextSwitched;
        var runChoice = continuesWorkflow ? solutionChoice : null;
        var answeredOffer = Optional.<IrisSolutionOfferDTO>empty();
        IrisMessage reservedOfferMessage = null;
        if (continuesWorkflow && runChoice != null) {
            answeredOffer = IrisSolutionOfferDTO.in(history.getLast()).filter(offer -> offer.isFor(chatSession.getMode(), chatSession.getEntityId()) && offer.offers(runChoice));
        }
        else if (continuesWorkflow) {
            var offerMessage = IrisSolutionWorkflow.offerForReply(history.subList(0, history.size() - 1), chatSession.getMode(), chatSession.getEntityId(), userMessageId);
            if (offerMessage.isPresent()) {
                var message = offerMessage.get();
                var response = new IrisSolutionOfferResponseDTO(IrisSolutionResponseVia.TEXT, null, history.getLast().getSentAt(), userMessageId, null);
                var claimed = irisSessionRepository.claimSolutionOffer(chatSession.getId(), message.getId(), response);
                if (claimed != null) {
                    reservedOfferMessage = claimed;
                    answeredOffer = IrisSolutionOfferDTO.in(claimed);
                }
            }
        }
        if (solutionChoice != null && event.isEmpty() && answeredOffer.isEmpty()) {
            throw new ConflictException("The solution offer is no longer available in this context", "Iris", "irisSolutionContextChanged");
        }
        boolean explainsSolution = continuesWorkflow && runChoice == null && IrisSolutionWorkflow.explainsSolution(history, chatSession.getMode(), chatSession.getEntityId());
        boolean includeSolutionReference = answeredOffer.filter(offer -> offer.offers(IrisSolutionChoice.SHOW_SOLUTION)).isPresent() && runChoice != IrisSolutionChoice.TRY_MYSELF;
        var solutionTurn = new SolutionTurn(answeredOffer.orElse(null), runChoice, explainsSolution, includeSolutionReference, solutionChoiceEnabled, group,
                deliveredSolutionMessageId, fallbackEvent);
        boolean accepted = false;
        try {
            accepted = pyrisPipelineService.executeChatPipeline(actualSettings.variant().jsonValue(), actualSettings.supportLevel().jsonValue(), chatSession, event, clientId,
                    runMessageId, (executionDto, user, pyrisUser) -> buildChatDTO(chatSession.getMode(), chatSession, executionDto, actualSettings.customInstructions(), course,
                            user, pyrisUser, latestSubmission, uncommittedFiles, context, history, solutionTurn));
        }
        finally {
            if (!accepted && reservedOfferMessage != null) {
                var offer = answeredOffer.orElseThrow();
                var response = offer.response();
                irisSessionRepository.updateSolutionOfferResponse(chatSession.getId(), reservedOfferMessage.getId(), response,
                        new IrisSolutionOfferResponseDTO(response.via(), IrisSolutionOutcome.UNCLASSIFIED, response.answeredAt(), response.replyMessageId(), null));
            }
        }
        if (!accepted && runChoice != null) {
            throw new ConflictException("Iris could not answer the solution offer", "Iris", "irisSolutionRunFailed");
        }
    }

    /**
     * Builds the {@link PyrisChatPipelineExecutionDTO} for the given chat context.
     * Loads mode-specific data (exercise, lecture, submission) on top of the shared course and metrics base.
     *
     * @param context Optional list of context objects providing information about what the user is viewing (not persisted, only sent to Pyris)
     */
    private PyrisChatPipelineExecutionDTO buildChatDTO(IrisChatMode chatMode, IrisChatSession session, PyrisPipelineExecutionDTO executionDto, String customInstructions,
            Course course, User user, PyrisUserDTO pyrisUser, Optional<ProgrammingSubmission> latestSubmission, Map<String, String> uncommittedFiles,
            List<IrisMessageContextDTO> context, List<IrisMessage> history, SolutionTurn solutionTurn) {
        var messages = pyrisDTOService.toPyrisMessageDTOList(history);
        boolean includeSolutionReference = solutionTurn.includeSolutionReference();

        // Base data shared across all chat modes (course chat is the baseline)
        long courseLoadStart = System.nanoTime();
        var fullCourse = pyrisPipelineService.loadCourseWithParticipationOfStudent(course.getId(), session.getUserId());
        // Students are only told about what they can see: unreleased exercises, exams and lecture units stay out of the data sent to Pyris
        boolean isStaff = authCheckService.isAtLeastTeachingAssistantInCourse(fullCourse, user);
        if (!isStaff) {
            fullCourse.setExercises(fullCourse.getExercises().stream().filter(Exercise::isVisibleToStudents).collect(Collectors.toSet()));
            fullCourse.setExams(fullCourse.getExams().stream().filter(Exam::isVisibleToStudents).collect(Collectors.toSet()));
        }
        PyrisCourseDTO courseDto = PyrisCourseDTO.of(fullCourse);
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
                var progExercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(session.getEntityId());
                // Only an explicit, context-bound choice unlocks the instructor solution. Template and test repositories stay home.
                programmingExercise = includeSolutionReference ? pyrisDTOService.toPyrisProgrammingExerciseWithSolutionDTO(progExercise)
                        : pyrisDTOService.toPyrisProgrammingExerciseMetadataDTO(progExercise);
                // Reload via the eager graph instead of trusting the caller-supplied entity: latestSubmission may be an event
                // payload handed off across a thread boundary (e.g. CompletableFuture.runAsync) with no Hibernate session,
                // so its lazy buildLogEntries/results associations would throw LazyInitializationException otherwise.
                var actualSubmission = latestSubmission.flatMap(s -> programmingSubmissionRepository.findWithEagerResultsAndFeedbacksAndBuildLogsById(s.getId()))
                        .or(() -> getLatestSubmissionIfExists(progExercise, user));
                progSubmission = actualSubmission.map(s -> pyrisDTOService.toPyrisSubmissionDTO(s, uncommittedFiles)).orElse(null);
            }
            case TEXT_EXERCISE_CHAT -> {
                var exercise = textRepositoryApi.orElseThrow(() -> new TextApiNotPresentException(TextApi.class)).findByIdElseThrow(session.getEntityId());
                textExercise = includeSolutionReference ? PyrisTextExerciseDTO.of(exercise) : PyrisTextExerciseDTO.withoutExampleSolution(exercise);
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
                safeContext = context.stream().filter(ctx -> switch (ctx) {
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
                textExercise, lectureDto, lectureUnitId, progSubmission, textSubmission, safeContext.isEmpty() ? null : safeContext, solutionTurn.answeredOffer(),
                solutionTurn.choice(), solutionTurn.explainsSolution(), solutionTurn.enabled(), solutionTurn.group(), solutionTurn.deliveredSolutionMessageId(),
                solutionTurn.fallbackEvent());
    }

    /**
     * Where the run's message stands in the solution workflow.
     *
     * @param answeredOffer              the offer the message answers by click or text, as marked when it was stored
     * @param choice                     the clicked button, if it is one of that offer
     * @param explainsSolution           whether the message follows the request to summarize the solution in the student's own words
     * @param includeSolutionReference   whether the instructor solution goes to Iris for this run
     * @param enabled                    whether the solution workflow is enabled at all
     * @param group                      the group of the study while it is enabled
     * @param deliveredSolutionMessageId the answer that delivered the solution, for the run that checks whether a push applied it
     * @param fallbackEvent              the legacy event that run handles instead when the push did not apply the solution
     */
    private record SolutionTurn(@Nullable IrisSolutionOfferDTO answeredOffer, @Nullable IrisSolutionChoice choice, boolean explainsSolution, boolean includeSolutionReference,
            boolean enabled, @Nullable IrisSolutionGroup group, @Nullable Long deliveredSolutionMessageId, @Nullable String fallbackEvent) {
    }

    private static int indexOf(List<IrisMessage> messages, long id) {
        return IntStream.range(0, messages.size()).filter(index -> Objects.equals(messages.get(index).getId(), id)).findFirst().orElse(-1);
    }

    private Optional<ProgrammingSubmission> getLatestSubmissionIfExists(ProgrammingExercise exercise, User user) {
        var participations = exercise.isTeamMode()
                ? programmingExerciseStudentParticipationRepository.findAllWithSubmissionByExerciseIdAndStudentIdInTeam(exercise.getId(), user.getId())
                : programmingExerciseStudentParticipationRepository.findAllWithSubmissionsByExerciseIdAndStudentId(exercise.getId(), user.getId());

        if (participations.isEmpty()) {
            return Optional.empty();
        }
        return participations.getLast().getSubmissions().stream().max(Submission::compareTo)
                .flatMap(sub -> programmingSubmissionRepository.findWithEagerResultsAndFeedbacksAndBuildLogsById(sub.getId()));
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
