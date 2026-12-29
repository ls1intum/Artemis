package de.tum.cit.aet.artemis.communication.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.domain.ForwardedMessage;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.dto.ForwardedMessageDTO;
import de.tum.cit.aet.artemis.communication.dto.ForwardedMessagesGroupDTO;
import de.tum.cit.aet.artemis.communication.repository.AnswerPostRepository;
import de.tum.cit.aet.artemis.communication.repository.ForwardedMessageRepository;
import de.tum.cit.aet.artemis.communication.repository.PostRepository;
import de.tum.cit.aet.artemis.communication.service.ForwardedMessageService;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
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

/**
 * REST controller for managing ForwardedMessages.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.MESSAGE_INTERACTIONS)
@RestController
@RequestMapping(value = "api/communication/")
public class ForwardedMessageResource {

    private static final Logger log = LoggerFactory.getLogger(ForwardedMessageResource.class);

    private static final String ENTITY_NAME = "forwardedMessage";

    private final ForwardedMessageRepository forwardedMessageRepository;

    private final PostRepository postRepository;

    private final AnswerPostRepository answerPostRepository;

    private final UserRepository userRepository;

    private final ForwardedMessageService forwardedMessageService;

    public ForwardedMessageResource(ForwardedMessageRepository forwardedMessageRepository, PostRepository postRepository, AnswerPostRepository answerPostRepository,
            UserRepository userRepository, ForwardedMessageService forwardedMessageService) {
        this.forwardedMessageRepository = forwardedMessageRepository;
        this.postRepository = postRepository;
        this.answerPostRepository = answerPostRepository;
        this.userRepository = userRepository;
        this.forwardedMessageService = forwardedMessageService;
    }

    /**
     * POST /forwarded-messages : Create a new forwarded message.
     *
     * @param forwardedMessageDTO the forwarded message to create.
     * @return the ResponseEntity with status 201 (Created) and with the body containing the new forwarded message,
     *         or with status 400 (Bad Request) if the forwarded message already has an ID.
     * @throws BadRequestAlertException if the forwarded message already has an ID.
     */
    @Operation(summary = "Attach an existing message or answer to a new one", description = "Forwards the source in a message or answer that the caller wrote before.")
    @ApiResponse(responseCode = "201", description = "The created link between the source and the destination")
    @ApiResponse(responseCode = "400", description = "The request has an ID, does not name exactly one destination, or the source and the destination belong to different courses.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The source or the destination does not exist, the caller may not read the source, did not write the destination, or may not write in its conversation.", content = @Content)
    @PostMapping("forwarded-messages")
    @EnforceAtLeastStudent
    public ResponseEntity<ForwardedMessageDTO> createForwardedMessage(@RequestBody ForwardedMessageDTO forwardedMessageDTO) throws URISyntaxException {
        log.debug("POST createForwardedMessage invoked with forwardedMessageDTO: {}", forwardedMessageDTO.toString());
        long start = System.nanoTime();

        User user = userRepository.getUserWithCourseRolesAndAuthorities();

        // Rejects creation of forwarded messages that already have an ID, since new entries must not be pre-existing.
        if (forwardedMessageDTO.id() != null) {
            throw new BadRequestAlertException("A new forwarded message cannot already have an ID", ENTITY_NAME, "idExists");
        }

        ForwardedMessage forwardedMessage = forwardedMessageDTO.toEntity();
        ForwardedMessage savedMessage = forwardedMessageService.create(forwardedMessage, user);

        log.info("createForwardedMessage took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.created(new URI("/api/communication/forwarded-messages/" + savedMessage.getId())).body(new ForwardedMessageDTO(savedMessage));
    }

    /**
     * GET /forwarded-messages : Retrieve forwarded messages grouped by their destination IDs.
     *
     * @param postingIds a set of destination IDs (either post or answer IDs) for which forwarded messages should be retrieved.
     * @param type       the type of destination ('post' or 'answer') to specify whether the IDs belong to posts or answers.
     * @return the ResponseEntity with status 200 (OK) and a list of ForwardedMessagesGroupDTO objects,
     *         where each object contains a destination ID and the associated forwarded messages.
     * @throws BadRequestAlertException if the type parameter is invalid or unsupported.
     */
    @Operation(summary = "List what messages or answers forward", description = "Leaves out the messages and answers that forward nothing.")
    @ApiResponse(responseCode = "200", description = "One group for each message or answer that forwards something")
    @ApiResponse(responseCode = "400", description = "The request names no message or answer.", content = @Content)
    @ApiResponse(responseCode = "403", description = "A message or answer does not exist, or the caller may not read it.", content = @Content)
    @GetMapping("forwarded-messages")
    @EnforceAtLeastStudent
    public ResponseEntity<List<ForwardedMessagesGroupDTO>> getForwardedMessages(
            @Parameter(description = "IDs of the messages or answers, separated by commas", array = @ArraySchema(schema = @Schema(implementation = Long.class)), explode = Explode.FALSE) @RequestParam Set<Long> postingIds,
            @Parameter(description = "Whether the IDs belong to messages or answers. The saved messages spell the same values in lower case.", schema = @Schema(implementation = PostingType.class)) @RequestParam String type) {
        PostingType postingType = PostingType.fromString(type);
        log.debug("GET getForwardedMessages invoked with postingIds {} and type {}", postingIds, type);
        long start = System.nanoTime();

        // Ensure that the provided 'type' parameter is either 'post' or 'answer'.
        if (postingType != PostingType.POST && postingType != PostingType.ANSWER) {
            throw new BadRequestAlertException("Invalid type provided. Must be 'post' or 'answer'.", ENTITY_NAME, "invalidType");
        }

        // Rejects requests with no posting IDs, as forwarding data can't be retrieved without at least one destination ID
        if (postingIds.isEmpty()) {
            throw new BadRequestAlertException("Posting IDs cannot be empty when getting forwarded messages.", ENTITY_NAME, "emptyPostingIds");
        }

        User user = userRepository.getUser();

        // authorization checks: we need to verify that the user has access to the postings with the given IDs in postingIds
        // this is the case if the post is in a course wide channel or if the user is part of the OneToOne / Channel
        switch (postingType) {
            case POST -> postRepository.userHasAccessToAllPostsElseThrow(postingIds, user.getId());
            case ANSWER -> answerPostRepository.userHasAccessToAllAnswerPostsElseThrow(postingIds, user.getId());
        }

        // Fetch all forwarded messages pointing to the given destination posts or answer posts.
        Set<ForwardedMessage> forwardedMessages = switch (postingType) {
            case POST -> forwardedMessageRepository.findAllByDestinationPostIds(postingIds);
            case ANSWER -> forwardedMessageRepository.findAllByDestinationAnswerPostIds(postingIds);
        };

        // Group forwarded messages by destination ID and convert them to DTOs
        List<ForwardedMessagesGroupDTO> result = forwardedMessages.stream()
                .collect(Collectors.groupingBy(fm -> postingType == PostingType.POST ? fm.getDestinationPost().getId() : fm.getDestinationAnswerPost().getId(),
                        Collectors.mapping(ForwardedMessageDTO::new, Collectors.toSet())))
                .entrySet().stream().map(entry -> new ForwardedMessagesGroupDTO(entry.getKey(), entry.getValue())).toList();

        log.info("getForwardedMessages took {}", TimeLogUtil.formatDurationFrom(start));
        return ResponseEntity.ok(result);
    }
}
