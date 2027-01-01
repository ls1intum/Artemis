package de.tum.cit.aet.artemis.admin.dto;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One data entry of an audit event together with the event. An event without data has one row without name and value.
 *
 * @param id             the id of the event
 * @param auditEventDate when the event happened
 * @param principal      the login of the user the event belongs to
 * @param auditEventType the type of the event
 * @param dataName       the name of the data entry
 * @param dataValue      the value of the data entry
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AuditLogEventRowDTO(Long id, Instant auditEventDate, String principal, String auditEventType, @Nullable String dataName, @Nullable String dataValue) {
}
