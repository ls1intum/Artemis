package de.tum.cit.aet.artemis.core.dto.health;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Services that belong together on the health page, for example everything the build system needs.
 *
 * @param id       the identifier of the group, the health page translates it with {@code health.group.<id>}
 * @param status   the worst status of a service in the group
 * @param services the services in the group
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record HealthGroupDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "The worst status of a service of the group.", allowableValues = {
                "UP", "DEGRADED", "DOWN", "UNKNOWN" }) String status,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<ServiceHealthDTO> services){
}
