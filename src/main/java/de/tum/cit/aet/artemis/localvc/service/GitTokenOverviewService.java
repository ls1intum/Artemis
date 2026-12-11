package de.tum.cit.aet.artemis.localvc.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.programming.domain.GitTokenType;
import de.tum.cit.aet.artemis.programming.dto.GitTokenOverviewDTO;
import de.tum.cit.aet.artemis.programming.repository.StaffGitTokenRepository;
import de.tum.cit.aet.artemis.programming.repository.StudentGitTokenRepository;

/**
 * Provides a user with an overview of the git tokens they own (student tokens plus staff tokens) and lets them revoke individual tokens. Only ever
 * operates on the current user's own tokens; it never exposes the token secret, only display metadata.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class GitTokenOverviewService {

    private final StudentGitTokenRepository studentGitTokenRepository;

    private final StaffGitTokenRepository staffGitTokenRepository;

    public GitTokenOverviewService(StudentGitTokenRepository studentGitTokenRepository, StaffGitTokenRepository staffGitTokenRepository) {
        this.studentGitTokenRepository = studentGitTokenRepository;
        this.staffGitTokenRepository = staffGitTokenRepository;
    }

    /**
     * Returns all git tokens the given user owns as display-only overview projections, in a stable order (by exercise title, then
     * token type, then id). The number of tokens per user is small, so the two token tables are merged and sorted in application code.
     *
     * @param userId the id of the user whose tokens are listed
     * @return the user's tokens as overview DTOs
     */
    public List<GitTokenOverviewDTO> getTokenOverviewForUser(long userId) {
        List<GitTokenOverviewDTO> tokens = new ArrayList<>(studentGitTokenRepository.findOverviewsByUserId(userId));
        tokens.addAll(staffGitTokenRepository.findOverviewsByUserId(userId));
        tokens.sort(Comparator.comparing(GitTokenOverviewDTO::courseTitle, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                .thenComparing(GitTokenOverviewDTO::exerciseTitle, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)).thenComparing(GitTokenOverviewDTO::tokenType)
                .thenComparingLong(GitTokenOverviewDTO::id));
        return tokens;
    }

    /**
     * Revokes (deletes) a single token the user owns. The delete is scoped to {@code (id, userId)}, so a user can never revoke another user's token. The next clone-dialog visit
     * transparently re-mints a fresh token via the existing get-or-create flow.
     *
     * @param userId    the id of the user revoking one of their own tokens
     * @param tokenType whether the token is a student or staff git token
     * @param tokenId   the id of the token to revoke
     * @throws EntityNotFoundException if the user does not own a token of that type with that id
     */
    public void revokeToken(long userId, GitTokenType tokenType, long tokenId) {
        int deletedRows = switch (tokenType) {
            case STUDENT -> studentGitTokenRepository.deleteByIdAndUserId(tokenId, userId);
            case STAFF -> staffGitTokenRepository.deleteByIdAndUserId(tokenId, userId);
        };
        if (deletedRows == 0) {
            throw new EntityNotFoundException("Git token", tokenId);
        }
    }
}
