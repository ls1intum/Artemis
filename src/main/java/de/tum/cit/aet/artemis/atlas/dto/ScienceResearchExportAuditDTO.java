package de.tum.cit.aet.artemis.atlas.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.science.ScienceResearchExportFilter;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ScienceResearchExportAuditDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, Instant createdDate,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String createdBy, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String purpose,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ScienceResearchExportFilterDTO filter, String fileChecksum) {

    /** For the query that reads the stored filter. */
    public ScienceResearchExportAuditDTO(Long id, Instant createdDate, String createdBy, String purpose, ScienceResearchExportFilter filter, String fileChecksum) {
        this(id, createdDate, createdBy, purpose, ScienceResearchExportFilterDTO.of(filter), fileChecksum);
    }
}
