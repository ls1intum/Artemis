package de.tum.cit.aet.artemis.core.dto.health;

import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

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
public record ServiceHealthDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String key, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String group,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, allowableValues = {
                "UP", "DEGRADED", "DOWN", "UNKNOWN" }) String status,
        @Nullable String product, @Nullable String version, @Nullable String url, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long responseTimeMs,
        @Nullable List<HealthMetricDTO> metrics, @Schema(description = "What else the service reports. The values can have any type.") @Nullable Map<String, Object> details,
        @ArraySchema(arraySchema = @Schema(description = "One status for each interval, the oldest first. Absent if the service has no history."), schema = @Schema(allowableValues = {
                "UP", "DEGRADED", "DOWN", "UNKNOWN", "NO_DATA" })) @Nullable List<String> history){

    /**
     * @param newHistory the status in each minute of the last 30 minutes
     * @return this service with another history
     */
    public ServiceHealthDTO withHistory(List<String> newHistory) {
        return new ServiceHealthDTO(key, group, status, product, version, url, responseTimeMs, metrics, details, newHistory);
    }
}
