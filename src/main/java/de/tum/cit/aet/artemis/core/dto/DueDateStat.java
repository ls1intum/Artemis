package de.tum.cit.aet.artemis.core.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Wrapper class for a two-component statistic
 * depending on the due-date of an exercise.
 * <p>
 * The schema name ends with DTO because only DTO schemas are part of the OpenAPI specification.
 */
@Schema(name = "DueDateStatDTO")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record DueDateStat(long inTime, long late) {
}
