package de.tum.cit.aet.artemis.core.dto.health;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The health of the whole installation as the administrator sees it on the health page.
 *
 * @param status                 the overall status, {@code UP}, {@code DEGRADED} or {@code DOWN}
 * @param serviceCount           how many services were checked
 * @param degradedCount          how many services are {@code DEGRADED}
 * @param downCount              how many services are {@code DOWN} or {@code OUT_OF_SERVICE}
 * @param unknownCount           how many services could not be judged
 * @param checkedAt              when the services were checked
 * @param historyIntervalSeconds how long one entry of the history of a service covers
 * @param groups                 the services, grouped
 * @param ageSeconds             how old the result for the services of the cluster is, 0 for a check that was just made
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SystemHealthOverviewDTO(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "The worst status of a service. An unknown status does not count.", allowableValues = {
                "UP", "DEGRADED", "DOWN" }) String status,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int serviceCount, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int degradedCount,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int downCount, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int unknownCount,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant checkedAt,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "How many seconds one entry of the history of a service covers.") int historyIntervalSeconds,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<HealthGroupDTO> groups,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "How many seconds ago the services were checked.") int ageSeconds){
}
