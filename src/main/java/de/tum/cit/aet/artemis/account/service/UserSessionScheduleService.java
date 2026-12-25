package de.tum.cit.aet.artemis.account.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE_AND_SCHEDULING;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.repository.UserSessionRepository;

@Lazy
@Service
@Profile(PROFILE_CORE_AND_SCHEDULING)
public class UserSessionScheduleService {

    private static final Logger log = LoggerFactory.getLogger(UserSessionScheduleService.class);

    private final UserSessionRepository userSessionRepository;

    public UserSessionScheduleService(UserSessionRepository userSessionRepository) {
        this.userSessionRepository = userSessionRepository;
    }

    /**
     * Keeps ended sessions until their tokens expire so that a renewal cannot recreate them.
     */
    @Scheduled(cron = "0 10 0 * * *")
    public void deleteExpiredSessions() {
        int deleted = userSessionRepository.deleteExpired(Instant.now());
        log.info("Deleted {} expired user sessions", deleted);
    }
}
