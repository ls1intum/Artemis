package de.tum.cit.aet.artemis.admin.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.admin.domain.DataExportState;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record DataExportDTO(@Schema(description = "Only present if the export can be downloaded.") @Nullable Long id, @Nullable DataExportState dataExportState,
        @Nullable ZonedDateTime createdDate,
        @Schema(description = "When this export was requested plus the waiting period. Whether the user can request an export now is told by can-request, also before this date if the last export failed.") @Nullable ZonedDateTime nextRequestDate) {
}
