package de.tum.cit.aet.artemis.iris.web;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import jakarta.ws.rs.BadRequestException;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.core.JacksonException;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.security.allowedTools.AllowedTools;
import de.tum.cit.aet.artemis.core.security.allowedTools.ToolTokenType;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.HttpRequestUtils;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.message.IrisJsonMessageContent;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageContent;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageOrigin;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisProactiveOutcome;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionResponseVia;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.domain.session.IrisSession;
import de.tum.cit.aet.artemis.iris.domain.session.IrisTutorSuggestionSession;
import de.tum.cit.aet.artemis.iris.domain.settings.IrisSolutionGroup;
import de.tum.cit.aet.artemis.iris.dto.IrisMcqContentDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisMcqQuestionDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisMcqResponseDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisMcqStoredResponseDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageContentDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageContentTypeDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageContextDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageRequestDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageResponseDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionChoiceRequestDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferResponseDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionRequestDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisMessageRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisSessionRepository;
import de.tum.cit.aet.artemis.iris.service.IrisMessageService;
import de.tum.cit.aet.artemis.iris.service.IrisSessionService;
import de.tum.cit.aet.artemis.iris.service.session.IrisChatSessionService;
import de.tum.cit.aet.artemis.iris.service.session.IrisProactiveEpisodeService;
import de.tum.cit.aet.artemis.iris.service.session.IrisSolutionWorkflow;
import de.tum.cit.aet.artemis.iris.service.settings.IrisSettingsService;

/**
 * REST controller for managing {@link IrisMessage}.
 */
@Conditional(IrisEnabled.class)
@Lazy
@FeatureUsage(UserFeature.IRIS_CHAT)
@RestController
@RequestMapping("api/iris/")
public class IrisMessageResource {

    private static final Set<String> MCQ_TYPES = Set.of("mcq", "mcq-set");

    private final IrisSessionRepository irisSessionRepository;

    private final IrisSessionService irisSessionService;

    private final IrisChatSessionService irisChatSessionService;

    private final IrisMessageService irisMessageService;

    private final IrisMessageRepository irisMessageRepository;

    private final UserRepository userRepository;

    private final IrisProactiveEpisodeService irisProactiveEpisodeService;

    private final IrisSettingsService irisSettingsService;

    public IrisMessageResource(IrisSessionRepository irisSessionRepository, IrisSessionService irisSessionService, IrisChatSessionService irisChatSessionService,
            IrisMessageService irisMessageService, IrisMessageRepository irisMessageRepository, UserRepository userRepository,
            IrisProactiveEpisodeService irisProactiveEpisodeService, IrisSettingsService irisSettingsService) {
        this.irisSessionRepository = irisSessionRepository;
        this.irisSessionService = irisSessionService;
        this.irisChatSessionService = irisChatSessionService;
        this.irisMessageService = irisMessageService;
        this.irisMessageRepository = irisMessageRepository;
        this.userRepository = userRepository;
        this.irisProactiveEpisodeService = irisProactiveEpisodeService;
        this.irisSettingsService = irisSettingsService;
    }

    /**
     * GET session/{sessionId}/message: Retrieve the messages for the iris session.
     *
     * @param sessionId of the session
     * @return the {@link ResponseEntity} with status {@code 200 (Ok)} and with body the list of messages, or with
     *         status {@code 404 (Not Found)} if the session could not be found.
     */
    @GetMapping("sessions/{sessionId}/messages")
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    public ResponseEntity<List<IrisMessageResponseDTO>> getMessages(@PathVariable Long sessionId) {
        IrisSession session = irisSessionRepository.findByIdElseThrow(sessionId);
        irisSessionService.checkIsIrisActivated(session);
        irisSessionService.checkHasAccessToIrisSession(session, null);
        var messages = irisMessageRepository.findAllBySessionIdOrderBySentAtAscIdAsc(sessionId);
        return ResponseEntity.ok(IrisMessageResponseDTO.ofDisplayed(messages));
    }

    /**
     * POST sessions/{sessionId}/messages: Send a new message from the user to the LLM
     *
     * @param sessionId  of the session
     * @param requestDTO containing message content, optional uncommitted files and optional pending context
     * @param request    the HTTP request; its {@code User-Agent} is used to identify the originating Artemis app
     * @return the {@link ResponseEntity} with status {@code 200 (Ok)} and with body the created message, or with status
     *         {@code 404 (Not Found)} if the session could not be found.
     */
    @PostMapping("sessions/{sessionId}/messages")
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    public ResponseEntity<IrisMessageResponseDTO> createMessage(@PathVariable Long sessionId, @Valid @RequestBody IrisMessageRequestDTO requestDTO, HttpServletRequest request)
            throws URISyntaxException {
        var session = irisSessionRepository.findByIdElseThrow(sessionId);
        irisSessionService.checkIsIrisActivated(session);
        var user = userRepository.getUser();
        irisSessionService.checkHasAccessToIrisSession(session, user);

        var pendingContext = requestDTO.pendingContext();
        irisSessionService.checkRateLimit(session, user);
        List<IrisMessageContent> contentEntities = requestDTO.content().stream().map(IrisMessageContentDTO::toEntity).toList();
        // Offers and choices are written only by the server, on the answers of Iris, so a client must never send one itself.
        // Checked before the context change, so a rejected request does not move the session.
        if (contentEntities.stream().map(IrisMessageContentTypeDTO::typeOf).anyMatch(type -> IrisSolutionOfferDTO.TYPE.equals(type) || IrisSolutionRequestDTO.TYPE.equals(type))) {
            throw new BadRequestException("Solution workflow content must be created by the server");
        }
        if (pendingContext != null) {
            if (!(session instanceof IrisChatSession chatSession)) {
                throw new BadRequestException("Pending context change is only supported for chat sessions");
            }
            irisChatSessionService.applyContextChange(chatSession, pendingContext.mode(), pendingContext.entityId(), user);
        }

        IrisMessage message = new IrisMessage();
        message.setContent(new ArrayList<>(contentEntities));
        message.setMessageDifferentiator(requestDTO.messageDifferentiator());
        var clientEnvironment = HttpRequestUtils.getClientEnvironment(request);
        message.setSenderOrigin(clientEnvironment != null ? clientEnvironment.artemisApp() : null);
        IrisMessage savedMessage = irisMessageService.saveMessage(message, session, IrisMessageSender.USER);
        savedMessage.setMessageDifferentiator(message.getMessageDifferentiator());
        irisSessionService.sendOverWebsocket(savedMessage, session);
        var uncommittedFiles = requestDTO.uncommittedFiles();
        // Extract context information from request (not persisted, only passed to Pyris)
        List<IrisMessageContextDTO> context = requestDTO.context() != null ? requestDTO.context() : List.of();
        irisSessionService.requestMessageFromIris(session, uncommittedFiles, context, requestDTO.clientId(), savedMessage.getId(), null);

        String uriString = "/api/iris/sessions/" + session.getId() + "/messages/" + savedMessage.getId();
        return ResponseEntity.created(new URI(uriString)).body(IrisMessageResponseDTO.of(savedMessage));
    }

    /**
     * Closes the current offer when the student switches chat sessions.
     *
     * @param sessionId the chat session
     * @param messageId the offer to close
     * @return the no-content response
     */
    @PostMapping("sessions/{sessionId}/messages/{messageId}/close-solution-offer")
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @EnforceAtLeastStudent
    public ResponseEntity<Void> closeSolutionOffer(@PathVariable long sessionId, @PathVariable long messageId) {
        var session = irisSessionRepository.findByIdElseThrow(sessionId);
        irisSessionService.checkHasAccessToIrisSession(session, userRepository.getUser());
        if (session instanceof IrisChatSession chat) {
            var response = new IrisSolutionOfferResponseDTO(IrisSolutionResponseVia.SESSION_SWITCH, IrisSolutionOutcome.CLOSED, ZonedDateTime.now(), null, null);
            var closedOffer = irisSessionRepository.claimSolutionOffer(sessionId, messageId, response);
            if (closedOffer != null) {
                irisSessionService.sendOverWebsocket(closedOffer, chat);
            }
        }
        return ResponseEntity.noContent().build();
    }

    /**
     * Records a choice on the offer and starts its response.
     *
     * @param sessionId the chat session
     * @param messageId the offer being answered
     * @param request   the selected choice and originating client
     * @return the updated offer message
     */
    @PostMapping("sessions/{sessionId}/messages/{messageId}/solution-choice")
    @EnforceAtLeastStudent
    public ResponseEntity<IrisMessageResponseDTO> chooseSolution(@PathVariable long sessionId, @PathVariable long messageId,
            @Valid @RequestBody IrisSolutionChoiceRequestDTO request) {
        var session = irisSessionRepository.findByIdElseThrow(sessionId);
        irisSessionService.checkIsIrisActivated(session);
        var user = userRepository.getUser();
        irisSessionService.checkHasAccessToIrisSession(session, user);
        if (!(session instanceof IrisChatSession chat)
                || IrisSolutionWorkflow.studyGroup(irisSettingsService.getSettingsForCourse(chat.getCourseId()), chat, user::getLogin) != IrisSolutionGroup.OFFER) {
            throw new BadRequestException("Solution offers are disabled");
        }
        var choice = request.choice();
        if (choice != IrisSolutionChoice.SKIP_SUMMARY) {
            irisSessionService.checkRateLimit(session, user);
        }
        var response = new IrisSolutionOfferResponseDTO(IrisSolutionResponseVia.CLICK, IrisSolutionOutcome.of(choice), ZonedDateTime.now(), null, null);
        var message = irisSessionRepository.claimSolutionOffer(sessionId, messageId, response);
        if (message == null) {
            throw new BadRequestException("The solution offer is no longer available for this choice");
        }
        irisSessionService.sendOverWebsocket(message, chat);
        try {
            if (choice != IrisSolutionChoice.SKIP_SUMMARY) {
                irisSessionService.requestMessageFromIris(chat, Map.of(), List.of(), request.clientId(), messageId, choice);
            }
        }
        catch (RuntimeException exception) {
            var claimed = IrisSolutionOfferDTO.in(message).orElseThrow().response();
            var reopened = irisSessionRepository.updateSolutionOfferResponse(sessionId, messageId, claimed, claimed.afterFailedRun());
            if (reopened != null) {
                irisSessionService.sendOverWebsocket(reopened, chat);
            }
            throw exception;
        }
        return ResponseEntity.ok(IrisMessageResponseDTO.of(message));
    }

    /**
     * POST sessions/{sessionId}/tutor-suggestion: Send a new tutor suggestion request to the LLM
     *
     * @param sessionId of the session
     * @return the {@link ResponseEntity} with status {@code 200 (Ok)} and with body true, or with status
     * @throws URISyntaxException if the URI syntax is incorrect
     */
    @FeatureUsage(UserFeature.IRIS_TUTOR_SUGGESTIONS)
    @PostMapping("sessions/{sessionId}/tutor-suggestion")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Void> sendTutorSuggestionMessage(@PathVariable Long sessionId) throws URISyntaxException {
        var session = irisSessionRepository.findByIdWithMessagesElseThrow(sessionId);
        if (!(session instanceof IrisTutorSuggestionSession)) {
            throw new AccessForbiddenException("Only tutor suggestion sessions can request a tutor suggestion");
        }
        irisSessionService.checkIsIrisActivated(session);
        irisSessionService.checkHasAccessToIrisSession(session, userRepository.getUser());

        irisSessionService.requestMessageFromIris(session);

        var uriString = "/api/iris/sessions/" + session.getId() + "/tutor-suggestion";
        return ResponseEntity.created(new URI(uriString)).build();
    }

    /**
     * POST sessions/{sessionId}/messages/{messageId}/resend: Resend a message if there was previously an error when
     * sending it to the LLM
     *
     * @param sessionId of the session
     * @param messageId of the message
     * @param clientId  optional id of the browser tab initiating the resend
     * @param request   the HTTP request; its {@code User-Agent} is used to identify the originating Artemis app
     * @return the {@link ResponseEntity} with status {@code 200 (Ok)} and with body the existing message, or with
     *         status {@code 404 (Not Found)} if the session or message could not be found.
     */
    @PostMapping("sessions/{sessionId}/messages/{messageId}/resend")
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    public ResponseEntity<IrisMessageResponseDTO> resendMessage(@PathVariable Long sessionId, @PathVariable Long messageId,
            @RequestParam(required = false) @Size(max = 64) String clientId, HttpServletRequest request) {
        var session = irisSessionRepository.findByIdWithMessagesElseThrow(sessionId);
        irisSessionService.checkIsIrisActivated(session);
        var user = userRepository.getUser();
        irisSessionService.checkHasAccessToIrisSession(session, user);
        irisSessionService.checkRateLimit(session, user);

        var message = irisMessageRepository.findByIdElseThrow(messageId);
        // A stored conversation summary can follow the user message whose run failed. Clients do not show it, so it does not count as the last message.
        var displayedMessages = session.getMessages().stream().filter(sessionMessage -> sessionMessage.getSender() != IrisMessageSender.SUMMARY).toList();
        if (displayedMessages.isEmpty() || !displayedMessages.getLast().equals(message)) {
            throw new BadRequestException("Only the last message can be resent");
        }
        if (message.getSender() != IrisMessageSender.USER) {
            throw new BadRequestException("Only user messages can be resent");
        }
        // Update the originating Artemis app of the resent message (from the User-Agent) so the Iris response reflects the client that triggered it.
        var clientEnvironment = HttpRequestUtils.getClientEnvironment(request);
        message.setSenderOrigin(clientEnvironment != null ? clientEnvironment.artemisApp() : null);
        irisMessageRepository.save(message);
        irisSessionService.requestMessageFromIris(session, Map.of(), List.of(), clientId, message.getId(), null);

        return ResponseEntity.ok(IrisMessageResponseDTO.of(message));
    }

    /**
     * PUT sessions/{sessionId}/messages/{messageId}/helpful: Set the helpful attribute of the message
     *
     * @param sessionId of the session
     * @param messageId of the message
     * @param helpful   Request body: true if the message was helpful, false if not helpful, null if no rating.
     * @return the {@link ResponseEntity} with status {@code 200 (Ok)} and with body the updated message, or with status
     *         {@code 404 (Not Found)} if the session or message could not be found.
     */
    @PutMapping(value = "sessions/{sessionId}/messages/{messageId}/helpful")
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    public ResponseEntity<IrisMessageResponseDTO> rateMessage(@PathVariable Long sessionId, @PathVariable Long messageId, @RequestBody(required = false) Boolean helpful) {
        var message = irisMessageRepository.findByIdElseThrow(messageId);
        var session = message.getSession();
        if (!Objects.equals(session.getId(), sessionId)) {
            throw new ConflictException("The message does not belong to the session", "IrisMessage", "irisMessageSessionConflict");
        }
        irisSessionService.checkIsIrisActivated(session);
        irisSessionService.checkHasAccessToIrisSession(session, null);
        if (message.getSender() != IrisMessageSender.LLM) {
            throw new BadRequestException("You can only rate messages sent by Iris");
        }
        if (Boolean.TRUE.equals(message.getIntermediate())) {
            throw new BadRequestException("Intermediate messages cannot be rated");
        }
        message.setHelpful(helpful);
        var savedMessage = irisMessageRepository.save(message);
        return ResponseEntity.ok(IrisMessageResponseDTO.of(savedMessage));
    }

    /**
     * PUT sessions/{sessionId}/messages/{messageId}/proactive-outcome : record how the student reacted to a
     * proactive struggle hint. Mirrors {@link #rateMessage}, but only proactive Iris messages
     * (LLM sender AND origin PROACTIVE_STRUGGLE) accept an outcome.
     *
     * @param sessionId of the session
     * @param messageId of the message
     * @param outcome   Request body: the durable outcome (DISMISSED, RECOVERED, ABANDONED, or INTERRUPTED).
     * @return the {@link ResponseEntity} with status {@code 200 (Ok)} and the updated message.
     */
    @PutMapping(value = "sessions/{sessionId}/messages/{messageId}/proactive-outcome")
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    public ResponseEntity<IrisMessageResponseDTO> setProactiveOutcome(@PathVariable Long sessionId, @PathVariable Long messageId, @RequestBody IrisProactiveOutcome outcome) {
        var message = irisMessageRepository.findByIdElseThrow(messageId);
        var session = message.getSession();
        if (!Objects.equals(session.getId(), sessionId)) {
            throw new ConflictException("The message does not belong to the session", "IrisMessage", "irisMessageSessionConflict");
        }
        irisSessionService.checkIsIrisActivated(session);
        // Recording how a student reacted to an already-delivered hint is never gated on a live LLM opt-in, the
        // same way the episode-scoped endpoint is not: the two record the same act and must not disagree.
        irisSessionService.checkHasAccessToIrisSessionWithoutLlmOptIn(session, null);
        if (outcome == null) {
            // The body is the durable outcome; a null must never clear a prior outcome.
            throw new BadRequestException("A proactive outcome is required");
        }
        if (message.getSender() != IrisMessageSender.LLM || message.getOrigin() != IrisMessageOrigin.PROACTIVE_STRUGGLE) {
            throw new BadRequestException("You can only set a proactive outcome on a proactive Iris message");
        }
        // First-terminal-wins, exactly as the episode-scoped endpoint enforces it: a delayed or retried request must
        // not replace an outcome that already stands, or DISMISSED could silently become RECOVERED and the history
        // sent to Pyris would misreport what the student did. The episode-wide guard runs first where the row carries
        // an episode, so a second row cannot establish a competing outcome for the same episode.
        var episodeId = message.getProactiveEpisodeId();
        // The episode's exercise comes from the row, not from its session: a session's mode and entityId move with
        // every context switch, so the session cannot say which exercise a historical proactive row belongs to.
        var proactiveExerciseId = message.getProactiveExerciseId();
        boolean carriesEpisode = episodeId != null && !episodeId.isBlank();
        if (carriesEpisode && proactiveExerciseId == null) {
            // An episode row without its exercise binding cannot be resolved to an episode: the episode-wide queries
            // filter on the binding, so they see neither this row nor its siblings. Falling through to the row-scoped
            // write would let two rows of the SAME episode end up with different outcomes, and the history replayed to
            // Pyris would then contradict itself. Such rows exist only on databases that ran this feature branch
            // before the binding was added, so refusing outright is honest; guessing the exercise from the session
            // would bind the row to wherever the chat happens to point now.
            throw new BadRequestException("This proactive message predates the episode's exercise binding and cannot record an outcome");
        }
        if (carriesEpisode) {
            long userId = session.getUserId();
            irisProactiveEpisodeService.writeEpisodeOutcome(episodeId, outcome, userId, proactiveExerciseId);
            // The episode writes to its stable smallest-id row, which is not necessarily the row addressed here.
            // Reloading messageId would then answer with a null proactiveOutcome even though one was recorded, so
            // return the row that actually carries the episode's outcome.
            var canonical = irisMessageRepository.findEpisodeRowsForUserOrderByIdAsc(episodeId, userId, proactiveExerciseId).stream().findFirst();
            return ResponseEntity.ok(IrisMessageResponseDTO.of(canonical.orElse(message)));
        }
        irisMessageRepository.setProactiveOutcomeIfNull(message.getId(), outcome);
        return ResponseEntity.ok(IrisMessageResponseDTO.of(irisMessageRepository.findByIdElseThrow(messageId)));
    }

    /**
     * PUT sessions/{sessionId}/messages/{messageId}/mcq-response: Save the user's MCQ answer selection
     *
     * @param sessionId   of the session
     * @param messageId   of the message containing the MCQ
     * @param responseDTO the user's answer selection
     * @return the {@link ResponseEntity} with status {@code 200 (Ok)}, or with status
     *         {@code 404 (Not Found)} if the session or message could not be found.
     */
    @PutMapping(value = "sessions/{sessionId}/messages/{messageId}/mcq-response")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> saveMcqResponse(@PathVariable Long sessionId, @PathVariable Long messageId, @RequestBody IrisMcqResponseDTO responseDTO) {
        var message = irisMessageRepository.findByIdElseThrow(messageId);
        var session = message.getSession();
        if (!Objects.equals(session.getId(), sessionId)) {
            throw new ConflictException("The message does not belong to the session", "IrisMessage", "irisMessageSessionConflict");
        }
        irisSessionService.checkIsIrisActivated(session);
        irisSessionService.checkHasAccessToIrisSession(session, null);

        if (message.getSender() != IrisMessageSender.LLM) {
            throw new BadRequestException("Can only save responses to LLM messages");
        }

        var jsonContent = message.getContent().stream().filter(IrisJsonMessageContent.class::isInstance).map(IrisJsonMessageContent.class::cast).findFirst()
                .orElseThrow(() -> new BadRequestException("Message has no MCQ content"));

        IrisMcqContentDTO content;
        try {
            content = jsonContent.readAs(IrisMcqContentDTO.class);
        }
        catch (JacksonException e) {
            // JSON that is not an object, or whose fields have another JSON type than an MCQ, is no MCQ the response could belong to
            throw new BadRequestException("Message content is not a valid MCQ");
        }

        String type = content.type() != null ? content.type() : "";
        if (!MCQ_TYPES.contains(type)) {
            throw new BadRequestException("Message content is not an MCQ");
        }

        IrisMcqContentDTO updatedContent;
        if ("mcq".equals(type)) {
            int optionCount = content.options() != null ? content.options().size() : 0;
            if (responseDTO.selectedIndex() < 0 || responseDTO.selectedIndex() >= optionCount) {
                throw new BadRequestException("Selected index is out of bounds");
            }
            var response = new IrisMcqStoredResponseDTO(responseDTO.selectedIndex(), responseDTO.submitted(), null, null);
            updatedContent = new IrisMcqContentDTO(content.type(), content.question(), content.options(), content.explanation(), response, content.questions(), content.responses(),
                    content.additionalProperties());
        }
        else {
            List<IrisMcqQuestionDTO> questions = content.questions() != null ? content.questions() : List.of();
            Integer questionIndex = responseDTO.questionIndex();
            if (questionIndex == null || questionIndex < 0 || questionIndex >= questions.size()) {
                throw new BadRequestException("Question index is out of bounds");
            }
            IrisMcqQuestionDTO question = questions.get(questionIndex);
            int questionOptionCount = question != null && question.options() != null ? question.options().size() : 0;
            if (responseDTO.selectedIndex() < 0 || responseDTO.selectedIndex() >= questionOptionCount) {
                throw new BadRequestException("Selected index is out of bounds");
            }

            List<IrisMcqStoredResponseDTO> responses = new ArrayList<>(content.responses() != null ? content.responses() : List.of());
            var newResponse = new IrisMcqStoredResponseDTO(responseDTO.selectedIndex(), responseDTO.submitted(), questionIndex, null);
            boolean updated = false;
            for (int i = 0; i < responses.size(); i++) {
                if (responses.get(i) != null && questionIndex.equals(responses.get(i).questionIndex())) {
                    responses.set(i, new IrisMcqStoredResponseDTO(responseDTO.selectedIndex(), responseDTO.submitted(), questionIndex, responses.get(i).additionalProperties()));
                    updated = true;
                    break;
                }
            }
            if (!updated) {
                responses.add(newResponse);
            }
            updatedContent = new IrisMcqContentDTO(content.type(), content.question(), content.options(), content.explanation(), content.response(), questions, responses,
                    content.additionalProperties());
        }

        jsonContent.replaceContent(updatedContent);
        irisMessageRepository.save(message);
        return ResponseEntity.ok().build();
    }
}
