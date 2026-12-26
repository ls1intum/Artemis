package de.tum.cit.aet.artemis.core.dto.health;

import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The health of one service that Artemis depends on or talks to.
 *
 * @param key            the name of the health indicator, for example {@code db} or {@code athena}
 * @param group          the group the service is shown in, see {@link HealthGroupDTO}
 * @param status         {@code UP}, {@code DEGRADED}, {@code DOWN} or {@code UNKNOWN}; {@code OUT_OF_SERVICE} is reported as {@code DOWN}
 * @param product        the exact product name, if the indicator knows it
 * @param version        the version of the product, if the indicator or the external system reports it
 * @param url            where the service is reachable, if it is a remote service
 * @param responseTimeMs how long the check took
 * @param metrics        the numbers worth showing without opening the details
 * @param details        everything else the indicator reports, shown in the detail dialog
 * @param history        the status in each minute of the last 30 minutes, oldest first, {@code NO_DATA} where nothing was recorded
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ServiceHealthDTO(String key, String group, String status, @Nullable String product, @Nullable String version, @Nullable String url, long responseTimeMs,
        List<HealthMetricDTO> metrics, Map<String, Object> details, List<String> history) {

    /**
     * @param newHistory the status in each minute of the last 30 minutes
     * @return this service with another history
     */
    public ServiceHealthDTO withHistory(List<String> newHistory) {
        return new ServiceHealthDTO(key, group, status, product, version, url, responseTimeMs, metrics, details, newHistory);
    }
}
