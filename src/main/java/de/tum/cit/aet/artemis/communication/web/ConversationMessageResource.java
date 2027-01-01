package de.tum.cit.aet.artemis.communication.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.URI;
import java.net.URISyntaxException;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import de.tum.cit.aet.artemis.communication.domain.CreatedConversationMessage;
import de.tum.cit.aet.artemis.communication.domain.DisplayPriority;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.dto.CreateAnnouncementDTO;
import de.tum.cit.aet.artemis.communication.dto.CreatePostConversationDTO;
import de.tum.cit.aet.artemis.communication.dto.CreatePostDTO;
import de.tum.cit.aet.artemis.communication.dto.PostContextFilterDTO;
import de.tum.cit.aet.artemis.communication.dto.PostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.PostRowDTO;
import de.tum.cit.aet.artemis.communication.dto.PostingAccessDTO;
import de.tum.cit.aet.artemis.communication.dto.PostingDetailsDTO;
import de.tum.cit.aet.artemis.communication.dto.UpdatePostingDTO;
import de.tum.cit.aet.artemis.communication.service.ConversationMessagingService;
import de.tum.cit.aet.artemis.communication.service.ForwardedMessageService;
import de.tum.cit.aet.artemis.communication.service.PostingReadService;
import de.tum.cit.aet.artemis.communication.service.conversation.ChannelService;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.allowedScopes.AgentScope;
import de.tum.cit.aet.artemis.core.security.allowedScopes.AllowedScopes;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastInstructorInCourse;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import de.tum.cit.aet.artemis.core.web.util.PaginationUtil;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.Explode;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for managing Message Posts.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.MESSAGING)
@RestController
@RequestMapping("api/communication/")
public class ConversationMessageResource {

    private static final Logger log = LoggerFactory.getLogger(ConversationMessageResource.class);

    private final ConversationMessagingService conversationMessagingService;

    private final AuthorizationCheckService authorizationCheckService;

    private final CourseRepository courseRepository;

    private final ForwardedMessageService forwardedMessageService;

    private final ChannelService channelService;

    private final PostingReadService postingReadService;

    public ConversationMessageResource(ConversationMessagingService conversationMessagingService, AuthorizationCheckService authorizationCheckService,
            CourseRepository courseRepository, ForwardedMessageService forwardedMessageService, ChannelService channelService, PostingReadService postingReadService) {
        this.postingReadService = postingReadService;
        this.channelService = channelService;
        this.conversationMessagingService = conversationMessagingService;
        this.authorizationCheckService = authorizationCheckService;
        this.courseRepository = courseRepository;
        this.forwardedMessageService = forwardedMessageService;
    }

    /**
     * POST /courses/{courseId}/messages : Create a new message post
     *
     * @param courseId id of the course the message post belongs to
     * @param post     message post to create
     * @return ResponseEntity with status 201 (Created) containing the created message post in the response body,
     *         or with status 400 (Bad Request) if the checks on user, course or post validity fail
     */
    @Operation(summary = "Write a message")
    @ApiResponse(responseCode = "201", description = "The created message")
    @ApiResponse(responseCode = "400", description = "The request names no conversation, the conversation belongs to another course, a mention does not match a user, or communication is disabled in the course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller may not write in the conversation.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The conversation does not exist.", content = @Content)
    @PostMapping("courses/{courseId}/messages")
    @EnforceAtLeastStudent
    public ResponseEntity<PostResponseDTO> createMessage(@PathVariable Long courseId, @Valid @RequestBody CreatePostDTO post) throws URISyntaxException {
        log.debug("POST createMessage invoked for course {} with post {}", courseId, post.content());
        long start = System.nanoTime();

        if (post.conversation() == null) {
            throw new BadRequestAlertException("A new message post must have a conversation", conversationMessagingService.getEntityName(), "conversationnotset");
        }
        CreatedConversationMessage createdMessageData = conversationMessagingService.createMessage(courseId, post);
        conversationMessagingService.notifyAboutMessageCreation(createdMessageData);

        Post sendToUserPost = createdMessageData.messageWithHiddenDetails();
        // Note: no payload-trimming on the entity needed — PostResponseDTO.from projects only the fields the
        // client is allowed to see (ConversationRefDTO drops conversationParticipants by construction).

        log.debug("createMessage took {}", TimeLogUtil.formatDurationFrom(start));
        var details = PostingDetailsDTO.withoutBookmarks(Map.of(sendToUserPost.getAuthor().getId(), createdMessageData.authorRole()));
        return ResponseEntity.created(new URI("/api/communication/courses/" + courseId + "/messages/" + sendToUserPost.getId()))
                .body(PostResponseDTO.from(sendToUserPost, details));
    }

    /**
     * POST /courses/{courseId}/announcements : Post an announcement to a course
     *
     * @param courseId     id of the course the announcement belongs to
     * @param announcement the announcement to post
     * @return ResponseEntity with status 201 (Created) containing the created announcement,
     *         or with status 400 (Bad Request) if the course has no announcement channel to post to
     */
    @PostMapping("courses/{courseId}/announcements")
    @EnforceAtLeastInstructorInCourse
    @AllowedScopes(AgentScope.ANNOUNCEMENTS_POST)
    @Operation(summary = "Post an announcement to a course", description = """
            Posts a message to the course's announcement channel (the default one unless channelId is given). \
            Students are notified immediately and the post is visible at once, so confirm the text with the \
            instructor before calling this. Requires at least the instructor role in the course.""")
    @ApiResponse(responseCode = "201", description = "The announcement was posted.")
    @ApiResponse(responseCode = "400", description = "The text is blank, the headline is too long, a mention does not match a user, the channel is not an announcement channel of the course, the course has no default announcement channel, or communication is disabled in the course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not an instructor of the course, the announcement channel is archived, or the token lacks the scope for this operation.", content = @Content)
    public ResponseEntity<PostResponseDTO> createAnnouncement(@PathVariable long courseId, @Valid @RequestBody CreateAnnouncementDTO announcement) throws URISyntaxException {
        long channelId = channelService.findAnnouncementChannelIdElseThrow(courseId, announcement.channelId());
        var post = new CreatePostDTO(announcement.content(), announcement.title(), false, new CreatePostConversationDTO(channelId));
        return createMessage(courseId, post);
    }

    /**
     * GET /courses/{courseId}/posts : Get all messages for a conversation by its id or in a list of course-wide channels
     *
     * @param pageable          pagination settings to fetch messages in smaller batches
     * @param postContextFilter request param for filtering messages
     * @param markAsRead        whether loading one conversation without a search text marks it as read. The default is only meant for the iOS and Android apps: a GET request must
     *                              not write, so other clients send false and mark the conversation as read with the endpoint for it. Remove the parameter as soon as the apps do
     *                              the same.
     * @param principal         contains the login of the user for the purpose of logging
     * @return ResponseEntity with status 200 (OK) and with body all posts for course, that match the specified context
     *         or 400 (Bad Request) if the checks on user, course or post validity fail
     */
    @Operation(summary = "List messages of one or more conversations", description = """
            Loading one conversation without a search text also marks it as read for the caller, unless markAsRead is false. \
            Send false and mark the conversation as read with a separate request.""")
    // postSortCriterion and sortingOrder order the messages. The page has no effect on the order, so its sort parameter stays out of the specification.
    @Parameter(name = "page", in = ParameterIn.QUERY, description = "Zero-based page index (0..N)", schema = @Schema(type = "integer", defaultValue = "0", minimum = "0"))
    @Parameter(name = "size", in = ParameterIn.QUERY, description = "The size of the page to be returned", schema = @Schema(type = "integer", defaultValue = "20", minimum = "1"))
    @ApiResponse(responseCode = "200", description = "One page of messages with their answers and reactions", headers = {
            @Header(name = "X-Total-Count", description = "The total number of elements over all pages", schema = @Schema(type = "integer", format = "int64")) })
    @ApiResponse(responseCode = "400", description = "The request names no conversation, or a filter has an unknown value.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller may not read one of the conversations, or is not a tutor and filters for unverified Iris answers.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course does not exist.", content = @Content)
    @GetMapping("courses/{courseId}/messages")
    @EnforceAtLeastStudent
    public ResponseEntity<List<PostResponseDTO>> getMessages(@Parameter(hidden = true) Pageable pageable, @ParameterObject PostContextFilterDTO postContextFilter,
            @RequestParam(defaultValue = "true") boolean markAsRead, Principal principal) {
        long timeNanoStart = System.nanoTime();
        Page<PostResponseDTO> posts;

        long courseId = postContextFilter.courseId();
        if (!courseRepository.existsById(courseId)) {
            throw new EntityNotFoundException("Course", courseId);
        }
        var viewer = authorizationCheckService.getCurrentCourseViewerElseThrow(courseId);

        if (postContextFilter.conversationIds() != null && postContextFilter.conversationIds().length > 0) {
            posts = conversationMessagingService.getMessages(pageable, postContextFilter, viewer, markAsRead);
        }
        else {
            throw new BadRequestAlertException("Messages must be associated with at least one conversation", conversationMessagingService.getEntityName(), "conversationMissing");
        }

        final var headers = PaginationUtil.generatePaginationHttpHeaders(ServletUriComponentsBuilder.fromCurrentRequest(), posts);
        logDuration(posts.getContent(), principal, timeNanoStart);
        return new ResponseEntity<>(posts.getContent(), headers, HttpStatus.OK);
    }

    private void logDuration(List<PostResponseDTO> posts, Principal principal, long timeNanoStart) {
        if (log.isDebugEnabled()) {
            long answerPosts = posts.stream().mapToLong(post -> post.answers().size()).sum();
            long reactions = posts.stream().mapToLong(post -> post.reactions().size()).sum();
            long answerReactions = posts.stream().flatMap(post -> post.answers().stream()).mapToLong(answerPost -> answerPost.reactions().size()).sum();
            log.debug("/courses/{courseId}/messages finished in {} for {} posts with {} answer posts, {} reactions, and {} answer post reactions for user {}",
                    TimeLogUtil.formatDurationFrom(timeNanoStart), posts.size(), answerPosts, reactions, answerReactions, principal.getName());
        }
    }

    /**
     * PUT /courses/{courseId}/messages/{messageId} : Update an existing message post with given id
     *
     * @param courseId    id of the course the message post belongs to
     * @param messageId   id of the message post to update
     * @param updatedPost message post to update
     * @return ResponseEntity with status 200 (OK) containing the updated message post in the response body,
     *         or with status 400 (Bad Request) if the checks on user, course or post validity fail
     */
    @Operation(summary = "Edit a message")
    @ApiResponse(responseCode = "200", description = "The updated message")
    @ApiResponse(responseCode = "400", description = "The IDs in the path and the body differ, the message belongs to another course, the channel is archived, a mention does not match a user, or communication is disabled in the course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller neither wrote the message nor moderates the channel.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The message does not exist.", content = @Content)
    @PutMapping("courses/{courseId}/messages/{messageId}")
    @EnforceAtLeastStudent
    public ResponseEntity<PostResponseDTO> updateMessage(@PathVariable Long courseId, @PathVariable Long messageId, @RequestBody UpdatePostingDTO updatedPost) {
        log.debug("PUT updateMessage invoked for course {} with post {}", courseId, updatedPost.content());
        long start = System.nanoTime();
        // Note: authorization is checked in the service method
        PostResponseDTO updatedMessagePost = conversationMessagingService.updateMessage(courseId, messageId, updatedPost);
        log.debug("updateMessage took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.ok(updatedMessagePost);
    }

    /**
     * DELETE /courses/{courseId}/messages/{id} : Delete a message post by its id
     *
     * @param courseId  id of the course the message post belongs to
     * @param messageId id of the message post to delete
     * @return ResponseEntity with status 200 (OK),
     *         or 400 (Bad Request) if the checks on user, course or post validity fail
     */
    @Operation(summary = "Delete a message", description = "Also deletes its answers and reactions.")
    @ApiResponse(responseCode = "200", description = "The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The message belongs to another course, the channel is archived, or communication is disabled in the course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller neither wrote the message nor moderates the channel.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The message does not exist.", content = @Content)
    @DeleteMapping("courses/{courseId}/messages/{messageId}")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> deleteMessage(@PathVariable Long courseId, @PathVariable Long messageId) {
        log.debug("DELETE deleteMessage invoked for course {} on message {}", courseId, messageId);
        long start = System.nanoTime();
        // Note: authorization is checked in the service method
        conversationMessagingService.deleteMessageById(courseId, messageId);
        // deletion of message posts should not trigger entity deletion alert
        log.debug("deleteMessage took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.ok().build();
    }

    /**
     * PUT /courses/{courseId}/posts/{postId}/display-priority : Update the display priority of an existing post
     *
     * @param courseId        id of the course the post belongs to
     * @param postId          id of the post change the displayPriority for
     * @param displayPriority new enum value for displayPriority, i.e. either PINNED, ARCHIVED, NONE
     * @return ResponseEntity with status 200 (OK) containing the updated post in the response body,
     *         or with status 400 (Bad Request) if the checks on user, course or post validity fail
     */
    @Operation(summary = "Pin or archive a message")
    @ApiResponse(responseCode = "200", description = "The updated message")
    @ApiResponse(responseCode = "400", description = "The priority is unknown, the message belongs to another course, or communication is disabled in the course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller may not pin or archive messages in this conversation.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course or the message does not exist.", content = @Content)
    @PutMapping("courses/{courseId}/messages/{messageId}/display-priority")
    @EnforceAtLeastStudent
    public ResponseEntity<PostResponseDTO> updateDisplayPriority(@PathVariable Long courseId, @PathVariable("messageId") Long postId,
            @RequestParam DisplayPriority displayPriority) {
        // Note: authorization is checked in the service method
        return ResponseEntity.ok(conversationMessagingService.changeDisplayPriority(courseId, postId, displayPriority));
    }

    /**
     * GET /courses/{courseId}/messages-source-posts : Retrieve posts by their IDs
     *
     * @param courseId id of the course the posts belong to
     * @param postIds  list of IDs of the posts to retrieve
     * @return ResponseEntity with status 200 (OK) containing the list of posts in the response body,
     *         or with status 400 (Bad Request) if the checks on user, course or post validity fail
     */
    @Operation(summary = "Get the original messages of forwarded messages", description = "If the caller sees a message only because someone forwarded it, the response leaves out its conversation, answers and reactions.")
    @ApiResponse(responseCode = "200", description = "The messages that exist")
    @ApiResponse(responseCode = "400", description = "An ID is missing or not positive, or a message belongs to another course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller may not read one of the messages.", content = @Content)
    @ApiResponse(responseCode = "404", description = "None of the messages exists.", content = @Content)
    @GetMapping("courses/{courseId}/messages-source-posts")
    @EnforceAtLeastStudent
    public ResponseEntity<List<PostResponseDTO>> getSourcePostsByIds(@PathVariable Long courseId,
            @Parameter(description = "IDs of the messages, separated by commas", array = @ArraySchema(schema = @Schema(implementation = Long.class)), explode = Explode.FALSE) @RequestParam List<Long> postIds) {
        log.debug("GET getSourcePostsByIds invoked for course {} with {} posts", courseId, postIds != null ? postIds.size() : 0);
        var viewer = authorizationCheckService.getCurrentCourseViewerElseThrow(courseId);
        long start = System.nanoTime();

        if (postIds == null || postIds.isEmpty()) {
            throw new BadRequestAlertException("Post IDs cannot be null or empty", conversationMessagingService.getEntityName(), "invalidPostIds");
        }

        if (postIds.stream().anyMatch(id -> id <= 0)) {
            throw new BadRequestAlertException("Invalid post ID found", conversationMessagingService.getEntityName(), "invalidPostId");
        }

        List<PostRowDTO> posts = conversationMessagingService.getMessageByIds(postIds);

        if (posts.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        // Reading the original conversation and receiving a forward are separate permissions. Only the former
        // permits returning conversation metadata and replies; a forward grants access to its source content alone.
        Set<Long> foundPostIds = posts.stream().map(PostRowDTO::id).collect(Collectors.toSet());
        var conversations = postingReadService.findConversations(posts.stream().map(PostRowDTO::conversationId));
        var access = posts.stream().map(post -> PostingAccessDTO.of(post, conversations.get(post.conversationId()))).toList();
        Set<Long> directlyAccessibleIds = forwardedMessageService.findDirectlyAccessibleIds(access, PostingType.POST, viewer);
        Set<Long> forwardedSourceIds = directlyAccessibleIds.size() == foundPostIds.size() ? Set.of()
                : forwardedMessageService.findAccessibleSourceIds(foundPostIds, PostingType.POST, courseId, viewer.userId(), viewer.staff());
        if (foundPostIds.stream().anyMatch(id -> !directlyAccessibleIds.contains(id) && !forwardedSourceIds.contains(id))) {
            throw new AccessForbiddenException("Post", foundPostIds);
        }

        if (conversations.values().stream().anyMatch(conversation -> conversation.courseId() != courseId)) {
            throw new BadRequestAlertException("Some posts do not belong to the specified course", conversationMessagingService.getEntityName(), "invalidCourse");
        }

        // Source posts are shown without the role of the author and without bookmarks. Only tutors receive the pending Iris replies.
        var readablePosts = posts.stream().filter(post -> directlyAccessibleIds.contains(post.id())).toList();
        var responses = postingReadService.createPostResponses(readablePosts, conversations, viewer.staff(), authorIds -> Map.of()).stream()
                .collect(Collectors.toMap(PostResponseDTO::id, Function.identity()));
        List<PostResponseDTO> body = posts.stream().map(post -> responses.containsKey(post.id()) ? responses.get(post.id()) : PostResponseDTO.fromForwardedSource(post)).toList();
        log.debug("getSourcePostsByIds took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.ok().body(body);
    }
}
