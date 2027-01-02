package de.tum.cit.aet.artemis.admin.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.admin.domain.DataExportState;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record RequestDataExportDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) DataExportState dataExportState, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ZonedDateTime createdDate) {
}
