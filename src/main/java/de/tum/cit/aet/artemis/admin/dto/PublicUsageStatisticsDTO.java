package de.tum.cit.aet.artemis.admin.dto;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The public usage statistics of the last semesters, newest first.
 *
 * @param generatedAt the time the numbers were computed, they are cached for about one hour
 * @param semesters   one entry per semester, newest first
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PublicUsageStatisticsDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "When the numbers were computed.") Instant generatedAt,
        @Schema(description = "The newest semester first. Absent if there is none.") @Nullable List<UsageSemesterDTO> semesters) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
