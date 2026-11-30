package de.tum.cit.aet.artemis.programming.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.localvc.service.GitTokenOverviewService;
import de.tum.cit.aet.artemis.programming.domain.GitTokenType;
import de.tum.cit.aet.artemis.programming.dto.GitTokenOverviewDTO;

/**
 * REST controller that lets a user view and revoke the git tokens they own (student and staff git tokens), for the user-settings token
 * overview. Every endpoint operates strictly on the current user's own tokens and never returns the token secret, only display metadata.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.GIT_CREDENTIALS)
@RestController
@RequestMapping("api/programming/")
public class GitTokenOverviewResource {

    private static final Logger log = LoggerFactory.getLogger(GitTokenOverviewResource.class);

    private static final String ENTITY_NAME = "gitToken";

    private final UserRepository userRepository;

    private final GitTokenOverviewService gitTokenOverviewService;

    public GitTokenOverviewResource(UserRepository userRepository, GitTokenOverviewService gitTokenOverviewService) {
        this.userRepository = userRepository;
        this.gitTokenOverviewService = gitTokenOverviewService;
    }

    /**
     * GET vcs-access-tokens : Returns all student and staff git tokens the current user owns as display-only overview entries. The token secret is never included. The client
     * (user settings) paginates the list.
     *
     * @return the current user's tokens as overview DTOs
     */
    @GetMapping("vcs-access-tokens")
    @EnforceAtLeastStudent
    public ResponseEntity<List<GitTokenOverviewDTO>> getGitTokens() {
        User user = userRepository.getUser();
        log.debug("REST request to get the git token overview of user {}", user.getLogin());
        return ResponseEntity.ok(gitTokenOverviewService.getTokenOverviewForUser(user.getId()));
    }

    /**
     * DELETE vcs-access-tokens/{vcsAccessTokenId} : Revokes a single git token the current user owns. Scoped to the current user, so a user can never revoke another user's
     * token. The next clone-dialog visit transparently re-mints a fresh token.
     *
     * @param gitTokenId   the id of the token to revoke
     * @param apiTokenType whether the token is a student or staff git token (disambiguates the id, which is only unique within its own token table)
     * @return 204 No Content
     */
    @DeleteMapping("vcs-access-tokens/{vcsAccessTokenId}")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> revokeGitToken(@PathVariable("vcsAccessTokenId") long gitTokenId, @RequestParam("tokenType") String apiTokenType) {
        User user = userRepository.getUser();
        GitTokenType tokenType = GitTokenType.fromApiValue(apiTokenType)
                .orElseThrow(() -> new BadRequestAlertException("Unsupported Git token type", ENTITY_NAME, "unsupportedGitTokenType"));
        log.debug("REST request to revoke {} git token {} of user {}", tokenType, gitTokenId, user.getLogin());
        gitTokenOverviewService.revokeToken(user.getId(), tokenType, gitTokenId);
        return ResponseEntity.noContent().build();
    }
}
