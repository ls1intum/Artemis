package de.tum.cit.aet.artemis.core.dto.health;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Services that belong together on the health page, for example everything the build system needs.
 *
 * @param id       the identifier of the group, the health page translates it with {@code health.group.<id>}
 * @param status   the worst status of a service in the group
 * @param services the services in the group
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record HealthGroupDTO(String id, String status, List<ServiceHealthDTO> services) {
}
