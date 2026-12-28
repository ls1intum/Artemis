package de.tum.cit.aet.artemis.atlas.dto;

import java.io.Serializable;

import jakarta.validation.constraints.NotBlank;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.competency.RelationType;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CompetencyGraphEdgeDTO(@NotBlank String id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String source,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String target, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) RelationType relationType)
        implements Serializable {

    /** The graph displays the head as the source and the tail as the target. */
    public static CompetencyGraphEdgeDTO of(CompetencyRelationDTO relation) {
        return new CompetencyGraphEdgeDTO(relation.id().toString(), Long.toString(relation.headCompetencyId()), Long.toString(relation.tailCompetencyId()),
                relation.relationType());
    }
}
