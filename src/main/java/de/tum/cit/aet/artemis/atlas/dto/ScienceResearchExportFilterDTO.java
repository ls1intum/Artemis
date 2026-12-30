package de.tum.cit.aet.artemis.atlas.dto;

import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.science.ScienceEventType;
import de.tum.cit.aet.artemis.atlas.domain.science.ScienceResearchExportFilter;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The filter of a past science research export. A bare {@code @JsonInclude} instead of NON_EMPTY, because the response always contains all four
 * fields, also an open start or end as {@code null}.
 *
 * @param courseIds  the exported courses
 * @param dateFrom   the start of the exported period, or null if it was open
 * @param dateTo     the end of the exported period, or null if it was open
 * @param eventTypes the exported event types
 */
@JsonInclude
public record ScienceResearchExportFilterDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Set<Long> courseIds,
        @Nullable @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) String dateFrom,
        @Nullable @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) String dateTo,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Set<ScienceEventType> eventTypes) {

    public static ScienceResearchExportFilterDTO of(ScienceResearchExportFilter filter) {
        return new ScienceResearchExportFilterDTO(filter.courseIds(), filter.dateFrom(), filter.dateTo(), filter.eventTypes());
    }
}
