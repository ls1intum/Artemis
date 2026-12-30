package de.tum.cit.aet.artemis.atlas.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.science.ScienceResearchExportAudit;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ScienceResearchExportAuditDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, Instant createdDate,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String createdBy, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String purpose,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ScienceResearchExportFilterDTO filter, String fileChecksum) {

    public static ScienceResearchExportAuditDTO of(ScienceResearchExportAudit audit) {
        return new ScienceResearchExportAuditDTO(audit.getId(), audit.getCreatedDate(), audit.getCreatedBy(), audit.getPurpose(),
                ScienceResearchExportFilterDTO.of(audit.getFilter()), audit.getFileChecksum());
    }
}
