package de.tum.cit.aet.artemis.communication.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.dto.AnswerMessageDTO;
import de.tum.cit.aet.artemis.communication.dto.AnswerPostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.AnswerPostRowDTO;
import de.tum.cit.aet.artemis.communication.dto.CreateAnswerPostDTO;
import de.tum.cit.aet.artemis.communication.dto.PostingAccessDTO;
import de.tum.cit.aet.artemis.communication.dto.UpdatePostingDTO;
import de.tum.cit.aet.artemis.communication.dto.VerifyAnswerMessageDTO;
import de.tum.cit.aet.artemis.communication.service.AnswerMessageService;
import de.tum.cit.aet.artemis.communication.service.ForwardedMessageService;
import de.tum.cit.aet.artemis.communication.service.PostingReadService;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.Explode;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.MESSAGING)
@RestController
@RequestMapping("api/communication/")
public class AnswerMessageResource {

    private static final Logger log = LoggerFactory.getLogger(AnswerMessageResource.class);

    private final AnswerMessageService answerMessageService;

    private final AuthorizationCheckService authorizationCheckService;

    private final ForwardedMessageService forwardedMessageService;

    private final PostingReadService postingReadService;

    public AnswerMessageResource(AnswerMessageService answerMessageService, AuthorizationCheckService authorizationCheckService, ForwardedMessageService forwardedMessageService,
            PostingReadService postingReadService) {
        this.postingReadService = postingReadService;
        this.answerMessageService = answerMessageService;
        this.authorizationCheckService = authorizationCheckService;
        this.forwardedMessageService = forwardedMessageService;
    }

    /**
     * POST /courses/{courseId}/answer-messages : Create a new answer message
     *
     * @param courseId      id of the course the post belongs to
     * @param answerMessage answer post to create
     * @return ResponseEntity with status 201 (Created) containing the created answer message in the response body,
     *         or with status 400 (Bad Request) if the checks on user, course or post validity fail
     */
    @Operation(summary = "Answer a message")
    @ApiResponse(responseCode = "201", description = "The created answer")
    @ApiResponse(responseCode = "400", description = "The message belongs to another course, the text is too long, a mention does not match a user, or communication is disabled in the course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller may not access the conversation, or the channel is archived.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The message does not exist.", content = @Content)
    @PostMapping("courses/{courseId}/answer-messages")
    @EnforceAtLeastStudent
    public ResponseEntity<AnswerPostResponseDTO> createAnswerMessage(@PathVariable Long courseId, @Valid @RequestBody CreateAnswerPostDTO answerMessage) throws URISyntaxException {
        log.debug("POST createAnswerMessage invoked for course {} with message {}", courseId, answerMessage.content());
        long start = System.nanoTime();
        AnswerPostResponseDTO createdAnswerMessage = answerMessageService.createAnswerMessage(courseId, answerMessage);
        // creation of answerMessage should not trigger alert
        log.debug("createAnswerMessage took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.created(new URI("/api/communication/courses/" + courseId + "/answer-messages/" + createdAnswerMessage.id())).body(createdAnswerMessage);
    }

    /**
     * PUT /courses/{courseId}/answer-messages/{answerPostId} : Update an existing answer message with given id
     *
     * @param courseId        id of the course the answer post belongs to
     * @param answerMessageId id of the answer post to update
     * @param updatedAnswer   answer post to update
     * @return ResponseEntity with status 200 (OK) containing the updated answer message in the response body,
     *         or with status 400 (Bad Request) if the checks on user, course or associated post validity fail
     */
    @Operation(summary = "Edit an answer or mark it as resolving", description = "The author of the message and tutors may mark an answer as resolving.")
    @ApiResponse(responseCode = "200", description = "The updated answer")
    @ApiResponse(responseCode = "400", description = "The IDs in the path and the body differ, the answer belongs to another course, the text is too long, a mention does not match a user, or communication is disabled in the course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller may not change this answer, or the channel is archived.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The answer does not exist.", content = @Content)
    @PutMapping("courses/{courseId}/answer-messages/{answerMessageId}")
    @EnforceAtLeastStudent
    public ResponseEntity<AnswerPostResponseDTO> updateAnswerMessage(@PathVariable Long courseId, @PathVariable Long answerMessageId,
            @Valid @RequestBody UpdatePostingDTO updatedAnswer) {
        log.debug("PUT updateAnswerMessage invoked for course {} with message {}", courseId, updatedAnswer.content());
        long start = System.nanoTime();
        AnswerPostResponseDTO updatedAnswerMessage = answerMessageService.updateAnswerMessage(courseId, answerMessageId, updatedAnswer);
        log.debug("updateAnswerMessage took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.ok(updatedAnswerMessage);
    }

    /**
     * DELETE /courses/{courseId}/answer-messages/{id} : Delete an answer message by its id
     *
     * @param courseId        id of the course the message belongs to
     * @param answerMessageId id of the answer message to delete
     * @return ResponseEntity with status 200 (OK),
     *         or 400 (Bad Request) if the checks on user or course validity fail
     */
    @Operation(summary = "Delete an answer")
    @ApiResponse(responseCode = "200", description = "The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The answer belongs to another course, or communication is disabled in the course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller may not delete this answer, or the channel is archived.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course or the answer does not exist.", content = @Content)
    @DeleteMapping("courses/{courseId}/answer-messages/{answerMessageId}")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> deleteAnswerMessage(@PathVariable Long courseId, @PathVariable Long answerMessageId) {
        log.debug("PUT deleteAnswerMessage invoked for course {} on message {}", courseId, answerMessageId);
        long start = System.nanoTime();
        answerMessageService.deleteAnswerMessageById(courseId, answerMessageId);
        log.debug("deleteAnswerMessage took {}", TimeLogUtil.formatDurationFrom(start));
        // deletion of answerMessages should not trigger alert
        return ResponseEntity.ok().build();
    }

    /**
     * GET /communication/courses/{courseId}/answer-messages-source-posts : Retrieve source answer posts by their IDs
     *
     * @param courseId      id of the course the answer posts belong to
     * @param answerPostIds list of answer post IDs to retrieve
     * @return ResponseEntity with status 200 (OK) containing the list of found answer posts,
     *         400 (Bad Request) if the provided list is null or empty,
     *         or 404 (Not Found) if no matching answer posts are found
     * @throws BadRequestAlertException if the provided answer post IDs are null, empty, or belong to a different course
     */
    @Operation(summary = "Get the original answers of forwarded messages", description = "If the caller sees an answer only because someone forwarded it, the response leaves out its message and reactions.")
    @ApiResponse(responseCode = "200", description = "The answers that exist")
    @ApiResponse(responseCode = "400", description = "An ID is missing or not positive, or an answer belongs to another course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller may not read one of the answers.", content = @Content)
    @ApiResponse(responseCode = "404", description = "None of the answers exists, or Iris wrote them and no tutor has approved them yet.", content = @Content)
    @GetMapping("courses/{courseId}/answer-messages-source-posts")
    @EnforceAtLeastStudent
    public ResponseEntity<List<AnswerPostResponseDTO>> getSourceAnswerPostsByIds(@PathVariable Long courseId,
            @Parameter(description = "IDs of the answers, separated by commas", array = @ArraySchema(schema = @Schema(implementation = Long.class)), explode = Explode.FALSE) @RequestParam List<Long> answerPostIds) {
        log.debug("GET getSourceAnswerPostsByIds invoked for course {} with {} posts", courseId, answerPostIds == null ? 0 : answerPostIds.size());
        var viewer = authorizationCheckService.getCurrentCourseViewerElseThrow(courseId);
        long start = System.nanoTime();

        if (answerPostIds == null || answerPostIds.isEmpty()) {
            throw new BadRequestAlertException("AnswerPost IDs cannot be null or empty", answerMessageService.getEntityName(), "invalidAnswerPostIds");
        }

        if (answerPostIds.stream().anyMatch(id -> id <= 0)) {
            throw new BadRequestAlertException("Invalid answer post ID found", answerMessageService.getEntityName(), "invalidAnswerPostId");
        }

        List<AnswerPostRowDTO> answerPosts = answerMessageService.findVisibleByIdIn(viewer.staff(), answerPostIds);

        if (answerPosts.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        // Reading the original conversation and receiving a forward are separate permissions. Only the former
        // permits returning conversation metadata and replies; a forward grants access to its source content alone.
        Set<Long> foundAnswerPostIds = answerPosts.stream().map(AnswerPostRowDTO::id).collect(Collectors.toSet());
        var conversations = postingReadService.findConversations(answerPosts.stream().map(AnswerPostRowDTO::conversationId));
        var access = answerPosts.stream().map(answer -> PostingAccessDTO.of(answer, conversations.get(answer.conversationId()))).toList();
        Set<Long> directlyAccessibleIds = forwardedMessageService.findDirectlyAccessibleIds(access, PostingType.ANSWER, viewer);
        Set<Long> forwardedSourceIds = directlyAccessibleIds.size() == foundAnswerPostIds.size() ? Set.of()
                : forwardedMessageService.findAccessibleSourceIds(foundAnswerPostIds, PostingType.ANSWER, courseId, viewer.userId(), viewer.staff());
        if (foundAnswerPostIds.stream().anyMatch(id -> !directlyAccessibleIds.contains(id) && !forwardedSourceIds.contains(id))) {
            throw new AccessForbiddenException("AnswerPost", foundAnswerPostIds);
        }

        if (conversations.values().stream().anyMatch(conversation -> conversation.courseId() != courseId)) {
            throw new BadRequestAlertException("Some answer posts do not belong to the specified course", answerMessageService.getEntityName(), "invalidCourse");
        }

        // source answers are shown without the role of the author and without bookmarks
        var readableAnswers = answerPosts.stream().filter(answer -> directlyAccessibleIds.contains(answer.id())).toList();
        var responses = postingReadService.createAnswerResponses(readableAnswers, conversations, Map.of()).stream()
                .collect(Collectors.toMap(AnswerPostResponseDTO::id, Function.identity()));
        List<AnswerPostResponseDTO> body = answerPosts.stream()
                .map(answer -> responses.containsKey(answer.id()) ? responses.get(answer.id()) : AnswerPostResponseDTO.fromForwardedSource(answer)).toList();
        log.debug("getSourceAnswerPostsByIds took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.ok().body(body);
    }

    /**
     * PATCH /courses/{courseId}/answer-messages/{answerMessageId}/verify : Approve an Iris-generated answer message
     * (optionally with edited content) so it becomes visible to students.
     * <p>
     * Uses {@code @EnforceAtLeastStudent} as the coarse gate (any authenticated user) and performs the real
     * tutor-in-course authorization inside {@code AnswerMessageService#verifyAnswerMessage} via
     * {@code checkHasAtLeastRoleInCourseElseThrow(TEACHING_ASSISTANT, ...)} plus a channel-membership check.
     * This mirrors the reject (delete) endpoint. The in-body check also covers the channel membership, which no
     * annotation expresses, so it stays even though {@code @EnforceAtLeastTutorInCourse} could express the tutor role.
     *
     * @param courseId        id of the course the answer message belongs to
     * @param answerMessageId id of the answer message to approve
     * @param verifyDto       optional updated content; if content is null/blank, the existing content is kept
     * @return ResponseEntity with status 200 (OK) containing the verified answer message
     */
    @Operation(summary = "Approve an answer of Iris", description = "Makes the answer visible to students. If the body has a text, it replaces the text of the answer.")
    @ApiResponse(responseCode = "200", description = "The approved answer")
    @ApiResponse(responseCode = "400", description = "The answer belongs to another course, is not from Iris or is already approved, the text is too long, a mention does not match a user, or communication is disabled in the course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not a tutor of the course or may not access the conversation.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course or the answer does not exist.", content = @Content)
    @PatchMapping("courses/{courseId}/answer-messages/{answerMessageId}/verify")
    @EnforceAtLeastStudent
    public ResponseEntity<AnswerMessageDTO> verifyAnswerMessage(@PathVariable Long courseId, @PathVariable Long answerMessageId,
            @Valid @RequestBody(required = false) VerifyAnswerMessageDTO verifyDto) {
        log.debug("PATCH verifyAnswerMessage invoked for course {} on message {}", courseId, answerMessageId);
        long start = System.nanoTime();
        AnswerMessageDTO verifiedAnswer = answerMessageService.verifyAnswerMessage(courseId, answerMessageId, verifyDto);
        log.debug("verifyAnswerMessage took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.ok(verifiedAnswer);
    }
}
