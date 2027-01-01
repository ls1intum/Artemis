package de.tum.cit.aet.artemis.iris.service.pyris;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_SCHEDULING;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import de.tum.cit.aet.artemis.iris.config.IrisEnabled;

/**
 * Polls Pyris health on a fixed schedule so restarts are detected promptly.
 * <p>
 * This is the only place that passes the boot id of a health response to {@link PyrisRestartWatchService}.
 * A health check requested by a user or Actuator only reads. Without this poll, in-flight ingestion jobs
 * would wait for the staleness timeout after a Pyris restart instead of being re-dispatched immediately.
 */
@Conditional(IrisEnabled.class)
@Profile(PROFILE_SCHEDULING)
@Component
@Lazy
public class PyrisRestartWatchScheduler {

    private static final Logger log = LoggerFactory.getLogger(PyrisRestartWatchScheduler.class);

    private final PyrisHealthIndicator pyrisHealthIndicator;

    private final PyrisRestartWatchService restartWatchService;

    public PyrisRestartWatchScheduler(PyrisHealthIndicator pyrisHealthIndicator, PyrisRestartWatchService restartWatchService) {
        this.pyrisHealthIndicator = pyrisHealthIndicator;
        this.restartWatchService = restartWatchService;
    }

    /**
     * Fetches Pyris health every 30 seconds, without the cache, and passes on the boot id it reports. A failed fetch is reflected in the health
     * and has no boot id.
     */
    @Scheduled(fixedDelay = 30000, initialDelay = 60000)
    public void pollPyrisHealth() {
        try {
            pyrisHealthIndicator.health(false);
            restartWatchService.observeBootId(pyrisHealthIndicator.getBootId());
        }
        catch (Exception e) {
            log.debug("Scheduled Pyris health poll failed: {}", e.getMessage());
        }
    }
}
