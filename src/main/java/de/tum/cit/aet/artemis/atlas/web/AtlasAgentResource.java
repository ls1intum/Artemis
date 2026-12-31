package de.tum.cit.aet.artemis.atlas.web;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.atlas.config.AtlasLLMEnabled;
import de.tum.cit.aet.artemis.atlas.dto.atlasAgent.AtlasAgentChatRequestDTO;
import de.tum.cit.aet.artemis.atlas.dto.atlasAgent.AtlasAgentChatResponseDTO;
import de.tum.cit.aet.artemis.atlas.dto.atlasAgent.AtlasAgentHistoryMessageDTO;
import de.tum.cit.aet.artemis.atlas.service.AtlasAgentService;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastInstructorInCourse;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for Atlas Agent functionality.
 */
@Conditional(AtlasLLMEnabled.class)
@Lazy
@FeatureUsage(UserFeature.ATLAS_AGENT)
@RestController
@RequestMapping("api/atlas/agent/")
public class AtlasAgentResource {

    private static final String FORBIDDEN = "The caller is not at least an instructor in the course.";

    private final AtlasAgentService atlasAgentService;

    private final UserRepository userRepository;

    public AtlasAgentResource(AtlasAgentService atlasAgentService, UserRepository userRepository) {
        this.atlasAgentService = atlasAgentService;
        this.userRepository = userRepository;
    }

    /**
     * POST /courses/{courseId}/chat : Send a chat message to Atlas Agent
     * The sessionId is generated server-side based on the authenticated user and course for security.
     *
     * @param courseId the course ID for context
     * @param request  the chat request containing the message
     * @return the agent response
     */
    @PostMapping("courses/{courseId}/chat")
    @Operation(summary = "Send a message to the Atlas agent", description = "If the agent fails, the answer is an apology and not an error.")
    @ApiResponse(responseCode = "200", description = "The answer, with previews of the changes the agent proposes")
    @ApiResponse(responseCode = "400", description = "The message is blank or longer than 8000 characters.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<AtlasAgentChatResponseDTO> sendChatMessage(@PathVariable Long courseId, @Valid @RequestBody AtlasAgentChatRequestDTO request) {
        User user = userRepository.getUserWithAuthorities();
        String sessionId = atlasAgentService.generateSessionId(courseId, user.getId());

        AtlasAgentChatResponseDTO result = atlasAgentService.processChatMessage(request.message(), courseId, sessionId);
        return ResponseEntity.ok(result);
    }

    /**
     * GET /courses/{courseId}/chat/history : Get conversation history for the current user
     *
     * @param courseId the course ID
     * @return list of conversation messages
     */
    @GetMapping("courses/{courseId}/chat/history")
    @Operation(summary = "List your conversation with the Atlas agent")
    @ApiResponse(responseCode = "200", description = "The messages, the oldest first")
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<List<AtlasAgentHistoryMessageDTO>> getConversationHistory(@PathVariable Long courseId) {
        User user = userRepository.getUserWithAuthorities();
        String sessionId = atlasAgentService.generateSessionId(courseId, user.getId());

        List<AtlasAgentHistoryMessageDTO> history = atlasAgentService.getConversationHistoryAsDTO(sessionId);
        return ResponseEntity.ok(history);
    }
}
