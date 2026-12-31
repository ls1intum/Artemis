package de.tum.cit.aet.artemis.core.dto.health;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import de.tum.cit.aet.artemis.core.service.connectors.HealthMetricUnit;

/**
 * One number that the health page shows next to a service, for example the build agents that are online or the free disk space.
 * <p>
 * The AI worker compiles this class too, and its build has no Swagger, so {@code JsonProperty} tells the specification which fields are always there.
 * It also makes reading strict: a stored check without one of these fields is refused, and the services are checked again.
 *
 * @param id    what is measured, the health page translates it with {@code health.metric.<id>}
 * @param unit  how the value is formatted
 * @param value the current value, or the used part if {@code max} is set
 * @param max   the total that {@code value} is part of, or {@code null} if the number stands alone
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record HealthMetricDTO(@JsonProperty(required = true) String id, @JsonProperty(required = true) HealthMetricUnit unit, @JsonProperty(required = true) long value,
        @Nullable Long max) {

    public static HealthMetricDTO count(String id, long value) {
        return new HealthMetricDTO(id, HealthMetricUnit.COUNT, value, null);
    }

    public static HealthMetricDTO count(String id, long value, long max) {
        return new HealthMetricDTO(id, HealthMetricUnit.COUNT, value, max);
    }

    public static HealthMetricDTO bytes(String id, long used, long total) {
        return new HealthMetricDTO(id, HealthMetricUnit.BYTES, used, total);
    }
}
