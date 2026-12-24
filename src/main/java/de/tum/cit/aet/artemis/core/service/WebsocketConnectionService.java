package de.tum.cit.aet.artemis.core.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import jakarta.annotation.PostConstruct;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import de.tum.cit.aet.artemis.account.repository.UserSessionRepository;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.topic.DistributedTopic;

/**
 * Closes the open websocket connections of user sessions that ended. The token is only checked when a connection is opened, so without this an open connection would keep
 * receiving messages. Every node knows its own connections, so the ended sessions are announced to all of them.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class WebsocketConnectionService {

    /** The browser stops reconnecting only for this reason. Other policy violations can have unrelated causes. */
    public static final CloseStatus SESSION_ENDED = CloseStatus.POLICY_VIOLATION.withReason("Session ended");

    private static final Logger log = LoggerFactory.getLogger(WebsocketConnectionService.class);

    private static final String ENDED_SESSIONS_TOPIC = "endedUserSessions";

    private final DistributedDataProvider distributedDataProvider;

    private final UserSessionRepository userSessionRepository;

    /** The connections of this node by user session. */
    private final Map<String, Set<WebSocketSession>> connections = new ConcurrentHashMap<>();

    private final AtomicLong revocationVersion = new AtomicLong();

    private DistributedTopic<HashSet<String>> endedSessionsTopic;

    public WebsocketConnectionService(DistributedDataProvider distributedDataProvider, UserSessionRepository userSessionRepository) {
        this.distributedDataProvider = distributedDataProvider;
        this.userSessionRepository = userSessionRepository;
    }

    /**
     * Subscribes to the sessions that end on other nodes. A node without connections has nothing to close, so it is enough that the first connection creates this service.
     */
    @PostConstruct
    public void subscribe() {
        endedSessionsTopic = distributedDataProvider.getTopic(ENDED_SESSIONS_TOPIC);
        endedSessionsTopic.addMessageListener(this::closeLocalConnections);
    }

    /**
     * @return the local version of session end notifications, used to detect a logout during an upgrade
     */
    public long revocationVersion() {
        return revocationVersion.get();
    }

    /**
     * Remembers an open connection.
     *
     * @param userSessionId the user session whose token opened it
     * @param connection    the connection
     */
    public void add(String userSessionId, WebSocketSession connection) {
        connections.compute(userSessionId, (_, existing) -> {
            Set<WebSocketSession> ofSession = existing == null ? ConcurrentHashMap.newKeySet() : existing;
            ofSession.add(connection);
            return ofSession;
        });
    }

    /**
     * Forgets a connection that was closed.
     *
     * @param userSessionId the user session whose token opened it
     * @param connection    the connection
     */
    public void remove(String userSessionId, WebSocketSession connection) {
        connections.computeIfPresent(userSessionId, (_, existing) -> {
            existing.remove(connection);
            return existing.isEmpty() ? null : existing;
        });
    }

    /**
     * Checks only sessions with open connections on this node. A renewal on another node can extend a session past the expiry of the token used for the handshake.
     * This also closes connections if this node missed a logout notification.
     */
    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.MINUTES)
    public void closeInactiveSessions() {
        Set<String> inactive = new HashSet<>(connections.keySet());
        if (inactive.isEmpty()) {
            return;
        }
        inactive.removeAll(userSessionRepository.findActiveIds(inactive, Instant.now()));
        if (!inactive.isEmpty()) {
            closeLocalConnections(inactive);
        }
    }

    /**
     * Closes the connections on all nodes without making the logout wait for the distributed topic.
     *
     * @param event names the sessions that ended
     */
    @Async
    @EventListener
    public void closeConnections(UserSessionsEndedEvent event) {
        Set<String> userSessionIds = event.userSessionIds();
        if (userSessionIds.isEmpty()) {
            return;
        }
        // here first, so that this node does not depend on the topic
        closeLocalConnections(userSessionIds);
        try {
            endedSessionsTopic.publish(new HashSet<>(userSessionIds));
        }
        catch (RuntimeException e) {
            // The sessions have ended and their tokens are refused, so ending them must not fail.
            log.warn("Could not announce {} ended user sessions. Other nodes will close their connections at the next session check", userSessionIds.size(), e);
        }
    }

    private void closeLocalConnections(Set<String> userSessionIds) {
        revocationVersion.incrementAndGet();
        for (String userSessionId : userSessionIds) {
            Set<WebSocketSession> ofSession = connections.remove(userSessionId);
            if (ofSession != null) {
                ofSession.forEach(WebsocketConnectionService::close);
            }
        }
    }

    private static void close(WebSocketSession connection) {
        try {
            connection.close(SESSION_ENDED);
        }
        catch (IOException | RuntimeException e) {
            log.debug("Could not close the websocket connection {}", connection.getId(), e);
        }
    }
}
