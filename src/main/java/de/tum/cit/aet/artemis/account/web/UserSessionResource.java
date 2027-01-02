package de.tum.cit.aet.artemis.account.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Objects;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.dto.UserSessionDTO;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.account.service.UserSessionService;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller with which users see where they are signed in and end their sessions.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.ACCOUNT_SETTINGS)
@RestController
@RequestMapping("api/account/")
public class UserSessionResource {

    private final UserSessionService userSessionService;

    private final UserRepository userRepository;

    public UserSessionResource(UserSessionService userSessionService, UserRepository userRepository) {
        this.userSessionService = userSessionService;
        this.userRepository = userRepository;
    }

    /**
     * GET /sessions : the active sessions of the current user.
     *
     * @return the sessions, the latest login first
     */
    @GetMapping("sessions")
    @EnforceAtLeastStudent
    @Operation(summary = "List the active sessions of the own account")
    @ApiResponse(responseCode = "200", description = "The sessions, the latest sign-in first.")
    public ResponseEntity<List<UserSessionDTO>> getSessions() {
        String currentSessionId = SecurityUtils.getCurrentSessionId();
        List<UserSessionDTO> sessions = userSessionService.findActiveSessions(userRepository.getUserIdElseThrow()).stream()
                .map(session -> new UserSessionDTO(session.getId(), session.getCreatedAt(), session.getClientName(), Objects.equals(session.getId(), currentSessionId))).toList();
        return ResponseEntity.ok(sessions);
    }

    /**
     * DELETE /sessions/{sessionId} : ends an active session of the current user.
     *
     * @param sessionId the session to end
     * @return 204 if the session was ended, 404 if the user has no such active session
     */
    @DeleteMapping("sessions/{sessionId}")
    @EnforceAtLeastStudent
    @Operation(summary = "End a session of the own account")
    @ApiResponse(responseCode = "204", description = "The session has ended.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The user has no such active session.", content = @Content)
    public ResponseEntity<Void> endSession(@PathVariable String sessionId) {
        boolean isOwnActiveSession = userSessionService.findActiveSessions(userRepository.getUserIdElseThrow()).stream().anyMatch(session -> session.getId().equals(sessionId));
        if (!isOwnActiveSession) {
            throw new EntityNotFoundException("UserSession", sessionId);
        }
        userSessionService.endSession(sessionId);
        return ResponseEntity.noContent().build();
    }

    /**
     * DELETE /sessions : ends all sessions of the current user, including the one of this request.
     *
     * @return 204 after the sessions were ended
     */
    @DeleteMapping("sessions")
    @EnforceAtLeastStudent
    @Operation(summary = "End all sessions of the own account", description = "Ends the session of this request too.")
    @ApiResponse(responseCode = "204", description = "The sessions have ended.", content = @Content)
    public ResponseEntity<Void> endAllSessions() {
        userSessionService.endSessions(userRepository.getUserIdElseThrow(), null);
        return ResponseEntity.noContent().build();
    }
}
