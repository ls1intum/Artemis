package de.tum.cit.aet.artemis.account.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Instant;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.UserSession;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.account.repository.UserSessionRepository;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;

/**
 * Keeps one row for every login, so that a session can be ended before its signed token expires.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class UserSessionService {

    private final UserSessionRepository userSessionRepository;

    private final UserRepository userRepository;

    public UserSessionService(UserSessionRepository userSessionRepository, UserRepository userRepository) {
        this.userSessionRepository = userSessionRepository;
        this.userRepository = userRepository;
    }

    /**
     * Starts a session.
     *
     * @param login     the login of the user
     * @param startedAt when the user logged in
     * @param expiresAt when the token of this login expires
     * @return the id of the session, which its tokens have to carry
     */
    public String startSession(String login, Instant startedAt, Instant expiresAt) {
        return userSessionRepository.save(new UserSession(userId(login), startedAt, expiresAt)).getId();
    }

    /**
     * Gives every renewal of the same pre-upgrade token a single revocation point, even when requests arrive concurrently.
     *
     * @param digest    digest of the signed token, never the token itself
     * @param login     the authenticated user
     * @param startedAt original login time
     * @param expiresAt when the renewed token expires
     * @return the shared session ID, or {@code null} if an earlier renewal was already logged out or expired
     */
    @Nullable
    public String sessionForLegacyToken(String digest, String login, Instant startedAt, Instant expiresAt) {
        userSessionRepository.insertLegacySessionIfAbsent(digest, userId(login), startedAt, expiresAt);
        return isActive(digest) ? digest : null;
    }

    /**
     * Keeps a session active until its renewed token expires.
     *
     * @param sessionId the session
     * @param expiresAt when the renewed token expires
     */
    public void extendSession(String sessionId, Instant expiresAt) {
        userSessionRepository.extendById(sessionId, expiresAt);
    }

    private long userId(String login) {
        return userRepository.findIdByLogin(login).orElseThrow(() -> new EntityNotFoundException("User", login));
    }

    /**
     * Whether a token may still be used, as far as its session is concerned.
     *
     * @param sessionId session named by the token, or {@code null} for a token issued before sessions were stored
     * @return false if the session was ended, has expired or does not exist
     */
    public boolean isActive(@Nullable String sessionId) {
        return sessionId == null || userSessionRepository.existsByIdAndEndedAtIsNullAndExpiresAtAfter(sessionId, Instant.now());
    }

    public void endSession(String sessionId) {
        userSessionRepository.endById(sessionId, Instant.now());
    }

    /**
     * Ends the sessions of a user, so that none of their tokens is accepted any more.
     *
     * @param userId        the user
     * @param keptSessionId the session that stays active, or {@code null} to end all of them
     */
    public void endSessions(long userId, @Nullable String keptSessionId) {
        if (keptSessionId == null) {
            userSessionRepository.endAllByUserId(userId, Instant.now());
        }
        else {
            userSessionRepository.endOthersByUserId(userId, keptSessionId, Instant.now());
        }
    }

    /**
     * Removes the sessions of a user who is being deleted. A token whose session does not exist is refused.
     *
     * @param userId the user
     */
    public void deleteSessions(long userId) {
        userSessionRepository.deleteAllByUserId(userId);
    }
}
