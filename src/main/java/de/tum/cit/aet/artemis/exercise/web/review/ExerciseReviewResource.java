package de.tum.cit.aet.artemis.exercise.web.review;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Comparator;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastEditorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exercise.domain.review.Comment;
import de.tum.cit.aet.artemis.exercise.domain.review.CommentThread;
import de.tum.cit.aet.artemis.exercise.domain.review.CommentThreadGroup;
import de.tum.cit.aet.artemis.exercise.dto.review.CommentDTO;
import de.tum.cit.aet.artemis.exercise.dto.review.CommentThreadDTO;
import de.tum.cit.aet.artemis.exercise.dto.review.CommentThreadGroupDTO;
import de.tum.cit.aet.artemis.exercise.dto.review.CreateCommentThreadDTO;
import de.tum.cit.aet.artemis.exercise.dto.review.CreateCommentThreadGroupDTO;
import de.tum.cit.aet.artemis.exercise.dto.review.ExerciseReviewSummaryDTO;
import de.tum.cit.aet.artemis.exercise.dto.review.ReviewThreadSyncDTO;
import de.tum.cit.aet.artemis.exercise.dto.review.UpdateThreadResolvedStateDTO;
import de.tum.cit.aet.artemis.exercise.dto.review.UserCommentContentDTO;
import de.tum.cit.aet.artemis.exercise.service.ExerciseEditorSyncService;
import de.tum.cit.aet.artemis.exercise.service.review.ExerciseReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.EXERCISE_REVIEW)
@RestController
@RequestMapping("api/exercise/")
public class ExerciseReviewResource {

    private static final Logger log = LoggerFactory.getLogger(ExerciseReviewResource.class);

    private final ExerciseReviewService exerciseReviewService;

    private final ExerciseEditorSyncService exerciseEditorSyncService;

    public ExerciseReviewResource(ExerciseReviewService exerciseReviewService, ExerciseEditorSyncService exerciseEditorSyncService) {
        this.exerciseReviewService = exerciseReviewService;
        this.exerciseEditorSyncService = exerciseEditorSyncService;
    }

    /**
     * POST /exercises/:exerciseId/review-threads : Create a new comment thread for an exercise.
     *
     * @param exerciseId             the exercise id
     * @param createCommentThreadDTO the thread data
     * @return the created thread with its initial comment
     */
    @Operation(summary = "Create a review thread", description = "Creates the thread with its first comment.")
    @ApiResponse(responseCode = "201", description = "The created thread")
    @ApiResponse(responseCode = "400", description = "A required field is missing or invalid, the file path or the auxiliary repository does not fit the target, the exercise is not a programming exercise although the target is a repository, or the problem statement has no version.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least an editor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The exercise or the auxiliary repository does not exist.", content = @Content)
    @PostMapping("exercises/{exerciseId}/review-threads")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<CommentThreadDTO> createThread(@PathVariable long exerciseId, @Valid @NotNull @RequestBody CreateCommentThreadDTO createCommentThreadDTO)
            throws URISyntaxException {
        log.debug("REST request to create exercise review thread for exercise {}", exerciseId);
        ExerciseReviewService.ThreadCreationResult result = exerciseReviewService.createThread(exerciseId, createCommentThreadDTO);
        CommentThread savedThread = result.thread();
        Comment savedComment = result.comment();
        CommentThreadDTO createdThread = new CommentThreadDTO(savedThread, List.of(new CommentDTO(savedComment)));
        exerciseEditorSyncService.broadcastReviewThreadUpdate(exerciseId, ReviewThreadSyncDTO.threadCreated(createdThread));
        return ResponseEntity.created(new URI("/api/exercise/exercises/" + exerciseId + "/review-threads/" + savedThread.getId())).body(createdThread);
    }

    /**
     * Get one summary per reviewed programming exercise, without fetching each row's threads or comments.
     *
     * @param courseId the course being managed
     * @return review counts for non-exam programming exercises
     */
    @GetMapping("courses/{courseId}/programming-review-summaries")
    @EnforceAtLeastEditorInCourse
    public ResponseEntity<List<ExerciseReviewSummaryDTO>> getProgrammingReviewSummaries(@PathVariable long courseId) {
        return ResponseEntity.ok(exerciseReviewService.getProgrammingReviewSummaries(courseId));
    }

    /**
     * GET /exercises/:exerciseId/review-threads : Get all comment threads for an exercise with their comments.
     *
     * @param exerciseId the exercise id
     * @return list of comment threads with comments
     */
    @Operation(summary = "List the review threads of an exercise")
    @ApiResponse(responseCode = "200", description = "The threads with their comments")
    @ApiResponse(responseCode = "403", description = "The caller is not at least an editor in the course of the exercise.", content = @Content)
    @GetMapping("exercises/{exerciseId}/review-threads")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<List<CommentThreadDTO>> getThreads(@PathVariable long exerciseId) {
        log.debug("REST request to get exercise review threads for exercise {}", exerciseId);
        return ResponseEntity.ok(exerciseReviewService.findThreadsWithCommentsByExerciseId(exerciseId));
    }

    /**
     * POST /exercises/:exerciseId/review-thread-groups : Create a new comment thread group.
     *
     * @param exerciseId                  the exercise id
     * @param createCommentThreadGroupDTO the group data
     * @return the created group
     */
    @Operation(summary = "Group review threads")
    @ApiResponse(responseCode = "201", description = "The created group")
    @ApiResponse(responseCode = "400", description = "The request names fewer than two threads, or a thread does not exist, belongs to another exercise, or already has a group.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least an editor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The exercise does not exist.", content = @Content)
    @PostMapping("exercises/{exerciseId}/review-thread-groups")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<CommentThreadGroupDTO> createThreadGroup(@PathVariable long exerciseId,
            @Valid @NotNull @RequestBody CreateCommentThreadGroupDTO createCommentThreadGroupDTO) throws URISyntaxException {
        log.debug("REST request to create exercise review thread group for exercise {}", exerciseId);
        CommentThreadGroup savedGroup = exerciseReviewService.createGroup(exerciseId, createCommentThreadGroupDTO);
        List<Long> savedThreadIds = savedGroup.getThreads().stream().map(CommentThread::getId).sorted().toList();
        exerciseEditorSyncService.broadcastReviewThreadUpdate(exerciseId, ReviewThreadSyncDTO.groupUpdated(savedThreadIds, savedGroup.getId()));
        return ResponseEntity.created(new URI("/api/exercise/exercises/" + exerciseId + "/review-thread-groups/" + savedGroup.getId())).body(new CommentThreadGroupDTO(savedGroup));
    }

    /**
     * DELETE /exercises/:exerciseId/review-thread-groups/:groupId : Delete a comment thread group.
     *
     * @param exerciseId the exercise id
     * @param groupId    the group id
     * @return 204 No Content
     */
    @Operation(summary = "Delete a group of review threads", description = "Keeps the threads.")
    @ApiResponse(responseCode = "204", description = "The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The group belongs to another exercise.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least an editor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The group does not exist.", content = @Content)
    @DeleteMapping("exercises/{exerciseId}/review-thread-groups/{groupId}")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<Void> deleteThreadGroup(@PathVariable long exerciseId, @PathVariable long groupId) {
        log.debug("REST request to delete exercise review thread group {} for exercise {}", groupId, exerciseId);
        var threadIds = exerciseReviewService.deleteGroup(exerciseId, groupId);
        exerciseEditorSyncService.broadcastReviewThreadUpdate(exerciseId, ReviewThreadSyncDTO.groupUpdated(threadIds, null));
        return ResponseEntity.noContent().build();
    }

    /**
     * POST /exercises/:exerciseId/review-threads/:threadId/comments : Create a new user comment in a thread.
     *
     * @param exerciseId the exercise id
     * @param threadId   the thread id
     * @param content    the comment content
     * @return the created comment
     */
    @Operation(summary = "Reply to a review thread")
    @ApiResponse(responseCode = "201", description = "The created comment")
    @ApiResponse(responseCode = "400", description = "The text is missing or too long, or the thread belongs to another exercise.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least an editor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The thread does not exist.", content = @Content)
    @PostMapping("exercises/{exerciseId}/review-threads/{threadId}/comments")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<CommentDTO> createUserComment(@PathVariable long exerciseId, @PathVariable long threadId, @Valid @NotNull @RequestBody UserCommentContentDTO content)
            throws URISyntaxException {
        log.debug("REST request to create exercise review comment for thread {}", threadId);
        Comment savedComment = exerciseReviewService.createUserComment(exerciseId, threadId, content);
        CommentDTO createdComment = new CommentDTO(savedComment);
        exerciseEditorSyncService.broadcastReviewThreadUpdate(exerciseId, ReviewThreadSyncDTO.commentCreated(createdComment));
        return ResponseEntity.created(new URI("/api/exercise/exercises/" + exerciseId + "/review-comments/" + savedComment.getId())).body(createdComment);
    }

    /**
     * DELETE /exercises/:exerciseId/review-comments/:commentId : Delete a comment.
     *
     * @param exerciseId the exercise id
     * @param commentId  the comment id
     * @return 204 No Content
     */
    @Operation(summary = "Delete a review comment", description = "Also deletes the thread if it has no other comment.")
    @ApiResponse(responseCode = "204", description = "The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The comment belongs to another exercise.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least an editor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The comment does not exist.", content = @Content)
    @DeleteMapping("exercises/{exerciseId}/review-comments/{commentId}")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<Void> deleteComment(@PathVariable long exerciseId, @PathVariable long commentId) {
        log.debug("REST request to delete comment {} for exercise {}", commentId, exerciseId);
        exerciseReviewService.deleteComment(exerciseId, commentId);
        exerciseEditorSyncService.broadcastReviewThreadUpdate(exerciseId, ReviewThreadSyncDTO.commentDeleted(commentId));
        return ResponseEntity.noContent().build();
    }

    /**
     * PUT /exercises/:exerciseId/review-threads/:threadId/resolved : Update the resolved state of a thread.
     *
     * @param exerciseId the exercise id
     * @param threadId   the thread id
     * @param dto        the resolved state
     * @return the updated thread
     */
    @Operation(summary = "Resolve or reopen a review thread")
    @ApiResponse(responseCode = "200", description = "The updated thread")
    @ApiResponse(responseCode = "400", description = "The state is missing, or the thread belongs to another exercise.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least an editor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The thread does not exist.", content = @Content)
    @PutMapping("exercises/{exerciseId}/review-threads/{threadId}/resolved")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<CommentThreadDTO> updateThreadResolvedState(@PathVariable long exerciseId, @PathVariable long threadId,
            @Valid @NotNull @RequestBody UpdateThreadResolvedStateDTO dto) {
        log.debug("REST request to update resolved state of thread {} for exercise {}", threadId, exerciseId);
        CommentThread updated = exerciseReviewService.updateThreadResolvedState(exerciseId, threadId, dto);
        CommentThreadDTO updatedThread = new CommentThreadDTO(updated, CommentDTO.fromThread(updated));
        exerciseEditorSyncService.broadcastReviewThreadUpdate(exerciseId, ReviewThreadSyncDTO.threadUpdated(updatedThread));
        return ResponseEntity.ok(updatedThread);
    }

    /**
     * PUT /exercises/:exerciseId/review-thread-groups/:groupId/resolved : Update the resolved state of all threads in a group.
     *
     * @param exerciseId the exercise id
     * @param groupId    the group id
     * @param dto        the resolved state
     * @return updated group threads
     */
    @Operation(summary = "Resolve or reopen all threads of a group")
    @ApiResponse(responseCode = "200", description = "The threads of the group")
    @ApiResponse(responseCode = "400", description = "The state is missing, or the group belongs to another exercise.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least an editor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The group does not exist.", content = @Content)
    @PutMapping("exercises/{exerciseId}/review-thread-groups/{groupId}/resolved")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<List<CommentThreadDTO>> updateThreadGroupResolvedState(@PathVariable long exerciseId, @PathVariable long groupId,
            @Valid @NotNull @RequestBody UpdateThreadResolvedStateDTO dto) {
        log.debug("REST request to update resolved state of thread group {} for exercise {}", groupId, exerciseId);
        List<CommentThreadDTO> updatedThreads = exerciseReviewService.updateGroupResolvedState(exerciseId, groupId, dto).stream()
                .map(thread -> new CommentThreadDTO(thread, mapComments(thread))).toList();
        updatedThreads.forEach(updatedThread -> exerciseEditorSyncService.broadcastReviewThreadUpdate(exerciseId, ReviewThreadSyncDTO.threadUpdated(updatedThread)));
        return ResponseEntity.ok(updatedThreads);
    }

    /**
     * PUT /exercises/:exerciseId/review-comments/:commentId : Update a user comment's content.
     *
     * @param exerciseId the exercise id
     * @param commentId  the comment id
     * @param dto        the updated content
     * @return the updated comment
     */
    @Operation(summary = "Edit a review comment")
    @ApiResponse(responseCode = "200", description = "The updated comment")
    @ApiResponse(responseCode = "400", description = "The text is missing or too long, the comment was not written by a user, or it belongs to another exercise.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least an editor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The comment does not exist.", content = @Content)
    @PutMapping("exercises/{exerciseId}/review-comments/{commentId}")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<CommentDTO> updateUserCommentContent(@PathVariable long exerciseId, @PathVariable long commentId,
            @Valid @NotNull @RequestBody UserCommentContentDTO dto) {
        log.debug("REST request to update content of comment {} for exercise {}", commentId, exerciseId);
        Comment updated = exerciseReviewService.updateUserCommentContent(exerciseId, commentId, dto);
        CommentDTO updatedComment = new CommentDTO(updated);
        exerciseEditorSyncService.broadcastReviewThreadUpdate(exerciseId, ReviewThreadSyncDTO.commentUpdated(updatedComment));
        return ResponseEntity.ok(updatedComment);
    }

    /**
     * PUT /exercises/:exerciseId/review-comments/:commentId/inline-fix/applied : Mark a consistency inline-fix suggestion as applied.
     * This endpoint only updates the {@code applied} flag of the stored inline fix suggestion.
     *
     * @param exerciseId the exercise id
     * @param commentId  the consistency comment id
     * @return the updated comment
     */
    @Operation(summary = "Mark a suggested fix as applied", description = "Changes only the comment, not the code.")
    @ApiResponse(responseCode = "200", description = "The updated comment")
    @ApiResponse(responseCode = "400", description = "The comment has no suggested fix, or it belongs to another exercise.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least an editor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The comment does not exist.", content = @Content)
    @PutMapping("exercises/{exerciseId}/review-comments/{commentId}/inline-fix/applied")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<CommentDTO> markConsistencyInlineFixApplied(@PathVariable long exerciseId, @PathVariable long commentId) {
        log.debug("REST request to mark inline fix as applied for comment {} in exercise {}", commentId, exerciseId);
        Comment updated = exerciseReviewService.markConsistencyInlineFixApplied(exerciseId, commentId);
        CommentDTO updatedComment = new CommentDTO(updated);
        exerciseEditorSyncService.broadcastReviewThreadUpdate(exerciseId, ReviewThreadSyncDTO.commentUpdated(updatedComment));
        return ResponseEntity.ok(updatedComment);
    }

    private List<CommentDTO> mapComments(CommentThread thread) {
        if (thread.getComments() == null || thread.getComments().isEmpty()) {
            return List.of();
        }

        return thread.getComments().stream().sorted(Comparator.comparing(Comment::getCreatedDate, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Comment::getId,
                Comparator.nullsLast(Comparator.naturalOrder()))).map(CommentDTO::new).toList();
    }

}
