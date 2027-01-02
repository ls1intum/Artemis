package de.tum.cit.aet.artemis.account.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.config.AgentAccessEnabled;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.dto.AgentTokenDTO;
import de.tum.cit.aet.artemis.account.dto.CreateAgentTokenDTO;
import de.tum.cit.aet.artemis.account.dto.CreatedAgentTokenDTO;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.account.service.AgentTokenService;
import de.tum.cit.aet.artemis.core.security.allowedScopes.AgentScope;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.jwt.JWTFilter;
import de.tum.cit.aet.artemis.core.security.jwt.JwtWithSource;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for managing the agent tokens of the current user. Present only when agent access is enabled.
 * <p>
 * None of these endpoints is annotated with {@code @AllowedScopes}, so a token can never be used to manage tokens.
 */
@Profile(PROFILE_CORE)
@Conditional(AgentAccessEnabled.class)
@Lazy
@FeatureUsage(UserFeature.AGENT_ACCESS)
@RestController
@RequestMapping("api/account/")
public class AgentTokenResource {

    private final AgentTokenService agentTokenService;

    private final UserRepository userRepository;

    private final TokenProvider tokenProvider;

    public AgentTokenResource(AgentTokenService agentTokenService, UserRepository userRepository, TokenProvider tokenProvider) {
        this.agentTokenService = agentTokenService;
        this.userRepository = userRepository;
        this.tokenProvider = tokenProvider;
    }

    /**
     * GET /agent-tokens : the active tokens of the current user.
     *
     * @return the tokens, without secrets
     */
    @GetMapping("agent-tokens")
    @EnforceAtLeastStudent
    @Operation(summary = "List the agent tokens of the own account", description = "Contains every token that has not been revoked, also those that no longer work, for example because they have expired.")
    @ApiResponse(responseCode = "200", description = "The tokens without their secrets.")
    public ResponseEntity<List<AgentTokenDTO>> getAgentTokens() {
        User user = userRepository.getUser();
        return ResponseEntity.ok(agentTokenService.list(user));
    }

    /**
     * GET /agent-token-scopes : the scope names a token can be limited to.
     *
     * @return the scope names
     */
    @GetMapping("agent-token-scopes")
    @EnforceAtLeastStudent
    @Operation(summary = "List the scopes an agent token can have")
    @ApiResponse(responseCode = "200", description = "The names of the scopes.")
    public ResponseEntity<List<String>> getAgentTokenScopes() {
        return ResponseEntity.ok(Arrays.stream(AgentScope.values()).map(AgentScope::getValue).toList());
    }

    /**
     * POST /agent-tokens : creates a token for the current user.
     *
     * @param request     the name, scopes and lifetime
     * @param httpRequest the request, which tells when the session that asks for the token was established
     * @return the token with its secret, which is shown only in this response
     * @throws URISyntaxException if the location header cannot be built
     */
    @PostMapping("agent-tokens")
    @EnforceAtLeastStudent
    @Operation(summary = "Create an agent token")
    @ApiResponse(responseCode = "201", description = "The token with its secret, which no other response contains.")
    @ApiResponse(responseCode = "400", description = "The name, a scope or the lifetime is invalid, or the user has too many tokens.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The user is an administrator or is neither an instructor nor an editor of any course, or the credentials of the account changed after this sign-in.", content = @Content)
    public ResponseEntity<CreatedAgentTokenDTO> createAgentToken(@Valid @RequestBody CreateAgentTokenDTO request, HttpServletRequest httpRequest) throws URISyntaxException {
        User user = userRepository.getUser();
        CreatedAgentTokenDTO created = agentTokenService.create(user, request, sessionStartedAt(httpRequest));
        return ResponseEntity.created(new URI("/api/account/agent-tokens/" + created.token().id())).body(created);
    }

    /**
     * When the session of a request was originally established, which a token rotation keeps, or {@code null} if the request carries no session token.
     */
    @Nullable
    private Instant sessionStartedAt(HttpServletRequest httpRequest) {
        JwtWithSource jwt = JWTFilter.extractValidJwt(httpRequest, tokenProvider);
        return jwt == null ? null : tokenProvider.getIssuedAtDate(jwt.jwt()).toInstant();
    }

    /**
     * DELETE /agent-tokens/{tokenId} : revokes a token of the current user.
     *
     * @param tokenId the token to revoke
     * @return 204 if the token was revoked, 404 if the user has no such active token
     */
    @DeleteMapping("agent-tokens/{tokenId}")
    @EnforceAtLeastStudent
    @Operation(summary = "Revoke an agent token")
    @ApiResponse(responseCode = "204", description = "The token is revoked.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The user has no such token, or it is already revoked.", content = @Content)
    public ResponseEntity<Void> revokeAgentToken(@PathVariable long tokenId) {
        User user = userRepository.getUser();
        agentTokenService.revoke(user, tokenId);
        return ResponseEntity.noContent().build();
    }
}
