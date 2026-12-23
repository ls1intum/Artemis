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
     * @param expiresAt the latest moment a token of this session can be valid, including all rotations
     * @return the id of the session, which its tokens have to carry
     */
    public long startSession(String login, Instant startedAt, Instant expiresAt) {
        long userId = userRepository.findIdByLogin(login).orElseThrow(() -> new EntityNotFoundException("User", login));
        return userSessionRepository.save(new UserSession(userId, startedAt, expiresAt)).getId();
    }

    /**
     * Whether a token may still be used, as far as its session is concerned.
     *
     * @param sessionId the session named by the token, or {@code null} for a token that names none, because it was issued before sessions were stored or is a tool token created
     *                      from a session. Such a token is valid until
     *                      it expires.
     * @return false if the session was ended, has expired or does not exist
     */
    public boolean isActive(@Nullable Long sessionId) {
        return sessionId == null || userSessionRepository.existsByIdAndEndedAtIsNullAndExpiresAtAfter(sessionId, Instant.now());
    }

    public void endSession(long sessionId) {
        userSessionRepository.endById(sessionId, Instant.now());
    }
}
