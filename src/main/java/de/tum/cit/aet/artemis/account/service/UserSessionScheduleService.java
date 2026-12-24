package de.tum.cit.aet.artemis.account.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE_AND_SCHEDULING;

import java.time.Instant;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.repository.UserSessionRepository;
import de.tum.cit.aet.artemis.core.service.UserSessionsEndedEvent;

@Lazy
@Service
@Profile(PROFILE_CORE_AND_SCHEDULING)
public class UserSessionScheduleService {

    private static final Logger log = LoggerFactory.getLogger(UserSessionScheduleService.class);

    private final UserSessionRepository userSessionRepository;

    private final ApplicationEventPublisher eventPublisher;

    public UserSessionScheduleService(UserSessionRepository userSessionRepository, ApplicationEventPublisher eventPublisher) {
        this.userSessionRepository = userSessionRepository;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Deletes the sessions that have expired. An ended session is kept until then, as its tokens are refused because of it. This also closes the websocket connections that are
     * still open, because their session expired or because a node missed that it ended.
     */
    @Scheduled(cron = "0 10 0 * * *")
    public void deleteExpiredSessions() {
        Instant now = Instant.now();
        Set<String> endedSessionIds = userSessionRepository.findIdsOfEndedOrExpired(now);
        int deleted = userSessionRepository.deleteExpired(now);
        eventPublisher.publishEvent(new UserSessionsEndedEvent(endedSessionIds));
        log.info("Deleted {} expired user sessions", deleted);
    }
}
