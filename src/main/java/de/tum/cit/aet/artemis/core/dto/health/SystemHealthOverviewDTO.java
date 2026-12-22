package de.tum.cit.aet.artemis.core.dto.health;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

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
public record SystemHealthOverviewDTO(String status, int serviceCount, int degradedCount, int downCount, int unknownCount, Instant checkedAt, int historyIntervalSeconds,
        List<HealthGroupDTO> groups, int ageSeconds) {
}
