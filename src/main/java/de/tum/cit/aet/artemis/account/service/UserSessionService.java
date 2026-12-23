package de.tum.cit.aet.artemis.account.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import de.tum.cit.aet.artemis.account.domain.UserSession;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.account.repository.UserSessionRepository;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.UserSessionsEndedEvent;
import de.tum.cit.aet.artemis.core.util.HttpRequestUtils;

/**
 * Keeps one row for every login, so that a session can be ended before its signed token expires.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class UserSessionService {

    private final UserSessionRepository userSessionRepository;

    private final UserRepository userRepository;

    private final ApplicationEventPublisher eventPublisher;

    public UserSessionService(UserSessionRepository userSessionRepository, UserRepository userRepository, ApplicationEventPublisher eventPublisher) {
        this.userSessionRepository = userSessionRepository;
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Starts a session in the client that sent the current request.
     *
     * @param login     the login of the user
     * @param startedAt when the user logged in
     * @param expiresAt the latest moment a token of this session can be valid, including all rotations
     * @return the id of the session, which its tokens have to carry
     */
    public String startSession(String login, Instant startedAt, Instant expiresAt) {
        return userSessionRepository.save(new UserSession(userId(login), startedAt, expiresAt, clientName())).getId();
    }

    /**
     * Gives every renewal of the same pre-upgrade token a single revocation point, even when requests arrive concurrently.
     *
     * @param digest    digest of the signed token, never the token itself
     * @param login     the authenticated user
     * @param startedAt original login time
     * @param expiresAt absolute session expiry
     * @return the shared session ID, or {@code null} if an earlier renewal was already logged out or expired
     */
    @Nullable
    public String sessionForLegacyToken(String digest, String login, Instant startedAt, Instant expiresAt) {
        userSessionRepository.insertLegacySessionIfAbsent(digest, userId(login), startedAt, expiresAt, clientName());
        return isActive(digest) ? digest : null;
    }

    private long userId(String login) {
        return userRepository.findIdByLogin(login).orElseThrow(() -> new EntityNotFoundException("User", login));
    }

    @Nullable
    private static String clientName() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes ? HttpRequestUtils.getClientName(attributes.getRequest()) : null;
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

    /**
     * Returns the active sessions of a user, the latest login first.
     *
     * @param userId the user
     * @return the sessions that neither ended nor expired
     */
    public List<UserSession> findActiveSessions(long userId) {
        return userSessionRepository.findAllByUserIdAndEndedAtIsNullAndExpiresAtAfterOrderByCreatedAtDesc(userId, Instant.now());
    }

    /**
     * Ends a session and closes its websocket connections.
     *
     * @param sessionId the session
     */
    public void endSession(String sessionId) {
        userSessionRepository.endById(sessionId, Instant.now());
        eventPublisher.publishEvent(new UserSessionsEndedEvent(Set.of(sessionId)));
    }

    /**
     * Ends the sessions of a user, so that none of their tokens is accepted any more, and closes their websocket connections.
     *
     * @param userId        the user
     * @param keptSessionId the session that stays active, or {@code null} to end all of them
     */
    public void endSessions(long userId, @Nullable String keptSessionId) {
        Set<String> endedSessionIds = findActiveSessionIds(userId);
        endedSessionIds.remove(keptSessionId);
        if (keptSessionId == null) {
            userSessionRepository.endAllByUserId(userId, Instant.now());
        }
        else {
            userSessionRepository.endOthersByUserId(userId, keptSessionId, Instant.now());
        }
        eventPublisher.publishEvent(new UserSessionsEndedEvent(endedSessionIds));
    }

    /**
     * Removes the sessions of a user who is being deleted. A token whose session does not exist is refused.
     *
     * @param userId the user
     */
    public void deleteSessions(long userId) {
        Set<String> deletedSessionIds = findActiveSessionIds(userId);
        userSessionRepository.deleteAllByUserId(userId);
        eventPublisher.publishEvent(new UserSessionsEndedEvent(deletedSessionIds));
    }

    private Set<String> findActiveSessionIds(long userId) {
        return findActiveSessions(userId).stream().map(UserSession::getId).collect(Collectors.toCollection(HashSet::new));
    }
}
