package de.tum.cit.aet.artemis.plagiarism.web;

import java.net.URI;
import java.net.URISyntaxException;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.communication.dto.AnswerPostResponseDTO;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismAnswerPostCreateRequestDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismAnswerPostUpdateRequestDTO;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismAnswerPostService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for managing AnswerPost.
 */
@Conditional(PlagiarismEnabled.class)
@Lazy
@FeatureUsage(UserFeature.PLAGIARISM_CASES)
@RestController
@RequestMapping("api/plagiarism/")
public class PlagiarismAnswerPostResource {

    private static final Logger log = LoggerFactory.getLogger(PlagiarismAnswerPostResource.class);

    private final PlagiarismAnswerPostService plagiarismAnswerPostService;

    public PlagiarismAnswerPostResource(PlagiarismAnswerPostService plagiarismAnswerPostService) {
        this.plagiarismAnswerPostService = plagiarismAnswerPostService;
    }

    /**
     * POST /courses/{courseId}/answer-posts : Create a new answer post
     *
     * @param courseId id of the course the post belongs to
     * @param request  create payload carrying the parent post id and the new answer's content
     * @return ResponseEntity with status 201 (Created) containing the created answer post as a
     *         cycle-free DTO, or with status 400 (Bad Request) if the checks on user, course or
     *         associated post validity fail
     */
    @Operation(summary = "Answer the post of a plagiarism case")
    @ApiResponse(responseCode = "201", description = "The created answer")
    @ApiResponse(responseCode = "400", description = "The request names no post, the post does not belong to a plagiarism case, or a mention does not match a user.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not a member of the course, or is a tutor or editor who may not read the plagiarism case.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course or the post does not exist, or a student may not read the plagiarism case.", content = @Content)
    @ApiResponse(responseCode = "409", description = "The plagiarism case belongs to another course.", content = @Content)
    @PostMapping("courses/{courseId}/answer-posts")
    @EnforceAtLeastStudent
    public ResponseEntity<AnswerPostResponseDTO> createAnswerPost(@PathVariable Long courseId, @Valid @RequestBody PlagiarismAnswerPostCreateRequestDTO request)
            throws URISyntaxException {
        log.debug("POST createAnswerPost invoked for course {} with parent post {}", courseId, request.post() == null ? null : request.post().id());
        long start = System.nanoTime();
        AnswerPostResponseDTO createdAnswerPost = plagiarismAnswerPostService.createAnswerPost(courseId, request);
        log.info("createAnswerPost took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.created(new URI("/api/plagiarism/courses/" + courseId + "/answer-posts/" + createdAnswerPost.id())).body(createdAnswerPost);
    }

    /**
     * PUT /courses/{courseId}/answer-posts/{answerPostId} : Update an existing answer post with given id
     *
     * @param courseId     id of the course the answer post belongs to
     * @param answerPostId id of the answer post to update
     * @param request      update payload carrying the fields the caller may mutate
     * @return ResponseEntity with status 200 (OK) containing the updated answer post as a cycle-free
     *         DTO, or with status 400 (Bad Request) if the checks on user, course or associated post
     *         validity fail
     */
    @Operation(summary = "Edit an answer or mark it as resolving", description = "Only the author may change the text. The author of the post and instructors may mark an answer as resolving.")
    @ApiResponse(responseCode = "200", description = "The updated answer")
    @ApiResponse(responseCode = "400", description = "The post does not belong to a plagiarism case, or a mention does not match a user.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller may not change this answer.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course or the answer does not exist, or a student may not read the plagiarism case.", content = @Content)
    @ApiResponse(responseCode = "409", description = "The plagiarism case belongs to another course.", content = @Content)
    @PutMapping("courses/{courseId}/answer-posts/{answerPostId}")
    @EnforceAtLeastStudent
    public ResponseEntity<AnswerPostResponseDTO> updateAnswerPost(@PathVariable Long courseId, @PathVariable Long answerPostId,
            @RequestBody PlagiarismAnswerPostUpdateRequestDTO request) {
        log.debug("PUT updateAnswerPost invoked for course {} on answer post {}", courseId, answerPostId);
        long start = System.nanoTime();
        AnswerPostResponseDTO updatedAnswerPost = plagiarismAnswerPostService.updateAnswerPost(courseId, answerPostId, request);
        log.info("updatedAnswerPost took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.ok(updatedAnswerPost);
    }

    /**
     * DELETE /courses/{courseId}/posts/{id} : Delete an answer post by its id
     *
     * @param courseId     id of the course the post belongs to
     * @param answerPostId id of the answer post to delete
     * @return ResponseEntity with status 200 (OK),
     *         or 400 (Bad Request) if the checks on user or course validity fail
     */
    @Operation(summary = "Delete an answer")
    @ApiResponse(responseCode = "200", description = "The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The post does not belong to a plagiarism case.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller did not write this answer.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course or the answer does not exist, or a student may not read the plagiarism case.", content = @Content)
    @ApiResponse(responseCode = "409", description = "The plagiarism case belongs to another course.", content = @Content)
    @DeleteMapping("courses/{courseId}/answer-posts/{answerPostId}")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> deleteAnswerPost(@PathVariable Long courseId, @PathVariable Long answerPostId) {
        log.debug("PUT deleteAnswerPost invoked for course {} on post {}", courseId, answerPostId);
        long start = System.nanoTime();
        plagiarismAnswerPostService.deleteAnswerPostById(courseId, answerPostId);
        log.info("deleteAnswerPost took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.ok().build();
    }
}
