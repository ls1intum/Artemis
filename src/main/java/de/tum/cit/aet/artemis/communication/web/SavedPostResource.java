package de.tum.cit.aet.artemis.communication.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.Posting;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.SavedPostStatus;
import de.tum.cit.aet.artemis.communication.dto.PostingDTO;
import de.tum.cit.aet.artemis.communication.dto.SavedPostDTO;
import de.tum.cit.aet.artemis.communication.repository.AnswerPostRepository;
import de.tum.cit.aet.artemis.communication.repository.PostRepository;
import de.tum.cit.aet.artemis.communication.service.AnswerMessageService;
import de.tum.cit.aet.artemis.communication.service.SavedPostService;
import de.tum.cit.aet.artemis.communication.service.conversation.ConversationService;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for managing Message Posts.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.MESSAGE_INTERACTIONS)
@RestController
@RequestMapping("api/communication/")
public class SavedPostResource {

    private static final Logger log = LoggerFactory.getLogger(SavedPostResource.class);

    public static final String ENTITY_NAME = "savedPost";

    private static final String TYPE_DESCRIPTION = "Whether the ID belongs to a message or an answer. The forwarded messages spell the same values in upper case.";

    private final SavedPostService savedPostService;

    private final PostRepository postRepository;

    private final AnswerPostRepository answerPostRepository;

    private final UserRepository userRepository;

    private final AnswerMessageService answerMessageService;

    private final ConversationService conversationService;

    private final AuthorizationCheckService authorizationCheckService;

    public SavedPostResource(SavedPostService savedPostService, PostRepository postRepository, AnswerPostRepository answerPostRepository, UserRepository userRepository,
            AnswerMessageService answerMessageService, ConversationService conversationService, AuthorizationCheckService authorizationCheckService) {
        this.savedPostService = savedPostService;
        this.postRepository = postRepository;
        this.answerPostRepository = answerPostRepository;
        this.userRepository = userRepository;
        this.answerMessageService = answerMessageService;
        this.conversationService = conversationService;
        this.authorizationCheckService = authorizationCheckService;
    }

    /**
     * GET /saved-posts : Get saved posts of the course for the logged in user with specific status
     *
     * @param courseId id of course to filter posts
     * @param status   saved post status (progress, completed, archived)
     * @return ResponseEntity with status 200 (Success) if course id and status are ok,
     *         or with status 400 (Bad Request) if the checks on type or post validity fail
     */
    @Operation(summary = "List the saved messages and answers of a course", description = "Lists what the caller saved with the given status. Leaves out what the caller may no longer read.")
    @ApiResponse(responseCode = "200", description = "The saved messages and answers")
    @ApiResponse(responseCode = "403", description = "The caller is not a member of the course.", content = @Content)
    @GetMapping("saved-posts")
    @EnforceAtLeastStudent
    public ResponseEntity<List<PostingDTO>> getSavedPosts(@RequestParam Long courseId,
            @Parameter(schema = @Schema(type = "string", allowableValues = { "in_progress", "completed", "archived" })) @RequestParam(name = "status") String status) {
        SavedPostStatus savedPostStatus = SavedPostStatus.fromString(status);
        log.debug("GET getSavedPosts invoked for course {} and status {}", courseId, savedPostStatus);
        long start = System.nanoTime();

        authorizationCheckService.checkIsAtLeastRoleInCourseElseThrow(Role.STUDENT, courseId);
        var savedPosts = savedPostService.getSavedPostsForCurrentUserByStatus(savedPostStatus);
        var user = userRepository.getUserWithAuthorities();

        List<Post> posts = postRepository.findByIdIn(savedPosts.stream().filter(savedPost -> savedPost.postType() == PostingType.POST).map(SavedPostDTO::postId).toList()).stream()
                .filter(post -> Objects.equals(post.getCoursePostingBelongsTo().getId(), courseId))
                .filter(post -> conversationService.isConversationVisibleToUser(post.getConversation(), user)).toList();
        // findVisibleByIdIn drops unverified Iris replies for non-tutors, so a student cannot read pending Iris content
        // by bookmarking a guessed answer id and re-reading it here.
        List<AnswerPost> answerPosts = answerMessageService
                .findVisibleByIdIn(courseId, savedPosts.stream().filter(savedPost -> savedPost.postType() == PostingType.ANSWER).map(SavedPostDTO::postId).toList()).stream()
                .filter(post -> Objects.equals(post.getCoursePostingBelongsTo().getId(), courseId))
                .filter(post -> conversationService.isConversationVisibleToUser(post.getConversation(), user)).toList();
        List<PostingDTO> postingList = new ArrayList<>();

        for (SavedPostDTO savedPost : savedPosts) {
            Optional<? extends Posting> optionalPosting;
            if (savedPost.postType() == PostingType.ANSWER) {
                optionalPosting = answerPosts.stream().filter(answerPost -> answerPost.getId().equals(savedPost.postId())).findFirst();
            }
            else {
                optionalPosting = posts.stream().filter(post -> post.getId().equals(savedPost.postId())).findFirst();
            }
            optionalPosting.ifPresent(posting -> postingList.add(new PostingDTO(posting, true, savedPost.status())));
        }

        log.info("getSavedPosts took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.ok(postingList);
    }

    /**
     * POST /saved-posts/{postId} : Create a new saved post
     *
     * @param postId post to save
     * @param type   post type (post, answer)
     * @return ResponseEntity with status 201 (Created) if successfully saved post,
     *         or with status 400 (Bad Request) if the checks on type or post validity fail
     */
    @Operation(summary = "Save a message or an answer", description = "Changes nothing if the caller has already saved it.")
    @ApiResponse(responseCode = "201", description = "The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The caller has already saved 100 messages and answers.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The message or answer does not exist, or the caller may not read it.", content = @Content)
    @PostMapping("saved-posts/{postId}")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> savePost(@PathVariable Long postId,
            @Parameter(description = TYPE_DESCRIPTION, schema = @Schema(type = "string", allowableValues = { "post", "answer" })) @RequestParam(name = "type") String type) {
        PostingType postingType = PostingType.fromString(type);
        log.debug("POST savePost invoked for post {}", postId);
        long start = System.nanoTime();

        if (savedPostService.isMaximumSavedPostsReached()) {
            throw new BadRequestAlertException("The maximum amount of saved posts was reached.", ENTITY_NAME, "savedPostMaxReached");
        }

        User user = userRepository.getUser();
        // authorization checks: we need to verify that the user has access to the postings with the given IDs in postingIds
        // this is the case if the post is in a course wide channel or if the user is part of the OneToOne / Channel
        switch (postingType) {
            case POST -> postRepository.userHasAccessToAllPostsElseThrow(Set.of(postId), user.getId());
            case ANSWER -> answerPostRepository.userHasAccessToAllAnswerPostsElseThrow(Set.of(postId), user.getId());
        }

        var post = retrievePostingElseThrow(postId, postingType);
        // the posting has to belong to a course the user is a member of
        Course course = post.getCoursePostingBelongsTo();
        if (course == null) {
            throw new BadRequestAlertException("The posting does not belong to a course.", ENTITY_NAME, "postingWithoutCourse");
        }
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, user);

        savedPostService.savePostForCurrentUser(post);

        log.info("savePost took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    /**
     * DELETE /saved-posts/{postId} : Remove a saved post
     *
     * @param postId post to save
     * @param type   post type (post, answer)
     * @return ResponseEntity with status 204 (No content) if successfully deleted post,
     *         or with status 400 (Bad Request) if the checks on type or post validity fail
     */
    @Operation(summary = "Remove a saved message or answer")
    @ApiResponse(responseCode = "204", description = "The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The message or answer does not exist.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller has not saved the message or answer.", content = @Content)
    @DeleteMapping("saved-posts/{postId}")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> deleteSavedPost(@PathVariable Long postId,
            @Parameter(description = TYPE_DESCRIPTION, schema = @Schema(type = "string", allowableValues = { "post", "answer" })) @RequestParam(name = "type") String type) {
        PostingType postingType = PostingType.fromString(type);
        log.debug("DELETE deletePost invoked for post {}", postId);
        long start = System.nanoTime();

        // the user should only be able to delete their own saved posts, this is checked in removeSavedPostForCurrentUser

        var posting = retrievePostingElseThrow(postId, postingType);

        if (!savedPostService.removeSavedPostForCurrentUser(posting)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not allowed to delete this bookmark.");
        }

        log.info("deletePost took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.noContent().build();
    }

    /**
     * PUT /saved-posts/{postId}/{type} : Update the status of a saved post
     *
     * @param postId post to save
     * @param type   post type (post, answer)
     * @param status saved post status (progress, answer)
     * @return ResponseEntity with status 200 (Success) if successfully updated saved post status,
     *         or with status 400 (Bad Request) if the checks on type or post validity fail
     */
    @Operation(summary = "Change the status of a saved message or answer", description = "Changes nothing if the caller has not saved it.")
    @ApiResponse(responseCode = "200", description = "The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The message or answer does not exist.", content = @Content)
    @PutMapping("saved-posts/{postId}")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> putSavedPost(@PathVariable Long postId,
            @Parameter(description = TYPE_DESCRIPTION, schema = @Schema(type = "string", allowableValues = { "post", "answer" })) @RequestParam(name = "type") String type,
            @Parameter(schema = @Schema(type = "string", allowableValues = { "in_progress", "completed", "archived" })) @RequestParam(name = "status") String status) {
        PostingType postingType = PostingType.fromString(type);
        SavedPostStatus savedPostStatus = SavedPostStatus.fromString(status);
        log.debug("DELETE putSavedPost invoked for post {}", postId);
        long start = System.nanoTime();

        var posting = retrievePostingElseThrow(postId, postingType);

        savedPostService.updateStatusOfSavedPostForCurrentUser(posting, savedPostStatus);

        log.info("putSavedPost took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.ok().build();
    }

    private Posting retrievePostingElseThrow(long postId, PostingType postingType) throws BadRequestAlertException {
        Posting posting;
        try {
            if (postingType == PostingType.POST) {
                posting = postRepository.findPostOrMessagePostByIdElseThrow(postId);
            }
            else {
                posting = answerPostRepository.findAnswerPostOrMessageByIdElseThrow(postId);
            }
        }
        catch (EntityNotFoundException e) {
            log.error("Could not find post with id {} and type {}", postId, postingType, e);
            throw new BadRequestAlertException("The provided post could not be found.", ENTITY_NAME, "savedPostIdDoesNotExist");
        }

        return posting;
    }
}
