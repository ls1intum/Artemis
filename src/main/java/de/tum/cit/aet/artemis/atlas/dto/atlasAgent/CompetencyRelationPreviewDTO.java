package de.tum.cit.aet.artemis.atlas.dto.atlasAgent;

import java.io.Serializable;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.competency.RelationType;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO for previewing a competency relation before creation.
 * Contains information about the head and tail competencies and the relation type.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CompetencyRelationPreviewDTO(@Nullable Long relationId, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long headCompetencyId, String headCompetencyTitle,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long tailCompetencyId, String tailCompetencyTitle,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) RelationType relationType, @Nullable Boolean viewOnly) implements Serializable {
}
