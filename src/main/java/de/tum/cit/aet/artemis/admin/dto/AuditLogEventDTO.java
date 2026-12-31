package de.tum.cit.aet.artemis.admin.dto;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * An event read from one of the three audit logs, so that the readers treat all of them alike.
 *
 * @param id             the id of the event, unique only within its log
 * @param auditEventDate when the event happened
 * @param principal      the login of the user the event belongs to
 * @param auditEventType the type of the event
 * @param data           the additional data of the event, empty if there is none
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AuditLogEventDTO(Long id, Instant auditEventDate, String principal, String auditEventType, Map<String, String> data) {

    /**
     * Puts the rows of a query, one per data entry, together to events.
     *
     * @param rows the rows of the events
     * @return the events in the order in which the rows name them first
     */
    public static List<AuditLogEventDTO> of(Collection<AuditLogEventRowDTO> rows) {
        Map<Long, AuditLogEventDTO> events = new LinkedHashMap<>();
        for (AuditLogEventRowDTO row : rows) {
            AuditLogEventDTO event = events.computeIfAbsent(row.id(), id -> new AuditLogEventDTO(id, row.auditEventDate(), row.principal(), row.auditEventType(), new HashMap<>()));
            if (row.dataName() != null && row.dataValue() != null) {
                event.data().put(row.dataName(), row.dataValue());
            }
        }
        return new ArrayList<>(events.values());
    }
}
