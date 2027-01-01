package de.tum.cit.aet.artemis.atlas.dto.atlasAgent;

import java.io.Serializable;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyTaxonomy;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO for competency preview responses.
 * Used when previewing competencies in the agent chat interface.
 * Contains the data required to display competency preview cards.
 *
 * @param title        the competency title
 * @param description  the competency description
 * @param taxonomy     the competency taxonomy level (e.g., "REMEMBER", "UNDERSTAND", "APPLY")
 *                         not null to ensure proper preview
 * @param competencyId the competency ID (null for create operations, set for update operations)
 * @param viewOnly     indicates whether this preview is read-only (true) or can be approved/saved (false/null)
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CompetencyPreviewDTO(String title, String description,
        @NotNull @Schema(implementation = CompetencyTaxonomy.class, requiredMode = Schema.RequiredMode.NOT_REQUIRED) String taxonomy, Long competencyId, Boolean viewOnly)
        implements Serializable {
}
