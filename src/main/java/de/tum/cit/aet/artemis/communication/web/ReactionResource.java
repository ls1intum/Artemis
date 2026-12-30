package de.tum.cit.aet.artemis.communication.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.URI;
import java.net.URISyntaxException;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.communication.domain.Reaction;
import de.tum.cit.aet.artemis.communication.dto.ReactionDTO;
import de.tum.cit.aet.artemis.communication.service.ReactionService;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for Reaction on Postings.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.MESSAGE_INTERACTIONS)
@RestController
@RequestMapping("api/communication/")
public class ReactionResource {

    private static final Logger log = LoggerFactory.getLogger(ReactionResource.class);

    private final ReactionService reactionService;

    public ReactionResource(ReactionService reactionService) {
        this.reactionService = reactionService;
    }

    /**
     * POST /courses/{courseId}/postings/reactions : Create a new reaction on a posting
     *
     * @param courseId    id of the course the posting that is reacted on belongs to
     * @param reactionDto reaction to create
     * @return a 201 (Created) with the created ReactionDTO in the body,
     *         or 409 (Conflict) if a database constraint prevents creating the reaction,
     *         or 400 (Bad Request) if validation of the DTO, courseId or postingId fails
     */
    @Operation(summary = "React to a message or an answer")
    @ApiResponse(responseCode = "201", description = "The created reaction")
    @ApiResponse(responseCode = "400", description = "The request has an ID, no emoji or no posting ID, the posting ID fits both a message and an answer in the course and postingType is missing, the posting belongs to another course, or communication is disabled in the course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller may not access the conversation.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course or the posting does not exist.", content = @Content)
    @ApiResponse(responseCode = "409", description = "The caller already added this reaction.", content = @Content)
    @PostMapping("courses/{courseId}/postings/reactions")
    @EnforceAtLeastStudent
    public ResponseEntity<ReactionDTO> createReaction(@PathVariable Long courseId, @Valid @RequestBody ReactionDTO reactionDto) throws URISyntaxException {
        try {
            Reaction createdReaction = reactionService.createReaction(courseId, reactionDto);
            URI location = new URI("/api/communication/courses/" + courseId + "/postings/reactions/" + createdReaction.getId());
            return ResponseEntity.created(location).body(new ReactionDTO(createdReaction));
        }
        catch (DataIntegrityViolationException ex) {
            // A duplicate reaction or another integrity violation means the requested reaction was not created.
            log.warn("Could not create reaction because of a database constraint", ex);
            return ResponseEntity.status(HttpStatus.CONFLICT).build();
        }
    }

    /**
     * DELETE /courses/{courseId}/posts/{id}/reactions/{reactionId} : Delete a reaction by its id
     *
     * @param courseId   id of the course the posting that is reacted on belongs to
     * @param reactionId id of the reaction to delete
     * @return ResponseEntity with status 200 (OK),
     *         or 400 (Bad Request) if the checks on user, course or posting validity fail
     */
    @Operation(summary = "Remove a reaction")
    @ApiResponse(responseCode = "200", description = "The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The reaction belongs to another course, or communication is disabled in the course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller did not add the reaction or may not access the conversation.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course or the reaction does not exist.", content = @Content)
    @DeleteMapping("courses/{courseId}/postings/reactions/{reactionId}")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> deleteReaction(@PathVariable long courseId, @PathVariable long reactionId) {
        // NOTE: the service method handles authorization checks and throws an exception if the user is not allowed to delete the reaction
        reactionService.deleteReactionByIdIfAllowedElseThrow(reactionId, courseId);
        return ResponseEntity.ok().build();
    }
}
