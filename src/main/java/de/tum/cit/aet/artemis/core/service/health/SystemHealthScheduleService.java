package de.tum.cit.aet.artemis.core.service.health;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE_AND_SCHEDULING;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Records the status of every service once a minute, so that the health page can show how it looked over the last 30 minutes.
 * <p>
 * Only the scheduling node records, so the external systems are checked once per minute for the whole cluster and not once per node. The entries go into the distributed
 * data, so every node shows the same history.
 */
@Lazy
@Service
@Profile(PROFILE_CORE_AND_SCHEDULING)
public class SystemHealthScheduleService {

    private static final Logger log = LoggerFactory.getLogger(SystemHealthScheduleService.class);

    private final SystemHealthService systemHealthService;

    private final boolean enabled;

    public SystemHealthScheduleService(SystemHealthService systemHealthService, @Value("${artemis.health.sampling-enabled:true}") boolean enabled) {
        this.systemHealthService = systemHealthService;
        this.enabled = enabled;
    }

    /**
     * Records one entry of the history, once per {@link SystemHealthService#SAMPLE_INTERVAL}. The checks run at a fixed rate and not with a fixed delay after the previous
     * run, because a delay adds the duration of the checks to every interval, which sooner or later skips a minute and leaves a gap in the strip. A run that takes longer
     * than the interval does not overlap with the next one, the scheduler starts that one when this one has finished. The recording can be switched off with
     * {@code artemis.health.sampling-enabled}, which the tests do.
     */
    @Scheduled(fixedRateString = "PT1M", initialDelayString = "PT30S")
    public void sample() {
        if (!enabled) {
            return;
        }
        try {
            systemHealthService.recordSample();
        }
        catch (RuntimeException e) {
            // The history is a convenience, a failed sample is a gap in the strip and nothing more
            log.warn("The health sample could not be recorded: {}", e.getMessage());
        }
    }
}
